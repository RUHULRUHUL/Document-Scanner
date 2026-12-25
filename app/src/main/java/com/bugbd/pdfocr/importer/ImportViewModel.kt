package com.bugbd.pdfocr.importer

import android.app.Application
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.bugbd.pdfocr.R
import com.bugbd.pdfocr.helper.DocumentStore
import com.bugbd.pdfocr.helper.Utils
import com.bugbd.pdfocr.local_bd.ScannerDB
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.model.ScanHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ImportState(
    val candidates: List<Candidate> = emptyList(),
    val chosen: Set<Int> = emptySet(),
    /** What is being worked on; null when waiting for the user. */
    val progress: Pair<Int, Int>? = null,
    val saving: Boolean = false,
    /** Set once everything chosen has been handled: how many were added and how many failed. */
    val done: Pair<Int, Int>? = null
)

/** Reading and saving carry on while the screen turns. */
class ImportViewModel(application: Application) : AndroidViewModel(application) {
    val state = MutableLiveData(ImportState())
    private var session: File? = null
    private var job: Job? = null
    private val context get() = getApplication<Application>()

    fun read(uris: List<Uri>) {
        if (session != null) return
        // Copies left behind by an import that was never finished.
        Imports.folder(context).deleteRecursively()
        val folder = File(Imports.folder(context), System.currentTimeMillis().toString()).also { session = it }
        job = viewModelScope.launch {
            val existing = withContext(Dispatchers.IO) { Imports.existing(context) }
            uris.forEachIndexed { index, uri ->
                state.value = state.value!!.copy(progress = index + 1 to uris.size)
                val candidate = withContext(Dispatchers.IO) { Imports.inspect(context, uri, folder, index, existing) }
                val now = state.value!!
                state.value = now.copy(
                    candidates = now.candidates + candidate,
                    // A second copy is added only when asked for.
                    chosen = if (candidate.status == ImportStatus.READY || candidate.status == ImportStatus.PROTECTED) now.chosen + index else now.chosen
                )
            }
            state.value = state.value!!.copy(progress = null)
        }
    }

    /** Stops reading; what has been checked can still be imported. */
    fun stopReading() {
        job?.cancel()
        state.value = state.value!!.copy(progress = null)
    }

    fun toggle(index: Int) {
        val now = state.value!!
        if (now.saving || !now.candidates[index].usable) return
        state.value = now.copy(chosen = if (index in now.chosen) now.chosen - index else now.chosen + index)
    }

    fun save() {
        val start = state.value!!
        if (start.saving || start.progress != null || start.chosen.isEmpty()) return
        state.value = start.copy(saving = true)
        val description = ContextCompat.getContextForLanguage(context).getString(R.string.history_imported)
        job = viewModelScope.launch {
            val dao = ScannerDB.getInstance(context).scannerDao()
            var added = 0
            var failed = 0
            val chosen = start.chosen.sorted()
            chosen.forEachIndexed { done, index ->
                state.value = state.value!!.copy(progress = done + 1 to chosen.size)
                val candidate = start.candidates[index]
                try {
                    val file = withContext(Dispatchers.IO) {
                        DocumentStore.import(context, Uri.fromFile(candidate.temporary), candidate.name)
                    }
                    val time = Utils.getCurrentTimeMills()
                    dao.insertScanFile(
                        ScanFile(fileName = file.name, fileUrl = DocumentStore.uriFor(context, file).toString(), time = time)
                    )
                    dao.insertScanHistory(ScanHistory(title = file.name, description = description, time = time))
                    added++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                }
            }
            state.value = state.value!!.copy(progress = null, saving = false, done = added to failed)
        }
    }

    fun discard() {
        job?.cancel()
        session?.deleteRecursively()
    }
}
