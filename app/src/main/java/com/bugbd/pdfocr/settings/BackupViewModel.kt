package com.bugbd.pdfocr.settings

import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.bugbd.pdfocr.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface BackupState {
    data object Idle : BackupState
    data class Running(val message: Int) : BackupState
    data class Finished(val message: Int, val result: Backup.Result? = null) : BackupState
}

/** Backing up and restoring outlive the screen, so rotating the phone cannot cut a file in half. */
class BackupViewModel(application: Application) : AndroidViewModel(application) {
    val state = MutableLiveData<BackupState>(BackupState.Idle)

    fun backUp(target: Uri) = run(R.string.backup_running) { context ->
        try {
            val result = Backup.write(context, target)
            BackupState.Finished(if (result.skipped == 0) R.string.backup_done else R.string.backup_done_some, result)
        } catch (e: Exception) {
            // Half a backup looks like a whole one, so it must not stay.
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
            BackupState.Finished(R.string.backup_failed)
        }
    }

    fun restore(source: Uri) = run(R.string.restore_running) { context ->
        try {
            BackupState.Finished(R.string.restore_done, Backup.restore(context, source))
        } catch (e: Backup.NotABackup) {
            BackupState.Finished(R.string.restore_not_backup)
        } catch (e: Exception) {
            BackupState.Finished(R.string.restore_failed)
        }
    }

    private fun run(message: Int, work: suspend (Application) -> BackupState) {
        if (state.value is BackupState.Running) return
        state.value = BackupState.Running(message)
        viewModelScope.launch {
            state.value = withContext(Dispatchers.IO) { work(getApplication()) }
        }
    }
}
