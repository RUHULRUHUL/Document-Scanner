package com.bugbd.pdfocr.library

import com.bugbd.pdfocr.model.Folder
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.ui.Category

enum class Sort { NEWEST, OLDEST, NAME, SIZE, OPENED }

/** What the library shows: pure rules, so they can be tested without a phone. */
object LibraryRules {
    fun tags(text: String): List<String> =
        text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    /** "Bill 01", "Bill 02" and so on, with as many digits as the last one needs so they sort in order. */
    fun numbered(name: String, count: Int): List<String> {
        val digits = count.toString().length
        return (1..count).map { "${name.trim()} ${it.toString().padStart(digits, '0')}" }
    }

    /** Whether a document trashed at [deletedAt] has stayed its [days]; with 0 days it stays for good. */
    fun expired(deletedAt: Long, now: Long, days: Int) =
        days > 0 && deletedAt > 0 && now - deletedAt > days * 24L * 60 * 60 * 1000

    /** The folder and every folder around it, nearest first. A damaged loop stops instead of hanging. */
    fun chain(folderId: Int, folders: List<Folder>): List<Folder> {
        val byId = folders.associateBy { it.id }
        val result = mutableListOf<Folder>()
        var next = byId[folderId]
        while (next != null && next !in result) {
            result += next
            next = byId[next.parentId]
        }
        return result
    }

    /** The folder and everything inside it. */
    fun subtree(folderId: Int, folders: List<Folder>): Set<Int> {
        val result = mutableSetOf(folderId)
        do {
            val added = folders.filter { it.parentId in result && it.id !in result }
            result.addAll(added.map { it.id })
        } while (added.isNotEmpty())
        return result
    }

    /** Locked itself, or inside a locked folder that has not been opened. */
    fun locked(document: ScanFile, folders: List<Folder>, opened: Set<Int> = emptySet()) =
        document.locked || chain(document.folderId, folders).any { it.locked && it.id !in opened }

    /**
     * The documents to list. Without a search or the favorites filter only the open folder is shown;
     * with one, everything is searched. Words inside a locked document are never matched.
     */
    fun visible(
        all: List<ScanFile>,
        folders: List<Folder>,
        folderId: Int,
        query: String,
        category: Category?,
        favoritesOnly: Boolean,
        sort: Sort,
        sizes: Map<Int, Long> = emptyMap(),
        opened: Set<Int> = emptySet()
    ): List<ScanFile> {
        val wanted = query.trim()
        val here = wanted.isEmpty() && !favoritesOnly
        val known = folders.map { it.id }.toSet()
        val found = all.filter { document ->
            val folder = if (document.folderId in known) document.folderId else 0
            (!here || folder == folderId) &&
                (category == null || Category.of(document.fileName, document.fileUrl) == category) &&
                (!favoritesOnly || document.favorite) &&
                (wanted.isEmpty() || document.fileName.contains(wanted, true) ||
                    tags(document.tags).any { it.contains(wanted, true) } ||
                    (!locked(document, folders, opened) && document.textContent?.contains(wanted, true) == true))
        }
        return when (sort) {
            Sort.NEWEST -> found.sortedByDescending { it.time }
            Sort.OLDEST -> found.sortedBy { it.time }
            Sort.NAME -> found.sortedBy { it.fileName.lowercase() }
            Sort.SIZE -> found.sortedByDescending { sizes[it.id] ?: 0L }
            Sort.OPENED -> found.sortedByDescending { maxOf(it.openedAt, it.time) }
        }
    }
}
