package com.bugbd.pdfocr

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.pdf.PdfEngine
import com.bugbd.pdfocr.pdfedit.EditTool
import com.bugbd.pdfocr.pdfedit.MarkKind
import com.bugbd.pdfocr.pdfedit.PdfEditActivity
import com.bugbd.pdfocr.pdfedit.PdfEditViewModel
import com.bugbd.pdfocr.pdfedit.Signatures
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Works the editor by touch. Everything it saves is removed again. */
@RunWith(AndroidJUnit4::class)
class PdfEditScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "EditScreenTest.pdf"
    private val source = File(context.cacheDir, name)
    private val shots = File(context.externalCacheDir, "shots").apply { mkdirs() }
    private val signatures = Signatures(context)
    private val before = Signatures.Kind.entries.flatMap { signatures.list(it) }.toSet()
    private lateinit var activity: PdfEditActivity
    private val model get() = ViewModelProvider(activity)[PdfEditViewModel::class.java]

    private fun start(tool: EditTool) {
        PdfEngine.init(context)
        PDDocument().use { document ->
            repeat(3) { index ->
                val page = PDPage(PDRectangle.A4)
                document.addPage(page)
                PDPageContentStream(document, page).use {
                    listOf("Rental agreement, page ${index + 1}", "Call +880 1711-123456 for questions", "Mail rahim@example.com").forEachIndexed { i, line ->
                        it.beginText()
                        it.setFont(PDType1Font.HELVETICA, 20f)
                        it.newLineAtOffset(60f, 740f - i * 40)
                        it.showText(line)
                        it.endText()
                    }
                }
            }
            document.save(source)
        }
        show(tool)
        waitFor { page().words.isNotEmpty() }
    }

    private fun show(tool: EditTool) {
        activity = instrumentation.startActivitySync(
            PdfEditActivity.intent(context, name, Uri.fromFile(source).toString(), tool)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as PdfEditActivity
        waitFor { model.pdf != null && !activity.findViewById<View>(R.id.busy).isVisible }
    }

    @After fun clean() {
        if (::activity.isInitialized) activity.finish()
        source.delete()
        Signatures.Kind.entries.flatMap { signatures.list(it) }.filter { it !in before }.forEach { it.delete() }
        runBlocking {
            val dao = ScannerDB.getInstance(context).scannerDao()
            dao.allScanFiles().filter { it.fileName.startsWith("EditScreenTest-") }.forEach {
                DocumentStore.delete(context, it.fileUrl)
                dao.deleteFile(it)
            }
        }
        ScannerDB.getInstance(context).openHelper.writableDatabase
            .execSQL("DELETE FROM ScanHistory WHERE title LIKE 'EditScreenTest-%'")
    }

    private fun waitFor(what: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < end) {
            var done = false
            instrumentation.runOnMainSync { done = what() }
            if (done) return
            SystemClock.sleep(50)
        }
        throw AssertionError("Waited too long")
    }

    private fun page() = activity.findViewById<com.bugbd.pdfocr.pdfedit.EditView>(R.id.page)

    private fun tap(id: Int) {
        instrumentation.runOnMainSync { assertTrue(activity.findViewById<View>(id).performClick()) }
        SystemClock.sleep(250)
    }

    private fun tool(tool: EditTool) {
        instrumentation.runOnMainSync {
            activity.findViewById<ViewGroup>(R.id.tools).getChildAt(tool.ordinal).performClick()
        }
        SystemClock.sleep(400)
    }

    /** Presses a button by its words, in whichever window is on top. */
    private fun press(text: Int) {
        val label = activity.getString(text)
        val end = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < end) {
            val node = instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label)
                ?.firstOrNull { it.isClickable && it.text?.toString().equals(label, true) }
            if (node != null && node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) {
                SystemClock.sleep(500)
                return
            }
            SystemClock.sleep(100)
        }
        throw AssertionError("No button $label")
    }

    private fun View.drag(points: List<Pair<Float, Float>>) {
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, at: Pair<Float, Float>) = instrumentation.runOnMainSync {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at.first, at.second, 0)
            dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, points.first())
        points.zipWithNext().forEach { (a, b) ->
            for (i in 1..8) send(MotionEvent.ACTION_MOVE, a.first + (b.first - a.first) * i / 8 to a.second + (b.second - a.second) * i / 8)
        }
        send(MotionEvent.ACTION_UP, points.last())
        SystemClock.sleep(150)
    }

    /** From points of the A4 page to the view, as laid out when not zoomed. */
    private fun at(x: Float, y: Float): Pair<Float, Float> {
        val view = page()
        val margin = 24 * view.resources.displayMetrics.density
        val scale = minOf((view.width - margin) / 595.27f, (view.height - margin) / 841.89f)
        return (view.width - 595.27f * scale) / 2 + x * scale to margin / 2 + y * scale
    }

    private fun shot(name: String) {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(300)
        val picture = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(shots, "$name.jpg").outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 80, it) }
    }

    @Test fun markSignRepeatAndUndo() {
        start(EditTool.MOVE)
        shot("1-start")
        tool(EditTool.HIGHLIGHT)
        page().drag(listOf(at(65f, 137f), at(200f, 137f)))
        val highlight = model.state.marks.single()
        assertEquals(MarkKind.HIGHLIGHT, highlight.kind)
        assertTrue("${highlight.area}", highlight.area.left in 58f..63f && highlight.area.top in 115f..130f)
        tool(EditTool.PEN)
        page().drag(listOf(at(80f, 300f), at(160f, 260f), at(240f, 320f), at(320f, 260f)))
        assertEquals(2, model.state.marks.size)
        shot("2-pen")
        tap(R.id.undo)
        assertEquals(1, model.state.marks.size)
        tap(R.id.redo)
        assertEquals(2, model.state.marks.size)

        tool(EditTool.SIGN)
        shot("3-signatures")
        press(R.string.sign_draw)
        val pad = pad()
        pad.drag(listOf(0.15f to 0.6f, 0.3f to 0.2f, 0.35f to 0.7f, 0.5f to 0.4f, 0.6f to 0.7f, 0.85f to 0.35f).map { it.first * pad.width to it.second * pad.height })
        shot("4-draw")
        press(R.string.done)
        waitFor { model.mark?.kind == MarkKind.PICTURE }
        val placed = model.mark!!.area
        page().drag(listOf(at(placed.centerX, placed.centerY), at(placed.centerX + 100, placed.centerY + 200)))
        assertEquals(placed.centerX + 100, model.mark!!.area.centerX, 6f)
        shot("5-placed")
        tap(R.id.toPages)
        press(R.string.edit_all_pages)
        assertEquals(setOf(0, 1, 2), model.state.marks.filter { it.kind == MarkKind.PICTURE }.map { it.page }.toSet())
        tap(R.id.undo)
        assertEquals(1, model.state.marks.count { it.kind == MarkKind.PICTURE })

        tool(EditTool.STAMP)
        shot("6-stamps")
        press(R.string.stamp_approved)
        assertNotNull(model.mark)
        shot("7-stamp")
    }

    private fun pad(): View {
        var found: View? = null
        waitFor {
            // The dialog is a window of its own.
            val views = android.view.inspector.WindowInspector.getGlobalWindowViews()
            fun look(view: View): View? = if (view is com.bugbd.pdfocr.pdfedit.SignaturePad) view
            else (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { look(group.getChildAt(it)) } }
            found = views.firstNotNullOfOrNull { look(it) }?.takeIf { it.width > 0 }
            found != null
        }
        return found!!
    }

    @Test fun foundPrivateDetailsAreRemovedOnSave() {
        start(EditTool.REDACT)
        assertTrue(activity.findViewById<View>(R.id.find).isVisible)
        shot("8-redact")
        tap(R.id.find)
        SystemClock.sleep(1500)
        shot("9-found")
        press(R.string.redact_mark)
        assertEquals(6, model.state.marks.size)
        shot("10-covered")
        // Turning the phone makes a new screen; nothing may be lost.
        val monitor = instrumentation.addMonitor(PdfEditActivity::class.java.name, null, false)
        instrumentation.runOnMainSync { activity.recreate() }
        activity = monitor.waitForActivityWithTimeout(5000) as PdfEditActivity
        instrumentation.waitForIdleSync()
        assertEquals(6, model.state.marks.size)
        tap(R.id.save)
        shot("11-confirm")
        press(R.string.save)
        val dao = ScannerDB.getInstance(context).scannerDao()
        var file: File? = null
        val end = SystemClock.uptimeMillis() + 15_000
        while (file == null && SystemClock.uptimeMillis() < end) {
            SystemClock.sleep(200)
            file = runBlocking { dao.allScanFiles() }.firstOrNull { it.fileName.startsWith("EditScreenTest-redacted") }
                ?.let { DocumentStore.fileFor(context, it.fileUrl) }
        }
        assertNotNull(file)
        for (index in 0..2) assertTrue(PdfEngine.words(file!!, index).isEmpty())
        assertEquals(3, PdfEngine.search(source, "rahim@example.com").size)
    }

    /** A scan has no text of its own, so it has to be read first. */
    @Test fun privateDetailsAreFoundOnAScan() {
        PdfEngine.init(context)
        val scan = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val ink = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 44f }
        android.graphics.Canvas(scan).apply {
            drawText("Contact rahim@example.com", 120f, 400f, ink)
            drawText("Phone 01711-123456", 120f, 800f, ink)
        }
        PDDocument().use { document ->
            val page = PDPage(PDRectangle.A4)
            document.addPage(page)
            PDPageContentStream(document, page).use {
                it.drawImage(com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(document, scan), 0f, 0f, 595.27f, 841.89f)
            }
            document.save(source)
        }
        show(EditTool.REDACT)
        tap(R.id.find)
        SystemClock.sleep(3000)
        press(R.string.redact_mark)
        shot("12-scan")
        val areas = model.state.marks.map { it.area }
        assertEquals("$areas", 2, areas.size)
        val scale = 595.27f / 1240
        assertTrue("$areas", areas.any { it.contains(400f * scale, 385f * scale) } && areas.any { it.contains(400f * scale, 785f * scale) })
    }

    @Test fun formAndTextInLightBangla() {
        PdfEngine.init(context)
        PDDocument().use { document ->
            val page = PDPage(PDRectangle.A4)
            document.addPage(page)
            val form = com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm(document)
            document.documentCatalog.acroForm = form
            form.defaultResources = com.tom_roush.pdfbox.pdmodel.PDResources()
                .apply { put(com.tom_roush.pdfbox.cos.COSName.getPDFName("Helv"), PDType1Font.HELVETICA) }
            form.defaultAppearance = "/Helv 12 Tf 0 g"
            com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField(form).apply {
                partialName = "Name"
                form.fields.add(this)
                widgets[0].rectangle = PDRectangle(60f, 700f, 300f, 28f)
                widgets[0].page = page
                page.annotations.add(widgets[0])
            }
            document.save(source)
        }
        inLanguage("bn") {
            show(EditTool.MOVE)
            tool(EditTool.FORM)
            page().drag(listOf(at(100f, 128f), at(100f, 128f)))
            type("রহিম উদ্দিন")
            shot("13-field")
            press(R.string.done)
            assertEquals(mapOf("Name" to "রহিম উদ্দিন"), model.state.fields)
            shot("14-form")
            tool(EditTool.TEXT)
            page().drag(listOf(at(80f, 300f), at(80f, 300f)))
            type("আমার লেখা")
            press(R.string.done)
            assertEquals("আমার লেখা", model.mark!!.text)
            shot("15-text")
            // Dragging the corner outwards makes the letters larger.
            val small = model.mark!!.area
            val (x, y) = at(small.right, small.bottom)
            val out = 10 * page().resources.displayMetrics.density
            page().drag(listOf(x + out to y + out, x + out + 150 to y + out + 40))
            assertTrue(model.mark!!.area.width > small.width * 1.5f)
            assertEquals(small.left, model.mark!!.area.left, 0.1f)
            tool(EditTool.SIGN)
            shot("16-sign")
        }
    }

    @Test fun arabicLayout() = inLanguage("ar") {
        start(EditTool.HIGHLIGHT)
        page().drag(listOf(at(65f, 137f), at(200f, 137f)))
        assertEquals(1, model.state.marks.size)
        shot("18-arabic")
        tool(EditTool.STAMP)
        press(R.string.stamp_paid)
        shot("19-arabic-stamp")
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

    private fun type(text: String) {
        SystemClock.sleep(500)
        var input: android.view.accessibility.AccessibilityNodeInfo? = null
        for (i in 0 until 50) {
            input = instrumentation.uiAutomation.rootInActiveWindow
                ?.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            if (input != null) break
            SystemClock.sleep(100)
        }
        input!!.performAction(
            android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT,
            android.os.Bundle().apply { putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        )
        SystemClock.sleep(300)
    }

    @Test fun toolsTabOffersTheEditor() {
        val main = instrumentation.startActivitySync(
            android.content.Intent(context, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        instrumentation.runOnMainSync {
            main.findViewById<com.google.android.material.bottomnavigation.BottomNavigationView>(R.id.bottomNavigation).selectedItemId = R.id.toolsFragment
        }
        SystemClock.sleep(800)
        instrumentation.runOnMainSync {
            val group = main.getString(R.string.group_edit)
            val groups = main.findViewById<ViewGroup>(R.id.groups)
            val heading = (0 until groups.childCount).map { groups.getChildAt(it) }.first { (it as? android.widget.TextView)?.text == group }
            heading.requestRectangleOnScreen(android.graphics.Rect(0, 0, heading.width, heading.height + 1200), true)
        }
        shot("17-tools")
        main.finish()
    }

    @Test fun signaturePhotoKeepsOnlyTheInk() {
        val photo = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888)
        // Paper that gets darker to one side, as under a lamp.
        for (x in 0 until 800) for (y in 0 until 400) (240 - x / 8).let { photo.setPixel(x, y, Color.rgb(it, it, it)) }
        for (x in 200 until 600) for (y in 195 until 203) photo.setPixel(x, y, Color.rgb(20, 20, 60))
        val ink = Signatures.fromPhoto(photo)!!
        assertTrue("${ink.width} x ${ink.height}", ink.width in 390..410 && ink.height in 6..14)
        photo.eraseColor(Color.WHITE)
        assertNull(Signatures.fromPhoto(photo))
    }
}
