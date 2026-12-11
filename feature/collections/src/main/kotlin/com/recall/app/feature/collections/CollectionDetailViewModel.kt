package com.recall.app.feature.collections

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.CollectionRepository
import com.recall.app.core.model.CollectionWithCount
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.model.SmartCategory
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class CategoryEditorState(val screenshotId: String, val selectedCategoryIds: Set<String>)

@Immutable
data class CollectionDetailUiState(
    val collectionId: String = "",
    val collectionName: String = "",
    val isSensitiveCollection: Boolean = false,
    val revealSensitivePreviews: Boolean = false,
    val screenshots: List<ScreenshotSummary> = emptyList(),
    val availableCollections: List<CollectionWithCount> = emptyList(),
    val editorState: CategoryEditorState? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class CollectionDetailViewModel @Inject constructor(private val collectionRepository: CollectionRepository) :
    ViewModel() {

    private val _uiState = MutableStateFlow(CollectionDetailUiState())
    val uiState: StateFlow<CollectionDetailUiState> = _uiState.asStateFlow()

    private var observedId: String? = null
    private var observerJob: Job? = null

    fun initialize(collectionId: String) {
        if (observedId == collectionId) return
        observedId = collectionId
        val isSensitive = collectionId == SmartCategory.SENSITIVE_INFO.collectionId
        _uiState.update {
            it.copy(
                collectionId = collectionId,
                isSensitiveCollection = isSensitive,
                revealSensitivePreviews = false,
            )
        }

        observerJob?.cancel()
        observerJob = viewModelScope.launch {
            combine(
                collectionRepository.observeCollectionName(collectionId),
                collectionRepository.observeScreenshotsInCollection(collectionId),
                collectionRepository.observeCollections(),
            ) { name, screenshots, allCollections ->
                Triple(name, screenshots, allCollections)
            }.collect { (name, screenshots, allCollections) ->
                _uiState.update {
                    it.copy(
                        collectionName = name,
                        screenshots = screenshots,
                        availableCollections = allCollections,
                    )
                }
            }
        }
    }

    fun toggleRevealSensitivePreviews() {
        _uiState.update { it.copy(revealSensitivePreviews = !it.revealSensitivePreviews) }
    }

    fun toggleFavorite(screenshotId: String) {
        viewModelScope.launch {
            collectionRepository.toggleFavorite(screenshotId)
        }
    }

    fun openCategoryEditor(screenshotId: String) {
        viewModelScope.launch {
            when (val res = collectionRepository.getCategoryIdsForScreenshot(screenshotId)) {
                is AppResult.Success -> _uiState.update {
                    it.copy(editorState = CategoryEditorState(screenshotId, res.value.toSet()))
                }
                is AppResult.Failure -> _uiState.update {
                    it.copy(errorMessage = res.error.message)
                }
            }
        }
    }

    fun toggleEditorCategory(collectionId: String) {
        _uiState.update { state ->
            val current = state.editorState ?: return@update state
            val nextSet = if (collectionId in current.selectedCategoryIds) {
                current.selectedCategoryIds - collectionId
            } else {
                current.selectedCategoryIds + collectionId
            }
            state.copy(editorState = current.copy(selectedCategoryIds = nextSet))
        }
    }

    fun dismissCategoryEditor() {
        _uiState.update { it.copy(editorState = null) }
    }

    fun saveEditedCategories() {
        val editor = _uiState.value.editorState ?: return
        viewModelScope.launch {
            when (
                val res = collectionRepository.updateScreenshotCategories(
                    editor.screenshotId,
                    editor.selectedCategoryIds.toList(),
                )
            ) {
                is AppResult.Success -> _uiState.update { it.copy(editorState = null, errorMessage = null) }
                is AppResult.Failure -> _uiState.update { it.copy(errorMessage = res.error.message) }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}
