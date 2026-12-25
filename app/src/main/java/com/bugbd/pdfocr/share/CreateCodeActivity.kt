package com.bugbd.pdfocr.share

import android.graphics.Bitmap
import android.os.Bundle
import android.text.InputType
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.ViewModel
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.databinding.ActivityCreateCodeBinding
import com.bugbd.pdfocr.databinding.CodeFieldBinding
import com.bugbd.pdfocr.ui.BaseActivity
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.textfield.TextInputLayout
import com.google.zxing.BarcodeFormat

/** What is typed, kept while switching between kinds and when the phone is turned. */
class CreateCodeViewModel : ViewModel() {
    var kind = CodeKind.LINK
    var security = "WPA"
    var barcode = BarcodeKind.CODE_128
    val values = mutableMapOf<Pair<CodeKind, Int>, String>()
}

/** Makes a QR code or barcode. The picture follows every letter typed. */
class CreateCodeActivity : BaseActivity() {
    private lateinit var binding: ActivityCreateCodeBinding
    private val model: CreateCodeViewModel by viewModels()
    private var picture: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityCreateCodeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        binding.back.setOnClickListener { finish() }
        binding.save.setOnClickListener { picture?.let { CodeFiles.save(this, it) } }
        binding.share.setOnClickListener { picture?.let { CodeFiles.share(this, it) } }
        val kinds = listOf(
            CodeKind.LINK, CodeKind.TEXT, CodeKind.WIFI, CodeKind.CONTACT, CodeKind.EMAIL, CodeKind.PHONE, CodeKind.PRODUCT
        )
        chips(binding.kinds, kinds.map { getString(it.label) }, kinds.map { it.icon }, kinds.indexOf(model.kind)) {
            model.kind = kinds[it]
            showFields()
        }
        // The chosen kind may be past the edge of the screen when the phone is turned.
        binding.kinds.post {
            val chip = binding.kinds.getChildAt(kinds.indexOf(model.kind))
            chip.requestRectangleOnScreen(android.graphics.Rect(0, 0, chip.width, chip.height), true)
        }
        showFields()
    }

    private fun chips(group: ChipGroup, labels: List<String>, icons: List<Int>?, selected: Int, onPick: (Int) -> Unit) {
        group.removeAllViews()
        labels.forEachIndexed { i, label ->
            group.addView(Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                id = View.generateViewId()
                text = label
                isCheckable = true
                isCheckedIconVisible = icons == null
                icons?.let {
                    setChipIconResource(it[i])
                    chipIconTint = textColors
                    isChipIconVisible = true
                }
                isChecked = i == selected
                isSaveEnabled = false
                setOnClickListener { onPick(i) }
            })
        }
    }

    private fun value(label: Int) = model.values[model.kind to label].orEmpty()

    private fun field(label: Int, type: Int, help: String? = null): TextInputLayout {
        val field = CodeFieldBinding.inflate(layoutInflater, binding.fields, true)
        field.root.hint = getString(label)
        field.root.helperText = help
        field.input.inputType = type
        if (type and InputType.TYPE_MASK_VARIATION == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) {
            field.root.endIconMode = TextInputLayout.END_ICON_CLEAR_TEXT
        }
        field.input.setText(value(label))
        field.input.doAfterTextChanged {
            model.values[model.kind to label] = it.toString()
            draw()
        }
        return field.root
    }

    private var barcodeField: TextInputLayout? = null

    private fun showFields() {
        binding.fields.removeAllViews()
        barcodeField = null
        val text = InputType.TYPE_CLASS_TEXT
        val email = text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        val name = text or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        val sentences = text or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        binding.choices.isVisible = model.kind == CodeKind.WIFI || model.kind == CodeKind.PRODUCT
        when (model.kind) {
            CodeKind.LINK -> field(R.string.code_address, text or InputType.TYPE_TEXT_VARIATION_URI)
            CodeKind.WIFI -> {
                val types = listOf("WPA", "WEP", Codes.OPEN)
                val labels = listOf("WPA / WPA2 / WPA3", "WEP", getString(R.string.code_no_password))
                chips(binding.choices, labels, null, types.indexOf(model.security)) {
                    model.security = types[it]
                    showFields()
                }
                field(R.string.code_network, text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
                if (model.security != Codes.OPEN) {
                    // Shown while typing: a mistake here would only be noticed by the guest who scans it.
                    field(R.string.password, text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                }
            }
            CodeKind.CONTACT -> {
                field(R.string.code_name, name)
                field(R.string.code_phone, InputType.TYPE_CLASS_PHONE)
                field(R.string.code_email, email)
                field(R.string.code_organization, name)
            }
            CodeKind.EMAIL -> {
                field(R.string.code_email, email)
                field(R.string.code_subject, text or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
                field(R.string.code_message, sentences)
            }
            CodeKind.PHONE -> field(R.string.code_phone, InputType.TYPE_CLASS_PHONE)
            CodeKind.PRODUCT -> {
                val all = BarcodeKind.entries
                chips(binding.choices, all.map { it.label }, null, all.indexOf(model.barcode)) {
                    model.barcode = all[it]
                    showFields()
                }
                val digits = model.barcode != BarcodeKind.CODE_128 && model.barcode != BarcodeKind.CODE_39
                barcodeField = field(
                    R.string.code_content,
                    if (digits) InputType.TYPE_CLASS_NUMBER else text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    getString(rule(model.barcode))
                )
            }
            else -> field(R.string.category_text, sentences)
        }
        draw()
    }

    private fun rule(kind: BarcodeKind) = when (kind) {
        BarcodeKind.CODE_128 -> R.string.barcode_rule_128
        BarcodeKind.CODE_39 -> R.string.barcode_rule_39
        BarcodeKind.ITF -> R.string.barcode_rule_itf
        BarcodeKind.EAN_13 -> R.string.barcode_rule_ean13
        BarcodeKind.EAN_8 -> R.string.barcode_rule_ean8
        BarcodeKind.UPC_A -> R.string.barcode_rule_upc
    }

    /** The finished content, or null while something needed is still missing. */
    private fun content(): String? {
        fun has(label: Int) = value(label).isNotBlank()
        return when (model.kind) {
            CodeKind.LINK -> value(R.string.code_address).takeIf { it.isNotBlank() }?.let(Codes::link)
            CodeKind.WIFI -> if (!has(R.string.code_network) || model.security != Codes.OPEN && !has(R.string.password)) null
            else Codes.wifi(value(R.string.code_network), value(R.string.password), model.security)
            CodeKind.CONTACT -> if (!has(R.string.code_name) || !has(R.string.code_phone) && !has(R.string.code_email)) null
            else Codes.contact(
                value(R.string.code_name), value(R.string.code_phone), value(R.string.code_email), value(R.string.code_organization)
            )
            CodeKind.EMAIL -> if (!has(R.string.code_email)) null
            else Codes.email(value(R.string.code_email), value(R.string.code_subject), value(R.string.code_message))
            CodeKind.PHONE -> value(R.string.code_phone).takeIf { it.isNotBlank() }?.let(Codes::phone)
            CodeKind.PRODUCT -> model.barcode.accept(value(R.string.code_content))
            else -> value(R.string.category_text).takeIf { it.isNotBlank() }
        }
    }

    private fun draw() {
        val content = content()
        val format = if (model.kind == CodeKind.PRODUCT) model.barcode.format else BarcodeFormat.QR_CODE
        picture = content?.let { CodeImage.draw(it, format) }
        binding.image.setImageBitmap(picture)
        binding.image.isVisible = picture != null
        binding.empty.isVisible = picture == null
        binding.emptyText.setText(if (content != null) R.string.code_too_long else R.string.code_empty)
        binding.emptyIcon.setImageResource(
            if (model.kind == CodeKind.PRODUCT) R.drawable.ic_barcode else R.drawable.baseline_qr_code_2_24
        )
        binding.save.isEnabled = picture != null
        binding.share.isEnabled = picture != null
        barcodeField?.let {
            val wrong = content == null && value(R.string.code_content).isNotBlank()
            it.error = if (wrong) getString(rule(model.barcode)) else null
        }
    }
}
