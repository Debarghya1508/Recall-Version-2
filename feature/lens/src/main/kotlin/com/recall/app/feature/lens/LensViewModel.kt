package com.recall.app.feature.lens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.model.ScreenshotDetail
import com.recall.app.core.model.ScreenshotRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class LensViewModel @Inject constructor(private val screenshotRepository: ScreenshotRepository) : ViewModel() {
    fun observeScreenshot(id: String): StateFlow<ScreenshotDetail?> {
        val flow: Flow<ScreenshotDetail?> = screenshotRepository.observeById(id)
        return flow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )
    }
}
