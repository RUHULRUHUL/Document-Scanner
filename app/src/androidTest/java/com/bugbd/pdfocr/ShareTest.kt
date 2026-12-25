package com.bugbd.pdfocr

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.isVisible
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.library.LibraryStore
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.model.ScanHistory
import com.bugbd.pdfocr.pdf.PageRender
import com.bugbd.pdfocr.pdf.PdfEngine
import com.bugbd.pdfocr.share.CodeSheet
import com.bugbd.pdfocr.share.Codes
import com.bugbd.pdfocr.share.CreateCodeActivity
import com.bugbd.pdfocr.share.Item
import com.bugbd.pdfocr.share.Sheets
import com.google.android.material.textfield.TextInputLayout
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Uses only files it makes itself, and catches what would be handed to another app. */
@RunWith(AndroidJUnit4::class)
class ShareTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val shots = File(context.externalCacheDir, "shots").apply { mkdirs() }
    private val folder = File(context.cacheDir, "share-test").apply { mkdirs() }
    private var activity: Activity? = null
    private var sent: Intent? = null

    private val catcher = object : Instrumentation.ActivityMonitor() {
        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            if (intent.action != Intent.ACTION_CHOOSER) return null
            @Suppress("DEPRECATION")
            sent = intent.getParcelableExtra(Intent.EXTRA_INTENT)
            return Instrumentation.ActivityResult(Activity.RESULT_OK, null)
        }
    }

    @After fun clean() {
        instrumentation.removeMonitor(catcher)
        activity?.finish()
        folder.deleteRecursively()
    }

    private fun pdf(name: String, colors: List<Int>, turn: Int = 0, words: String = "Invoice total 4200"): Item {
        PdfEngine.init(context)
        val file = File(folder, name)
        PDDocument().use { document ->
            colors.forEach { color ->
                val page = PDPage(PDRectangle.A4)
                page.rotation = turn
                document.addPage(page)
                PDPageContentStream(document, page).use {
                    it.setNonStrokingColor(Color.red(color), Color.green(color), Color.blue(color))
                    it.addRect(40f, 40f, 515f, 600f)
                    it.fill()
                    it.setNonStrokingColor(0, 0, 0)
                    it.beginText()
                    it.setFont(PDType1Font.HELVETICA, 24f)
                    it.newLineAtOffset(60f, 760f)
                    it.showText(words)
                    it.endText()
                }
            }
            document.save(file)
        }
        return Item(name, Uri.fromFile(file).toString())
    }

    private fun picture(name: String): Item {
        val bitmap = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawText("Meeting on Monday", 100f, 400f, Paint().apply { textSize = 90f })
        }
        val file = File(folder, name)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        return Item(name, Uri.fromFile(file).toString())
    }

    private fun main(): MainActivity {
        val opened = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        activity = opened
        instrumentation.addMonitor(catcher)
        SystemClock.sleep(800)
        return opened
    }

    private fun waitFor(what: String, seconds: Int = 20, done: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (SystemClock.uptimeMillis() < end) {
            var ready = false
            instrumentation.runOnMainSync { ready = done() }
            if (ready) return
            SystemClock.sleep(50)
        }
        throw AssertionError("Waited too long for $what")
    }

    // Only the window on top, so words on the screen behind a popup are never pressed.
    private fun node(label: String): AccessibilityNodeInfo? = instrumentation.uiAutomation.rootInActiveWindow
        ?.findAccessibilityNodeInfosByText(label).orEmpty().firstOrNull { it.text?.toString().equals(label, ignoreCase = true) }

    private fun boxes(from: AccessibilityNodeInfo? = instrumentation.uiAutomation.rootInActiveWindow): List<AccessibilityNodeInfo> =
        if (from == null) emptyList()
        else (0 until from.childCount).flatMap { boxes(from.getChild(it)) } + listOf(from).filter { it.isEditable }

    /** Presses the words, or the card they are on. */
    private fun press(text: Int) = press(activity!!.getString(text))

    private fun press(label: String) {
        val end = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < end) {
            var found = node(label)
            while (found != null && !found.isClickable) found = found.parent
            if (found?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return SystemClock.sleep(400)
            SystemClock.sleep(100)
        }
        shot("99-failed")
        throw AssertionError("No button $label")
    }

    private fun type(box: AccessibilityNodeInfo, value: String) = box.performAction(
        AccessibilityNodeInfo.ACTION_SET_TEXT,
        android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
    )

    private fun shell(command: String): String = android.os.ParcelFileDescriptor.AutoCloseInputStream(
        instrumentation.uiAutomation.executeShellCommand(command)
    ).use { it.reader().readText() }

    private fun shot(name: String) {
        SystemClock.sleep(500)
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Suppress("DEPRECATION")
    private fun share(main: MainActivity, items: List<Item>, option: Int, shot: String? = null, more: () -> Unit = {}): Intent {
        sent = null
        instrumentation.runOnMainSync { main.share.share(items) }
        SystemClock.sleep(500)
        shot?.let(::shot)
        press(option)
        more()
        waitFor("sharing", 40) { sent != null }
        return sent!!
    }

    @Suppress("DEPRECATION")
    private fun files(intent: Intent): List<File> {
        val uris = if (intent.action == Intent.ACTION_SEND) listOf(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!)
        else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)!!.toList()
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        return uris.mapIndexed { i, uri ->
            assertEquals("content", uri.scheme)
            File(folder, "sent$i-${uri.lastPathSegment!!.substringAfterLast('/')}").also { file ->
                context.contentResolver.openInputStream(uri)!!.use { from -> file.outputStream().use { from.copyTo(it) } }
            }
        }
    }

    @Test fun everyWayOfSharingHandsOverTheRightThing() {
        val main = main()
        val bill = pdf("Bill.pdf", listOf(Color.RED, Color.GREEN))
        val photo = picture("Note.jpg")
        val text = File(folder, "List.txt").apply { writeText("দুধ\nMilk") }.let { Item(it.name, Uri.fromFile(it).toString()) }

        share(main, listOf(bill), R.string.share_files, "20-share").let {
            assertEquals("application/pdf", it.type)
            assertEquals(2, PdfEngine.pageCount(files(it).single()))
        }
        share(main, listOf(bill, photo), R.string.share_images).let {
            assertEquals(Intent.ACTION_SEND_MULTIPLE, it.action)
            assertEquals("image/*", it.type)
            assertEquals(3, files(it).size)
        }
        share(main, listOf(bill, photo, text), R.string.share_pdf).let {
            assertEquals("application/pdf", it.type)
            assertEquals(listOf(2, 1, 1), files(it).map(PdfEngine::pageCount))
        }
        share(main, listOf(bill, photo, text), R.string.share_text).getStringExtra(Intent.EXTRA_TEXT)!!.let {
            assertTrue(it, "Invoice total 4200" in it && "Meeting on Monday" in it && "দুধ\nMilk" in it)
        }
        val locked = share(main, listOf(bill), R.string.share_locked) {
            assertEquals(2, boxes().size)
            boxes().forEach {
                it.performAction(
                    AccessibilityNodeInfo.ACTION_SET_TEXT,
                    android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "s3cret") }
                )
            }
            shot("21-password")
            press(R.string.share)
        }
        val file = files(locked).single()
        assertTrue(PdfEngine.isProtected(file))
        assertFalse(PdfEngine.unlock(file, "wrong", File(folder, "no.pdf")))
        assertTrue(PdfEngine.unlock(file, "s3cret", File(folder, "yes.pdf")))
        // The document itself did not get a password.
        assertFalse(PdfEngine.isProtected(File(Uri.parse(bill.url).path!!)))
    }

    @Test fun copiesArriveInDownloads() {
        val main = main()
        val stamp = System.currentTimeMillis()
        val items = listOf(pdf("ShareTest-$stamp.pdf", listOf(Color.RED)), picture("ShareTest-$stamp.jpg"))
        val table = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
        fun found() = context.contentResolver.query(
            table, arrayOf("_id", "_size"), "_display_name LIKE 'ShareTest-$stamp%'", null, null
        )!!.use { rows -> generateSequence { if (rows.moveToNext()) rows.getLong(0) to rows.getLong(1) else null }.toList() }
        instrumentation.runOnMainSync { main.share.saveCopy(items) }
        shot("22-save")
        press(R.string.save_downloads)
        try {
            waitFor("the copies") { found().size == 2 && found().all { it.second > 0 } }
            assertEquals(items.map { File(Uri.parse(it.url).path!!).length() }.toSet(), found().map { it.second }.toSet())
        } finally {
            found().forEach { context.contentResolver.delete(android.content.ContentUris.withAppendedId(table, it.first), null, null) }
        }
    }

    /** Adds its own documents, and looks only at them through the search box. */
    @Test fun chosenDocumentsAreRenamedAndSavedToAFolder() {
        val dao = ScannerDB.getInstance(context).scannerDao()
        val key = "ShareTest-${System.currentTimeMillis()}"
        val made = runBlocking {
            listOf("one.pdf", "two.pdf").map { end ->
                val source = File(Uri.parse(pdf(end, listOf(Color.RED)).url).path!!)
                val file = DocumentStore.import(context, Uri.fromFile(source), "$key-$end")
                dao.insertScanFile(
                    ScanFile(fileName = file.name, fileUrl = DocumentStore.uriFor(context, file).toString(), textContent = "",
                        time = if (end == "one.pdf") 2 else 1)
                ).toInt()
            }
        }
        try {
            val main = main()
            instrumentation.runOnMainSync { main.openTab(R.id.documentsFragment) }
            waitFor("the documents") { main.findViewById<View>(R.id.search) != null }
            instrumentation.runOnMainSync { main.findViewById<android.widget.EditText>(R.id.search).setText(key) }
            fun list() = main.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.documentsRV)
            waitFor("both rows") { list().adapter?.itemCount == 2 && list().childCount == 2 }
            fun select() {
                instrumentation.runOnMainSync {
                    list().findViewHolderForAdapterPosition(0)!!.itemView.performLongClick()
                    main.findViewById<View>(R.id.selectAll).performClick()
                }
                SystemClock.sleep(600)
            }
            select()
            shot("29-bar")
            instrumentation.runOnMainSync { main.findViewById<View>(R.id.moreActions).performClick() }
            shot("30-more")
            press(R.string.option_rename)
            val box = boxes().single()
            box.performAction(
                AccessibilityNodeInfo.ACTION_SET_TEXT,
                android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "$key bill") }
            )
            shot("31-rename")
            press(R.string.option_rename)
            waitFor("the new names") { runBlocking { made.map { dao.scanFile(it)!!.fileName } } == listOf("$key bill 1.pdf", "$key bill 2.pdf") }
            SystemClock.sleep(600)
            select()
            instrumentation.runOnMainSync { main.findViewById<View>(R.id.saveCopy).performClick() }
            press(R.string.save_folder)
            SystemClock.sleep(2500)
            shot("32-folder")
            // Android's own screens: make a folder, choose it, allow it.
            press("Create new folder")
            SystemClock.sleep(600)
            type(boxes().single(), key)
            press("OK")
            SystemClock.sleep(1200)
            press("Use this folder")
            press("Allow")
            waitFor("the copies") { shell("ls /sdcard/$key").lines().count { it.endsWith(".pdf") } == 2 }
            SystemClock.sleep(500)
            assertEquals(listOf("$key bill 1.pdf", "$key bill 2.pdf"), shell("ls /sdcard/$key").lines().filter { it.isNotBlank() }.sorted())
            shot("33-saved")
        } finally {
            shell("rm -r /sdcard/$key")
            runBlocking {
                made.mapNotNull { dao.scanFile(it) }.forEach {
                    DocumentStore.delete(context, it.fileUrl)
                    dao.deleteFile(it)
                }
            }
        }
    }

    @Test fun printingOpensAndroidsPrintScreen() {
        val main = main()
        val item = pdf("Print.pdf", listOf(Color.RED, Color.GREEN, Color.BLUE, Color.CYAN, Color.MAGENTA))
        instrumentation.runOnMainSync { main.share.print(item) }
        SystemClock.sleep(1500)
        shot("27-per-sheet")
        assertTrue(node(String.format(main.resources.configuration.locales[0], "%d", 4))!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        press(R.string.next)
        val end = SystemClock.uptimeMillis() + 10_000
        while (instrumentation.uiAutomation.rootInActiveWindow?.packageName?.contains("printspooler") != true) {
            assertTrue("The print screen did not open", SystemClock.uptimeMillis() < end)
            SystemClock.sleep(100)
        }
        SystemClock.sleep(4000)
        shot("28-print")
        instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        SystemClock.sleep(1000)
    }

    @Test fun severalPagesFitOneSheetInOrder() {
        val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.CYAN, Color.MAGENTA)
        for (turn in listOf(0, 90)) {
            val source = File(Uri.parse(pdf("many.pdf", colors, turn).url).path!!)
            val out = File(folder, "sheets.pdf")
            val width = if (turn == 0) 595f else 842f
            val height = if (turn == 0) 842f else 595f
            Sheets.write(source, 4, width, height, out)
            PageRender(out).use { sheets ->
                assertEquals(2, sheets.count)
                colors.forEachIndexed { index, color ->
                    val sheet = sheets.draw(index / 4, 1000)!!
                    val cell = Sheets.cell(index % 4, 2, 2, width, height)
                    val scale = 1000 / width
                    val pixel = sheet.getPixel(
                        ((cell.left + cell.width / 2) * scale).toInt(), ((cell.top + cell.height / 2) * scale).toInt()
                    )
                    listOf(Color.red(pixel) - Color.red(color), Color.green(pixel) - Color.green(color), Color.blue(pixel) - Color.blue(color))
                        .forEach { assertTrue("page $index, turned $turn", kotlin.math.abs(it) < 12) }
                }
            }
        }
    }

    @Test fun manyDocumentsAreRenamedInOrder() = runBlocking {
        val name = "share-test-db"
        context.deleteDatabase(name)
        val database = Room.databaseBuilder(context, ScannerDB::class.java, name).build()
        val dao = database.scannerDao()
        val made = listOf("c.pdf", "a.jpg", "b.txt").map { old ->
            val source = File(folder, old).apply { writeText(old) }
            val file = DocumentStore.import(context, Uri.fromFile(source), "ShareTest $old")
            val row = ScanFile(fileName = file.name, fileUrl = DocumentStore.uriFor(context, file).toString())
            row.copy(id = dao.insertScanFile(row).toInt())
        }
        try {
            assertEquals(3, LibraryStore(context, database).rename(made, "ShareTest new"))
            val now = made.map { dao.scanFile(it.id)!! }
            assertEquals(listOf("ShareTest new 1.pdf", "ShareTest new 2.jpg", "ShareTest new 3.txt"), now.map { it.fileName })
            assertEquals(listOf("c.pdf", "a.jpg", "b.txt"), now.map { DocumentStore.fileFor(context, it.fileUrl)!!.readText() })
        } finally {
            made.forEach { dao.scanFile(it.id)?.let { row -> DocumentStore.delete(context, row.fileUrl) } }
            database.close()
            context.deleteDatabase(name)
        }
    }

    private fun read(bitmap: Bitmap): String {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bitmap.width, bitmap.height, pixels)))).text
    }

    private fun makeCodes(prefix: String) {
        val screen = instrumentation.startActivitySync(
            Intent(context, CreateCodeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as CreateCodeActivity
        activity = screen
        fun choose(group: Int, index: Int) {
            instrumentation.runOnMainSync { screen.findViewById<ViewGroup>(group).getChildAt(index).performClick() }
            SystemClock.sleep(200)
        }
        fun type(vararg values: String) = instrumentation.runOnMainSync {
            val fields = screen.findViewById<ViewGroup>(R.id.fields)
            values.forEachIndexed { i, value -> (fields.getChildAt(i) as TextInputLayout).editText!!.setText(value) }
        }
        fun shown(): String {
            lateinit var bitmap: Bitmap
            instrumentation.runOnMainSync { bitmap = screen.findViewById<ImageView>(R.id.image).drawable.toBitmap() }
            return read(bitmap)
        }
        assertFalse(screen.findViewById<View>(R.id.save).isEnabled)
        shot("$prefix-code-empty")
        type("example.com/menu")
        assertEquals("https://example.com/menu", shown())
        choose(R.id.kinds, 2)
        type("Home; 5G", "pass:word")
        assertEquals(Codes.wifi("Home; 5G", "pass:word", "WPA"), shown())
        shot("$prefix-code-wifi")
        choose(R.id.kinds, 3)
        type("রহিম উদ্দিন", "+8801711123456")
        assertEquals("রহিম উদ্দিন", Codes.parse(shown()).name)
        choose(R.id.kinds, 6)
        choose(R.id.choices, 1)
        type("40063")
        assertFalse(screen.findViewById<View>(R.id.share).isEnabled)
        shot("$prefix-code-wrong")
        type("400638133393")
        assertEquals("4006381333931", shown())
        shot("$prefix-code-barcode")
        // What was typed for another kind is still there.
        choose(R.id.kinds, 0)
        assertEquals("https://example.com/menu", shown())
        screen.finish()
    }

    @Test fun codesAreMadeWhileTyping() = makeCodes("23")

    @Test fun codesInLightBangla() = inLanguage("bn") { makeCodes("24") }

    @Test fun scannedCodesOpenFromTheHistory() = history("25")

    @Test fun historyInLightArabic() = inLanguage("ar") { history("26") }

    private fun history(prefix: String) {
        val dao = ScannerDB.getInstance(context).scannerDao()
        val time = System.currentTimeMillis()
        val rows = listOf(
            ScanHistory(title = "EAN_13", description = "4006381333931", time = time),
            ScanHistory(title = "QR_CODE", description = Codes.wifi("ShareTest", "hidden-key", "WPA"), time = time),
            ScanHistory(title = "URL", description = "URL: https://example.com/ShareTest, Title: ", time = time)
        )
        try {
            runBlocking { rows.forEach { dao.insertScanHistory(it) } }
            val main = main()
            instrumentation.runOnMainSync { main.openTab(R.id.toolsFragment) }
            SystemClock.sleep(600)
            instrumentation.runOnMainSync {
                androidx.navigation.Navigation.findNavController(main, R.id.homeFragmentContainer).navigate(R.id.scansDataFragment)
            }
            waitFor("the history") { main.findViewById<View>(R.id.list)?.isVisible == true }
            instrumentation.runOnMainSync { main.findViewById<View>(R.id.chipCodes).performClick() }
            shot("$prefix-history")
            // A Wi-Fi password is not shown in the list.
            assertTrue(node("hidden-key") == null)
            lateinit var dialog: com.google.android.material.bottomsheet.BottomSheetDialog
            for ((i, row) in rows.withIndex()) {
                instrumentation.runOnMainSync { dialog = CodeSheet(main).show(Codes.fromHistory(row.description), row.title) }
                shot("$prefix-result$i")
                instrumentation.runOnMainSync { dialog.dismiss() }
                SystemClock.sleep(300)
            }
        } finally {
            ScannerDB.getInstance(context).openHelper.writableDatabase
                .execSQL("DELETE FROM ScanHistory WHERE time = $time")
        }
    }

    /** Light theme and another language, for this test only. */
    private fun inLanguage(tag: String, block: () -> Unit) {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val manager = context.getSystemService(android.app.LocaleManager::class.java)
        val language = manager.applicationLocales
        val night = androidx.appcompat.app.AppCompatDelegate.getDefaultNightMode()
        fun use(locales: android.os.LocaleList, mode: Int) {
            manager.applicationLocales = locales
            instrumentation.runOnMainSync { androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(mode) }
            SystemClock.sleep(500)
        }
        try {
            use(android.os.LocaleList.forLanguageTags(tag), androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO)
            block()
        } finally {
            use(language, night)
        }
    }
}
