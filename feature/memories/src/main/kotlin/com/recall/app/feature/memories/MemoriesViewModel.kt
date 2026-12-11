package com.recall.app.feature.memories

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.MemoryCluster
import com.recall.app.core.model.MemoryGraphRepository
import com.recall.app.core.model.ScreenshotRepository
import com.recall.app.core.model.ScreenshotSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class MemoriesUiState(
    val suggested: List<MemoryCluster> = emptyList(),
    val accepted: List<MemoryCluster> = emptyList(),
    val availableScreenshots: List<ScreenshotSummary> = emptyList(),
    val isRecomputing: Boolean = false,
    val renamingCluster: MemoryCluster? = null,
    val addingToCluster: MemoryCluster? = null,
    val statusMessage: String? = null,
)

@HiltViewModel
class MemoriesViewModel @Inject constructor(
    private val memoryGraphRepository: MemoryGraphRepository,
    screenshotRepository: ScreenshotRepository,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalDialogState())

    val uiState: StateFlow<MemoriesUiState> = combine(
        memoryGraphRepository.observeClusters(),
        screenshotRepository.observeAll(includeSensitive = false),
        localState,
    ) { clusters, screenshots, local ->
        val indexedNonSensitive = screenshots.filter { !it.isSensitive }
        MemoriesUiState(
            suggested = clusters.filter { it.status == STATUS_SUGGESTED },
            accepted = clusters.filter { it.status == STATUS_ACCEPTED },
            availableScreenshots = indexedNonSensitive,
            isRecomputing = local.isRecomputing,
            renamingCluster = local.renamingCluster,
            addingToCluster = local.addingToCluster,
            statusMessage = local.statusMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MemoriesUiState(),
    )

    init {
        recomputeSuggestions(silent = true)
    }

    fun recomputeSuggestions(silent: Boolean = false) {
        viewModelScope.launch {
            localState.update { it.copy(isRecomputing = true, statusMessage = null) }
            val result = memoryGraphRepository.recomputeClusters()
            val message = when (result) {
                is AppResult.Success -> if (!silent) {
                    "Updated memories (${result.value} suggested bundle(s))"
                } else {
                    null
                }
                is AppResult.Failure -> result.error.message
            }
            localState.update { it.copy(isRecomputing = false, statusMessage = message) }
        }
    }

    fun acceptCluster(clusterId: String) {
        viewModelScope.launch {
            memoryGraphRepository.acceptCluster(clusterId, title = null)
        }
    }

    fun rejectCluster(clusterId: String) {
        viewModelScope.launch {
            memoryGraphRepository.rejectCluster(clusterId)
        }
    }

    fun openRenameDialog(cluster: MemoryCluster) {
        localState.update { it.copy(renamingCluster = cluster) }
    }

    fun dismissRenameDialog() {
        localState.update { it.copy(renamingCluster = null) }
    }

    fun confirmRename(clusterId: String, newTitle: String) {
        viewModelScope.launch {
            memoryGraphRepository.renameCluster(clusterId, newTitle)
            localState.update { it.copy(renamingCluster = null) }
        }
    }

    fun openAddMemberDialog(cluster: MemoryCluster) {
        localState.update { it.copy(addingToCluster = cluster) }
    }

    fun dismissAddMemberDialog() {
        localState.update { it.copy(addingToCluster = null) }
    }

    fun addMember(clusterId: String, screenshotId: String) {
        viewModelScope.launch {
            memoryGraphRepository.addScreenshotToCluster(clusterId, screenshotId)
            localState.update { it.copy(addingToCluster = null) }
        }
    }

    fun removeMember(clusterId: String, screenshotId: String) {
        viewModelScope.launch {
            memoryGraphRepository.removeScreenshotFromCluster(clusterId, screenshotId)
        }
    }

    fun clearStatusMessage() {
        localState.update { it.copy(statusMessage = null) }
    }

    private data class LocalDialogState(
        val isRecomputing: Boolean = false,
        val renamingCluster: MemoryCluster? = null,
        val addingToCluster: MemoryCluster? = null,
        val statusMessage: String? = null,
    )

    private companion object {
        const val STATUS_SUGGESTED = "SUGGESTED"
        const val STATUS_ACCEPTED = "ACCEPTED"
    }
}
