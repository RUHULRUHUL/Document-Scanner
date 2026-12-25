package com.bugbd.pdfocr.share

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.ContactsContract
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.SheetCodeBinding
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.helper.exportDocument
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.zxing.BarcodeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

val CodeKind.label
    get() = when (this) {
        CodeKind.TEXT -> R.string.category_text
        CodeKind.LINK -> R.string.code_link
        CodeKind.WIFI -> R.string.code_wifi
        CodeKind.CONTACT -> R.string.code_contact
        CodeKind.EMAIL -> R.string.code_email
        CodeKind.PHONE -> R.string.code_phone
        CodeKind.SMS -> R.string.code_sms
        CodeKind.PRODUCT -> R.string.code_barcode
    }

val CodeKind.icon
    get() = when (this) {
        CodeKind.TEXT -> R.drawable.ic_text
        CodeKind.LINK -> R.drawable.ic_link
        CodeKind.WIFI -> R.drawable.ic_wifi
        CodeKind.CONTACT -> R.drawable.ic_person
        CodeKind.EMAIL -> R.drawable.ic_email
        CodeKind.PHONE -> R.drawable.ic_phone
        CodeKind.SMS -> R.drawable.ic_sms
        CodeKind.PRODUCT -> R.drawable.ic_barcode
    }

