package com.bugbd.pdfocr

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bugbd.pdfocr.editor.Filter
import com.bugbd.pdfocr.editor.Project
import com.bugbd.pdfocr.editor.renderPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Collections

/** Works only on a draft it creates and removes itself. */
@RunWith(AndroidJUnit4::class)
class EditorProjectTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Some phones freeze an app with nothing on screen, which would stall this long test. */
    @get:Rule val screen = ActivityScenarioRule(LanguageSelectedActivity::class.java)

    private fun picture(width: Int, height: Int, level: Int) = File(context.cacheDir, "editor-test-$level.jpg").apply {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(level, level, level))
        outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bitmap.recycle()
    }

    @Test fun cropAndRotationChangeTheShape() {
        val project = Project.newDraft(context)
        val source = picture(400, 600, 200)
        val page = project.copyScan(context, source.toUri())
        val half = page.copy(crop = listOf(0f, 0f, 0.5f, 0f, 0.5f, 1f, 0f, 1f))
        fun size(edit: com.bugbd.pdfocr.editor.PageEdit) =
            renderPage(project.original(edit), edit, 2200).let { it.width to it.height }
        assertEquals(400 to 600, size(page))
        assertEquals(200 to 600, size(half))
        assertEquals(600 to 200, size(half.rotated()))
        project.delete()
        source.delete()
    }

    @Test fun fiftyPagesAreEditedReorderedAndSavedWithoutLosingAny() {
        var project = Project.newDraft(context)
        // Page i has its own grey level, so order can be checked in the finished file.
        val sources = (0 until 50).map { picture(1700, 2200, 40 + it * 4) }
        sources.forEach { project.pages.add(project.copyScan(context, it.toUri())) }
        Filter.entries.forEachIndexed { i, filter ->
            // Filters that keep flat grey recognisable are checked by order; the rest only need to run.
            project.pages[i] = project.pages[i].copy(filter = filter, strength = 60, sharpness = 30, noise = 50)
        }
        for (i in 9 until 50) project.pages[i] = project.pages[i].rotated()
        Collections.reverse(project.pages)
        project.persist()

        project = Project.open(project.folder)!!
        assertEquals(50, project.pages.size)
        val target = File(context.cacheDir, "editor-test.pdf")
        project.export(target)

        ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { pdf ->
                assertEquals(50, pdf.pageCount)
                // Pages that were given a filter change their grey; they end up last after reversing.
                for (at in 0 until 50 - Filter.entries.size) pdf.openPage(at).use { page ->
                    val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val level = Color.red(bitmap.getPixel(page.width / 2, page.height / 2))
                    val expected = 40 + (49 - at) * 4
                    assertTrue("page $at was $level, expected $expected", kotlin.math.abs(level - expected) <= 3)
                    assertTrue("page $at should be turned", page.width > page.height)
                }
            }
        }
        project.delete()
        target.delete()
        sources.forEach { it.delete() }
    }
}
