package com.bugbd.pdfocr

import com.bugbd.pdfocr.library.LibraryRules
import com.bugbd.pdfocr.library.Sort
import com.bugbd.pdfocr.model.Folder
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.ui.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRulesTest {
    private val folders = listOf(Folder(1, "School"), Folder(2, "2026", parentId = 1), Folder(3, "Private", locked = true))
    private val files = listOf(
        ScanFile(id = 1, fileName = "b.pdf", time = 2, textContent = "electricity bill"),
        ScanFile(id = 2, fileName = "a.jpg", time = 1, folderId = 2, tags = "exam, math", favorite = true),
        ScanFile(id = 3, fileName = "secret.pdf", time = 3, folderId = 3, textContent = "bank password"),
        ScanFile(id = 4, fileName = "lost.txt", time = 4, folderId = 99)
    )

    private fun ids(
        folder: Int = 0, query: String = "", category: Category? = null, favorites: Boolean = false,
        sort: Sort = Sort.NEWEST, opened: Set<Int> = emptySet()
    ) = LibraryRules.visible(files, folders, folder, query, category, favorites, sort, mapOf(1 to 5L, 4 to 9L), opened)
        .map { it.id }

    @Test fun showsOneFolderAndRescuesLostDocuments() {
        assertEquals(listOf(4, 1), ids())
        assertEquals(listOf(2), ids(folder = 2))
        assertEquals(listOf(1, 4), ids(sort = Sort.NAME))
        assertEquals(listOf(4, 1), ids(sort = Sort.SIZE))
    }

    @Test fun searchesEverywhereByNameTagAndText() {
        assertEquals(listOf(1), ids(query = "ELECTRICITY"))
        assertEquals(listOf(2), ids(query = "math"))
        assertEquals(listOf(3), ids(query = "secret"))
        assertEquals(listOf(2), ids(favorites = true))
        assertEquals(listOf(2), ids(query = "a", category = Category.IMAGE))
    }

    @Test fun wordsInLockedDocumentsStayHidden() {
        assertTrue(ids(query = "password").isEmpty())
        assertEquals(listOf(3), ids(query = "password", opened = setOf(3)))
        assertTrue(LibraryRules.locked(files[2], folders))
        assertFalse(LibraryRules.locked(files[1], folders))
    }

    @Test fun foldersNestAndLoopsEnd() {
        assertEquals(setOf(1, 2), LibraryRules.subtree(1, folders))
        assertEquals(listOf(2, 1), LibraryRules.chain(2, folders).map { it.id })
        val loop = listOf(Folder(1, "a", parentId = 2), Folder(2, "b", parentId = 1))
        assertEquals(2, LibraryRules.chain(1, loop).size)
        assertEquals(listOf("Tax", "home"), LibraryRules.tags(" Tax, ,home,tax "))
    }
}