/** The scan result: what the code says, and the one thing most people want to do with it. */
class CodeSheet(private val activity: ComponentActivity) {
    /** [format] is a ZXing name such as QR_CODE; anything else is treated as a QR code. */
    fun show(raw: String, format: String): BottomSheetDialog {
        val kind = formatOf(format)
        val content = Codes.parse(raw, isProduct(kind))
        val views = SheetCodeBinding.inflate(activity.layoutInflater)
        val dialog = BottomSheetDialog(activity)
        val picture = CodeImage.draw(raw, kind)
        views.imageCard.isVisible = picture != null
        views.image.setImageBitmap(picture)
        views.kind.setText(content.kind.label)
        views.details.text = details(content)
        val action = action(content)
        views.use.isVisible = action != null
        action?.let { (label, icon, run) ->
            views.use.setText(label)
            views.use.setIconResource(icon)
            views.use.setOnClickListener { run() }
        }
        views.copy.setOnClickListener { copy(shown(content), content.kind == CodeKind.WIFI) }
        views.share.setOnClickListener {
            if (picture != null) CodeFiles.share(activity, picture)
            else start(Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, raw), null
            ))
        }
        views.save.isVisible = picture != null
        views.save.setOnClickListener { picture?.let { CodeFiles.save(activity, it) } }
        dialog.setContentView(views.root)
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.show()
        return dialog
    }

    private fun details(content: CodeContent): String {
        fun line(label: Int, value: String) = value.takeIf { it.isNotBlank() }?.let { "${activity.getString(label)}: $it" }
        return when (content.kind) {
            CodeKind.WIFI -> listOfNotNull(
                line(R.string.code_network, content.network), line(R.string.password, content.password)
            )
            CodeKind.CONTACT -> listOf(content.name, content.organization, content.phone, content.email)
            CodeKind.EMAIL -> listOf(content.email, content.subject, content.body)
            CodeKind.PHONE -> listOf(content.phone)
            CodeKind.SMS -> listOf(content.phone, content.body)
            else -> listOf(content.raw)
        }.filter { it.isNotBlank() }.joinToString("\n")
    }

    /** What Copy puts on the clipboard: the words themselves, not the code's own notation. */
    private fun shown(content: CodeContent) = when (content.kind) {
        CodeKind.TEXT, CodeKind.LINK, CodeKind.PRODUCT -> content.raw
        else -> details(content)
    }

    private fun action(content: CodeContent): Triple<Int, Int, () -> Unit>? = when (content.kind) {
        CodeKind.LINK -> Triple(R.string.code_open_link, R.drawable.ic_link) {
            start(Intent(Intent.ACTION_VIEW, content.raw.toUri()))
        }
        CodeKind.WIFI -> if (content.password.isEmpty()) null else Triple(R.string.code_copy_password, R.drawable.ic_content_copy) {
            copy(content.password, true)
        }
        CodeKind.CONTACT -> Triple(R.string.code_add_contact, R.drawable.ic_person) {
            start(
                Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE)
                    .putExtra(ContactsContract.Intents.Insert.NAME, content.name)
                    .putExtra(ContactsContract.Intents.Insert.PHONE, content.phone)
                    .putExtra(ContactsContract.Intents.Insert.EMAIL, content.email)
                    .putExtra(ContactsContract.Intents.Insert.COMPANY, content.organization)
            )
        }
        CodeKind.EMAIL -> Triple(R.string.code_write_email, R.drawable.ic_email) {
            start(
                Intent(Intent.ACTION_SENDTO, "mailto:".toUri()).putExtra(Intent.EXTRA_EMAIL, arrayOf(content.email))
                    .putExtra(Intent.EXTRA_SUBJECT, content.subject).putExtra(Intent.EXTRA_TEXT, content.body)
            )
        }
        // Opens the dialler with the number; it never calls by itself.
        CodeKind.PHONE -> Triple(R.string.code_call, R.drawable.ic_phone) {
            start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", content.phone, null)))
        }
        CodeKind.SMS -> Triple(R.string.code_send_sms, R.drawable.ic_sms) {
            start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", content.phone, null)).putExtra("sms_body", content.body))
        }
        CodeKind.PRODUCT -> Triple(R.string.code_search, R.drawable.ic_search) {
            start(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, content.raw))
        }
        CodeKind.TEXT -> null
    }

    private fun start(intent: Intent) = try {
        activity.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Utils.showToast(activity, activity.getString(R.string.code_no_app))
    }

    private fun copy(text: String, secret: Boolean) {
        val clip = ClipData.newPlainText(activity.getString(R.string.scan_details), text)
        // Keeps a password out of the preview Android shows after copying.
        if (secret && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        (activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
        Utils.showToast(activity, activity.getString(R.string.copied))
    }

    companion object {
        fun formatOf(name: String) = BarcodeFormat.entries.firstOrNull { it.name == name } ?: BarcodeFormat.QR_CODE

        fun isProduct(format: BarcodeFormat) = format != BarcodeFormat.QR_CODE && format != BarcodeFormat.AZTEC &&
            format != BarcodeFormat.DATA_MATRIX && format != BarcodeFormat.PDF_417
    }
}

/** The picture of a code, sent to another app or kept on the phone. */
object CodeFiles {
    private fun name() = "Code_${System.currentTimeMillis()}"

    fun share(activity: ComponentActivity, picture: Bitmap) = with(activity) {
        lifecycleScope.launch {
            val file: File = withContext(Dispatchers.IO) {
                Outgoing.free(Outgoing.folder(applicationContext), name(), "png").also { file ->
                    file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
            val uri = FileProvider.getUriForFile(applicationContext, "$packageName.provider", file)
            val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, getString(R.string.share)))
        }
    }

    /** Into the gallery; where that needs a permission (before Android 10), the app's own folder. */
    fun save(activity: ComponentActivity, picture: Bitmap) = with(activity) {
        lifecycleScope.launch {
            val name = "${name()}.png"
            val gallery = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    if (gallery) saveToGallery(applicationContext, name, picture)
                    else exportDocument(applicationContext, name, "image/png") {
                        picture.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                }.isSuccess
            }
            Utils.showToast(
                activity,
                if (!saved) getString(R.string.save_failed)
                else if (gallery) getString(R.string.image_saved) else getString(R.string.saved_file, name)
            )
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToGallery(context: Context, name: String, picture: Bitmap) {
        val resolver = context.contentResolver
        val columns = android.provider.MediaStore.MediaColumns.DISPLAY_NAME
        val values = android.content.ContentValues().apply {
            put(columns, name)
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(
                android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                "${android.os.Environment.DIRECTORY_PICTURES}/${context.getString(R.string.app_name)}"
            )
        }
        val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw java.io.IOException("Cannot create the picture")
        try {
            resolver.openOutputStream(uri)!!.use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }
}
