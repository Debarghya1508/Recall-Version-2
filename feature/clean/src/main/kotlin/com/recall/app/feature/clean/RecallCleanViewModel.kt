package com.recall.app.feature.clean

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.CleanupOverview
import com.recall.app.core.model.DuplicateCluster
import com.recall.app.core.model.DuplicateRepository
import com.recall.app.core.model.DuplicateSensitivity
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class RecallCleanUiState(
    val overview: CleanupOverview = CleanupOverview(
        exactGroups = emptyList(),
        nearDuplicateGroups = emptyList(),
        clutterItems = emptyList(),
        totalReclaimableBytes = 0L,
    ),
    val selectedIds: Set<String> = emptySet(),
    val selectedSavingsBytes: Long = 0L,
    val sensitivity: DuplicateSensitivity = DuplicateSensitivity.BALANCED,
    val comparingCluster: DuplicateCluster? = null,
    val isScanning: Boolean = false,
    val showDeleteConfirmDialog: Boolean = false,
    val statusMessage: String? = null,
) {
    val selectedCount: Int
        get() = selectedIds.size
}

@HiltViewModel
class RecallCleanViewModel @Inject constructor(
    private val duplicateRepository: DuplicateRepository,
    private val preferencesRepository: UserPreferencesRepository,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalCleanState())

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<RecallCleanUiState> = preferencesRepository.preferences
        .flatMapLatest { prefs ->
            duplicateRepository.observeCleanupOverview(includeSensitive = prefs.includeSensitiveInSearch)
                .combine(localState) { overview, local ->
                    Triple(prefs.duplicateSensitivity, overview, local)
                }
        }
        .combine(localState) { (sensitivity, overview, _), local ->
            val sizeById = buildMap {
                overview.exactGroups.forEach { grp -> grp.items.forEach { put(it.screenshot.id, it.fileSizeBytes) } }
                overview.nearDuplicateGroups.forEach { grp ->
                    grp.items.forEach { put(it.screenshot.id, it.fileSizeBytes) }
                }
                overview.clutterItems.forEach { put(it.screenshot.id, it.fileSizeBytes) }
            }
            val selectedValid = local.selectedIds.intersect(sizeById.keys)
            val savings = selectedValid.sumOf { sizeById[it] ?: 0L }
            val updatedCompare = local.comparingClusterId?.let { cmpId ->
                (overview.exactGroups + overview.nearDuplicateGroups).firstOrNull { it.id == cmpId }
            }
            RecallCleanUiState(
                overview = overview,
                selectedIds = selectedValid,
                selectedSavingsBytes = savings,
                sensitivity = sensitivity,
                comparingCluster = updatedCompare,
                isScanning = local.isScanning,
                showDeleteConfirmDialog = local.showDeleteConfirmDialog,
                statusMessage = local.statusMessage,
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = RecallCleanUiState(),
        )

    init {
        rescan(silent = true)
    }

    fun rescan(silent: Boolean = false) {
        viewModelScope.launch {
            localState.update { it.copy(isScanning = true, statusMessage = null) }
            val prefs = preferencesRepository.preferences.first()
            val res = duplicateRepository.scanDuplicatesAndClutter(
                includeSensitive = prefs.includeSensitiveInSearch,
                sensitivity = prefs.duplicateSensitivity,
            )
            val msg = when (res) {
                is AppResult.Success -> if (!silent) "Scan finished (${res.value} duplicate group(s))" else null
                is AppResult.Failure -> res.error.message
            }
            localState.update { it.copy(isScanning = false, statusMessage = msg) }
        }
    }

    fun setSensitivity(sensitivity: DuplicateSensitivity) {
        viewModelScope.launch {
            preferencesRepository.setDuplicateSensitivity(sensitivity)
            rescan(silent = false)
        }
    }

    fun selectAllExtrasInTab(tabIndex: Int) {
        val overview = uiState.value.overview
        val idsToSelect = when (tabIndex) {
            0 -> overview.exactGroups.flatMap { grp ->
                grp.items.filterNot { it.isRecommendedKeep }.map { it.screenshot.id }
            }
            1 -> overview.nearDuplicateGroups.flatMap { grp ->
                grp.items.filterNot { it.isRecommendedKeep }.map { it.screenshot.id }
            }
            else -> overview.clutterItems.map { it.screenshot.id }
        }.toSet()
        if (idsToSelect.isNotEmpty()) {
            localState.update { it.copy(selectedIds = it.selectedIds + idsToSelect) }
        }
    }

    fun restoreDismissedGroups() {
        viewModelScope.launch {
            val res = duplicateRepository.restoreDismissedGroups()
            if (res is AppResult.Success) {
                localState.update { it.copy(statusMessage = "Restored ${res.value} dismissed group(s)") }
                rescan(silent = true)
            }
        }
    }

    fun openComparison(cluster: DuplicateCluster) {
        localState.update { it.copy(comparingClusterId = cluster.id) }
    }

    fun closeComparison() {
        localState.update { it.copy(comparingClusterId = null) }
    }

    fun toggleSelection(screenshotId: String) {
        localState.update { state ->
            val next = if (screenshotId in state.selectedIds) {
                state.selectedIds - screenshotId
            } else {
                state.selectedIds + screenshotId
            }
            state.copy(selectedIds = next)
        }
    }

    fun selectNonBestInGroup(cluster: DuplicateCluster) {
        val extras = cluster.items.filterNot { it.isRecommendedKeep }.map { it.screenshot.id }.toSet()
        localState.update { it.copy(selectedIds = it.selectedIds + extras) }
    }

    fun clearSelection() {
        localState.update { it.copy(selectedIds = emptySet()) }
    }

    fun dismissGroup(groupId: String) {
        viewModelScope.launch {
            duplicateRepository.dismissGroup(groupId)
            localState.update { it.copy(statusMessage = "Marked group as distinct (will not re-suggest)") }
        }
    }

    fun openDeleteConfirmation() {
        if (uiState.value.selectedIds.isEmpty()) return
        localState.update { it.copy(showDeleteConfirmDialog = true) }
    }

    fun dismissDeleteConfirmation() {
        localState.update { it.copy(showDeleteConfirmDialog = false) }
    }

    fun confirmDeleteSelected(deleteSystemMedia: Boolean) {
        val ids = uiState.value.selectedIds.toList()
        localState.update { it.copy(showDeleteConfirmDialog = false) }
        if (ids.isEmpty()) return

        viewModelScope.launch {
            val result = duplicateRepository.markDeleteCandidates(ids, deleteSystemMedia)
            val msg = when (result) {
                is AppResult.Success ->
                    "Removed ${result.value.removedFromRecallCount} screenshot(s) from Recall"
                is AppResult.Failure -> result.error.message
            }
            localState.update { it.copy(selectedIds = emptySet(), statusMessage = msg) }
        }
    }

    fun collectSelectedMediaUris(): List<String> {
        val selected = uiState.value.selectedIds
        val overview = uiState.value.overview
        val allItems = buildList {
            overview.exactGroups.forEach { addAll(it.items.map { item -> item.screenshot }) }
            overview.nearDuplicateGroups.forEach { addAll(it.items.map { item -> item.screenshot }) }
            overview.clutterItems.forEach { add(it.screenshot) }
        }
        return allItems
            .filter { it.id in selected }
            .mapNotNull { it.sourceUri }
            .filter { it.startsWith("content://") }
            .distinct()
    }

    fun clearStatusMessage() {
        localState.update { it.copy(statusMessage = null) }
    }

    private data class LocalCleanState(
        val selectedIds: Set<String> = emptySet(),
        val comparingClusterId: String? = null,
        val isScanning: Boolean = false,
        val showDeleteConfirmDialog: Boolean = false,
        val statusMessage: String? = null,
    )
}
