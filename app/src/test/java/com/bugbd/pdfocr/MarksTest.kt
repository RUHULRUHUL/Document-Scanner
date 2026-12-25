package com.bugbd.pdfocr

import com.bugbd.pdfocr.convert.Box
import com.bugbd.pdfocr.pdfedit.Area
import com.bugbd.pdfocr.pdfedit.Corner
import com.bugbd.pdfocr.pdfedit.EditState
import com.bugbd.pdfocr.pdfedit.History
import com.bugbd.pdfocr.pdfedit.Mark
import com.bugbd.pdfocr.pdfedit.MarkKind
import com.bugbd.pdfocr.pdfedit.MarkMath
import com.bugbd.pdfocr.pdfedit.PageSize
import com.bugbd.pdfocr.pdfedit.PrivateInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarksTest {
    private fun mark(kind: MarkKind, area: Area) = Mark(1, 0, kind, area, 0)

    /** Words of one line, each letter 10 wide. */
    private fun line(text: String, top: Float = 0f): List<Box> {
        var x = 0f
        return text.split(" ").map { word ->
            Box(word, x, top, x + word.length * 10, top + 10).also { x = it.right + 5 }
        }
    }

    @Test fun drawnPointsSurviveTheRoundTrip() {
        val drawn = listOf(10f, 20f, 30f, 20f, 50f, 80f)
        val (area, points) = MarkMath.fromPoints(drawn)
        assertEquals(drawn, MarkMath.onPage(mark(MarkKind.PEN, area).copy(points = points)))
        // A perfectly flat line has no height to divide by.
        val (flat, parts) = MarkMath.fromPoints(listOf(0f, 5f, 9f, 5f))
        assertEquals(listOf(0f, 5f, 9f, 5f), MarkMath.onPage(mark(MarkKind.LINE, flat).copy(points = parts)))
    }

    @Test fun marksStayReachableAndKeepTheirShape() {
        val page = PageSize(100f, 200f)
        val moved = MarkMath.move(mark(MarkKind.TEXT, Area(10f, 10f, 30f, 20f)), 500f, -500f, page)
        assertEquals(100f, moved.area.centerX, 0.01f)
        assertEquals(0f, moved.area.centerY, 0.01f)
        val picture = MarkMath.resize(mark(MarkKind.PICTURE, Area(10f, 10f, 50f, 30f)), Corner.BOTTOM_RIGHT, 90f, 30f)
        assertEquals(Area(10f, 10f, 90f, 50f), picture.area)
        val box = MarkMath.resize(mark(MarkKind.RECTANGLE, Area(10f, 10f, 50f, 30f)), Corner.TOP_LEFT, 0f, 20f)
        assertEquals(Area(0f, 20f, 50f, 30f), box.area)
    }

    @Test fun signatureLandsInTheSamePlaceOnOtherPages() {
        val copy = MarkMath.onto(
            mark(MarkKind.PICTURE, Area(70f, 170f, 90f, 190f)), PageSize(100f, 200f), PageSize(200f, 400f), 3, 9
        )
        assertEquals(Area(140f, 340f, 180f, 380f), copy.area)
        assertEquals(3, copy.page)
    }

    @Test fun markedTextRunsFromWordToWordOverLines() {
        val words = line("one two three") + line("four five six", 20f)
        val areas = MarkMath.textBetween(words, 40f, 5f, 45f, 25f)
        assertEquals(2, areas.size)
        assertEquals(35f, areas[0].left, 0.01f)
        assertEquals(85f, areas[1].right, 0.01f)
        assertEquals(areas, MarkMath.textBetween(words, 45f, 25f, 40f, 5f))
    }

    @Test fun undoAndRedo() {
        val history = History()
        val one = EditState(listOf(mark(MarkKind.PEN, Area(0f, 0f, 1f, 1f))))
        history.push(one)
        history.push(one)
        history.undo()
        assertFalse(history.canUndo)
        history.redo()
        assertEquals(one, history.now)
        history.undo()
        history.push(EditState(fields = mapOf("a" to "b")))
        assertFalse(history.canRedo)
        assertTrue(history.canUndo)
    }

    @Test fun phonesAndEmailsAreFound() {
        fun found(text: String) = PrivateInfo.find(0, line(text)).map { it.text }
        assertEquals(listOf("+880 1711-123456"), found("Call +880 1711-123456 now"))
        assertEquals(listOf("০১৭১১১২৩৪৫৬"), found("ফোন ০১৭১১১২৩৪৫৬"))
        assertEquals(listOf("a.b@mail.example.com"), found("Email:a.b@mail.example.com please").map { it.removePrefix("Email:") })
        assertEquals(listOf("(555) 123-4567"), found("(555) 123-4567"))
        assertEquals(emptyList<String>(), found("Date 2026-12-25 total 1,250.00 item 42"))
    }

    @Test fun theWholePhoneNumberIsCovered() {
        val hit = PrivateInfo.find(2, line("Tel +880 1711 123456 end")).single()
        assertEquals(35f, hit.areas.single().left, 0.01f)
        assertEquals(35f + 40 + 5 + 40 + 5 + 60, hit.areas.single().right, 0.01f)
        assertEquals(2, hit.page)
    }
}
