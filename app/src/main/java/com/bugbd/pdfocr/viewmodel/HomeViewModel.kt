package com.bugbd.pdfocr.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bugbd.pdfocr.ui.Category
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class HomeViewModel : ViewModel() {
    // Where the library is; kept while switching tabs.
    var folderId = 0
    var inTrash = false
    var query = ""
    var favoritesOnly = false
    /** Locked folders opened with the screen lock, until they are left. */
    val openedFolders = mutableSetOf<Int>()

    private val _isLoading = MutableStateFlow(true)
    val isLoading = _isLoading.asStateFlow()

    /** The category chosen on Documents; kept here so Home can set it. */
    var filter: Category? = null

    var _cameraState = MutableStateFlow("None")

    var cameraState:StateFlow<String> = _cameraState

    fun setCameraState(value: String){
        //Utils.showLog(Utils.logTag_Doc,"setCameraState()")
        _cameraState.value = value
    }


    init {
        viewModelScope.launch {
            delay(300)
            _isLoading.value = false
        }
    }
}

enum class CameraUtils{
    None,
    TapToStartButton,
}