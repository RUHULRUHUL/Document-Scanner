package com.bugbd.pdfocr.ocr

import android.app.Application
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.bugbd.pdfocr.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface OcrState {
    data object Idle : OcrState
    data class Running(val progress: OcrProgress?) : OcrState
    data class Done(val result: OcrResult) : OcrState
    data class Failed(val message: String) : OcrState
}

/** Keeps recognition running across rotation and other configuration changes. */
class OcrViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableLiveData<OcrState>(OcrState.Idle)
    val state: LiveData<OcrState> = _state
    private var job: Job? = null

    val selectedLanguages = linkedSetOf(OcrLanguage.ENGLISH)

    fun start(inputs: List<Uri>) {
        if (inputs.isEmpty() || job?.isActive == true) return
        val languages = selectedLanguages.toList()
        _state.value = OcrState.Running(null)
        job = viewModelScope.launch {
            _state.value = try {
                OcrState.Done(
                    OcrProcessor.run(getApplication(), inputs, languages) { _state.postValue(OcrState.Running(it)) }
                )
            } catch (e: CancellationException) {
                _state.value = OcrState.Idle
                throw e
            } catch (e: NoTextException) {
                OcrState.Failed(string(R.string.error_no_text))
            } catch (e: OcrFailedException) {
                OcrState.Failed(e.problems.take(5).joinToString("\n").ifEmpty { string(R.string.error_no_pages) })
            } catch (e: Throwable) {
                OcrState.Failed(string(ocrErrorRes(e)))
            }
        }
    }

    private fun string(id: Int) = ContextCompat.getContextForLanguage(getApplication()).getString(id)

    fun cancel() {
        job?.cancel()
    }

    fun consume() {
        _state.value = OcrState.Idle
    }
}
