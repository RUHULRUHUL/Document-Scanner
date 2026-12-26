package com.bugbd.pdfocr.editor

import com.bugbd.pdfocr.settings.AppSettings
import android.app.Application
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.helper.PdfBitmapCache
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.model.ScanHistory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface SaveState {
    data object Idle : SaveState
    data class Saving(val page: Int, val pageCount: Int) : SaveState
    data object Saved : SaveState
    data object Failed : SaveState
}

/** Saving outlives the screen, so rotating the phone cannot leave half a document behind. */
class EditorViewModel(application: Application) : AndroidViewModel(application) {
    val state = MutableLiveData<SaveState>(SaveState.Idle)

    fun save(project: Project) {
        if (state.value is SaveState.Saving) return
        state.value = SaveState.Saving(1, project.pages.size)
        viewModelScope.launch {
            state.value = try {
                store(project)
                SaveState.Saved
            } catch (e: Exception) {
                SaveState.Failed
            } catch (e: OutOfMemoryError) {
                SaveState.Failed
            }
        }
    }

    private suspend fun store(project: Project) {
        val context = getApplication<Application>()
        val dao = ScannerDB.getInstance(context).scannerDao()
        val documentId = project.folder.name.removePrefix("doc-").toIntOrNull()
        val existing = documentId?.let { dao.scanFile(it) }
        val kept = existing?.let { DocumentStore.fileFor(context, it.fileUrl) }
        val settings = AppSettings(context)
        val target = kept ?: settings.newScanFile(context, "pdf")
        withContext(Dispatchers.IO) {
            project.export(target, settings.imageQuality) { page -> state.postValue(SaveState.Saving(page, project.pages.size)) }
        }
        val time = Utils.getCurrentTimeMills()
        val url = DocumentStore.uriFor(context, target).toString()
        if (existing != null && kept != null) {
            dao.updateScanFile(existing.copy(time = time, textContent = null))
            PdfBitmapCache.remove(existing.fileUrl)
            withContext(Dispatchers.IO) { project.attachTo(context, existing.id) }
        } else {
            val id = dao.insertScanFile(ScanFile(fileName = target.name, fileUrl = url, time = time)).toInt()
            withContext(Dispatchers.IO) { project.attachTo(context, id) }
            val description = ContextCompat.getContextForLanguage(context).getString(R.string.history_scanned_pdf)
            dao.insertScanHistory(ScanHistory(title = target.name, description = description, time = time))
            // A copy in Downloads, as before. Later edits change the document in the app only.
            Utils.savePdfToGallery(context, target)
        }
    }
}
