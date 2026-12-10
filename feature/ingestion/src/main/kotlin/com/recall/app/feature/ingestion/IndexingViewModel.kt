package com.recall.app.feature.ingestion

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.media.ImportedSource
import com.recall.app.core.media.MediaIngestionCoordinator
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ImportBatchSummary
import com.recall.app.core.model.IndexingJobStatus
import com.recall.app.core.model.ScreenshotRepository
import com.recall.app.core.model.ScreenshotSourceType
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class IndexingUiState(
    val jobs: List<IndexingJobStatus> = emptyList(),
    val lastBatch: ImportBatchSummary? = null,
    val statusMessage: String? = null,
    val isImporting: Boolean = false,
)

@HiltViewModel
class IndexingViewModel @Inject constructor(
    private val screenshotRepository: ScreenshotRepository,
    private val ingestionCoordinator: MediaIngestionCoordinator,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalState())

    val uiState: StateFlow<IndexingUiState> = combine(
        screenshotRepository.observeIndexingJobs(),
        localState,
    ) { jobs, local ->
        IndexingUiState(
            jobs = jobs,
            lastBatch = local.lastBatch,
            statusMessage = local.statusMessage,
            isImporting = local.isImporting,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = IndexingUiState(),
    )

    fun importPickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            localState.value = localState.value.copy(isImporting = true, statusMessage = null)
            val sources = uris.map { ImportedSource(it.toString(), ScreenshotSourceType.PHOTO_PICKER) }
            when (val result = ingestionCoordinator.enqueueImport(sources)) {
                is AppResult.Success -> {
                    localState.value = LocalState(
                        lastBatch = result.value,
                        statusMessage = "Queued ${result.value.enqueuedCount} • " +
                            "Skipped ${result.value.deduplicatedSkippedCount} duplicates",
                        isImporting = false,
                    )
                }
                is AppResult.Failure -> {
                    localState.value = LocalState(
                        statusMessage = result.error.message,
                        isImporting = false,
                    )
                }
            }
        }
    }

    fun loadDemoDataset() {
        viewModelScope.launch {
            localState.value = localState.value.copy(isImporting = true, statusMessage = null)
            when (val result = ingestionCoordinator.enqueueDemoDataset()) {
                is AppResult.Success -> {
                    localState.value = LocalState(
                        lastBatch = result.value,
                        statusMessage = "Demo set queued (${result.value.enqueuedCount} new, " +
                            "${result.value.deduplicatedSkippedCount} already present)",
                        isImporting = false,
                    )
                }
                is AppResult.Failure -> {
                    localState.value = LocalState(statusMessage = result.error.message, isImporting = false)
                }
            }
        }
    }

    fun retryFailed() {
        viewModelScope.launch {
            screenshotRepository.retryFailedJobs()
        }
    }

    fun cancelAll() {
        viewModelScope.launch {
            screenshotRepository.cancelActiveJobs()
        }
    }

    private data class LocalState(
        val lastBatch: ImportBatchSummary? = null,
        val statusMessage: String? = null,
        val isImporting: Boolean = false,
    )
}
