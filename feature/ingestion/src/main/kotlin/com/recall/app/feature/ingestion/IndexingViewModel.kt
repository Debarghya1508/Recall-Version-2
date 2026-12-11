package com.recall.app.feature.ingestion

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.media.ImportedSource
import com.recall.app.core.media.MediaIngestionCoordinator
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.AutoImportScope
import com.recall.app.core.model.ImportBatchSummary
import com.recall.app.core.model.IndexingJobStatus
import com.recall.app.core.model.MediaAccessLevel
import com.recall.app.core.model.MediaAutoSyncManager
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
    val autoImportEnabled: Boolean = true,
    val autoImportScope: AutoImportScope = AutoImportScope.ALL_PHOTOS,
    val mediaAccessLevel: MediaAccessLevel = MediaAccessLevel.NONE,
)

@HiltViewModel
class IndexingViewModel @Inject constructor(
    private val screenshotRepository: ScreenshotRepository,
    private val ingestionCoordinator: MediaIngestionCoordinator,
    private val mediaAutoSyncManager: MediaAutoSyncManager,
    private val preferencesRepository: UserPreferencesRepository,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalState())
    private val accessLevelFlow = MutableStateFlow(mediaAutoSyncManager.currentAccessLevel())

    val uiState: StateFlow<IndexingUiState> = combine(
        screenshotRepository.observeIndexingJobs(),
        preferencesRepository.preferences,
        localState,
        accessLevelFlow,
    ) { jobs, prefs, local, access ->
        IndexingUiState(
            jobs = jobs,
            lastBatch = local.lastBatch,
            statusMessage = local.statusMessage,
            isImporting = local.isImporting,
            autoImportEnabled = prefs.autoImportScreenshots,
            autoImportScope = prefs.autoImportScope,
            mediaAccessLevel = access,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = IndexingUiState(),
    )

    fun refreshPermissionAndSync() {
        val level = mediaAutoSyncManager.currentAccessLevel()
        accessLevelFlow.value = level
        if (level != MediaAccessLevel.NONE) {
            syncDeviceLibrary()
        }
    }

    fun onMediaPermissionGranted() {
        val level = mediaAutoSyncManager.currentAccessLevel()
        accessLevelFlow.value = level
        viewModelScope.launch {
            preferencesRepository.setAutoImportScreenshots(true)
            if (level != MediaAccessLevel.NONE) {
                mediaAutoSyncManager.ensureAutoSyncScheduled()
                syncDeviceLibrary()
            } else {
                localState.value = localState.value.copy(
                    statusMessage = "Storage permission declined — use Pick Screenshots below.",
                )
            }
        }
    }

    fun setAutoImportScope(scope: AutoImportScope) {
        viewModelScope.launch {
            preferencesRepository.setAutoImportScope(scope)
            if (mediaAutoSyncManager.currentAccessLevel() != MediaAccessLevel.NONE) {
                syncDeviceLibrary()
            }
        }
    }

    fun syncDeviceLibrary() {
        viewModelScope.launch {
            accessLevelFlow.value = mediaAutoSyncManager.currentAccessLevel()
            localState.value = localState.value.copy(isImporting = true, statusMessage = "Scanning library...")
            when (val result = mediaAutoSyncManager.syncNow()) {
                is AppResult.Success -> {
                    val s = result.value
                    val tail = if (s.hasMorePending) " (more continuing in background)" else ""
                    localState.value = LocalState(
                        statusMessage = "Auto-synced ${s.newlyQueuedCount} new • " +
                            "${s.skippedAlreadyIndexedCount} already indexed$tail",
                        isImporting = false,
                    )
                }
                is AppResult.Failure -> {
                    localState.value = LocalState(statusMessage = result.error.message, isImporting = false)
                }
            }
        }
    }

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
