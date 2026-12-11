package com.recall.app.feature.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.recall.app.core.database.dao.MemoryClusterDao
import com.recall.app.core.database.dao.ReminderDao
import com.recall.app.core.database.dao.ScreenshotDao
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.BatchActionRepository
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaAccessLevel
import com.recall.app.core.model.MediaAutoSyncManager
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.ScreenshotRepository
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallSearchPill
import com.recall.app.core.ui.components.ScreenshotGridCard
import com.recall.app.core.ui.permissions.MediaPermissionHelper
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class HomeUiState(
    val totalIndexedCount: Int = 0,
    val activeJobsCount: Int = 0,
    val remindersCount: Int = 0,
    val clustersCount: Int = 0,
    val vaultedCount: Int = 0,
    val autoImportEnabled: Boolean = true,
    val mediaAccessLevel: MediaAccessLevel = MediaAccessLevel.NONE,
    val recentScreenshots: List<ScreenshotSummary> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val statusMessage: String? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    screenshotDao: ScreenshotDao,
    reminderDao: ReminderDao,
    memoryClusterDao: MemoryClusterDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val mediaAutoSyncManager: MediaAutoSyncManager,
    private val batchActionRepository: BatchActionRepository,
    private val screenshotRepository: ScreenshotRepository,
) : ViewModel() {

    private val accessLevelFlow = MutableStateFlow(mediaAutoSyncManager.currentAccessLevel())
    private val selectedIdsFlow = MutableStateFlow<Set<String>>(emptySet())
    private val statusMessageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<HomeUiState> = combine(
        screenshotDao.observeAll(includeSensitive = false),
        screenshotDao.observeIncompleteJobs(),
        reminderDao.observeReminders(),
        memoryClusterDao.observeClusters(),
        preferencesRepository.preferences,
        accessLevelFlow,
        selectedIdsFlow,
        statusMessageFlow,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val screenshots = values[0] as List<com.recall.app.core.database.entity.ScreenshotEntity>

        @Suppress("UNCHECKED_CAST")
        val jobs = values[1] as List<com.recall.app.core.database.entity.ScreenshotEntity>

        @Suppress("UNCHECKED_CAST")
        val reminders = values[2] as List<Any>

        @Suppress("UNCHECKED_CAST")
        val clusters = values[3] as List<Any>
        val prefs = values[4] as com.recall.app.core.datastore.UserPreferences
        val access = values[5] as MediaAccessLevel

        @Suppress("UNCHECKED_CAST")
        val selected = values[6] as Set<String>
        val statusMsg = values[7] as String?

        HomeUiState(
            totalIndexedCount = screenshots.size,
            activeJobsCount = jobs.size,
            remindersCount = reminders.size,
            clustersCount = clusters.size,
            vaultedCount = screenshots.count { it.isVaulted },
            autoImportEnabled = prefs.autoImportScreenshots,
            mediaAccessLevel = access,
            selectedIds = selected,
            statusMessage = statusMsg,
            recentScreenshots = screenshots.take(12).map { entity ->
                ScreenshotSummary(
                    id = entity.id,
                    thumbnailPath = entity.thumbnailPath,
                    sourceUri = entity.sourceUri,
                    mediaStatus = MediaStatus.valueOf(entity.mediaStatus),
                    indexingStatus = IndexingStatus.valueOf(entity.indexingStatus),
                    capturedAtMs = entity.capturedAtMs,
                    contentDateMs = entity.contentDateMs,
                    isFavorite = entity.isFavorite,
                    isSensitive = entity.isSensitive,
                    isDemo = entity.isDemo,
                    categories = emptyList(),
                    isVaulted = entity.isVaulted,
                )
            },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(),
    )

    fun toggleSelection(id: String) {
        val current = selectedIdsFlow.value
        selectedIdsFlow.value = if (id in current) current - id else current + id
    }

    fun clearSelection() {
        selectedIdsFlow.value = emptySet()
    }

    fun consumeStatusMessage() {
        statusMessageFlow.value = null
    }

    fun batchFavoriteSelected() {
        val ids = selectedIdsFlow.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            batchActionRepository.batchSetFavorite(ids, true)
            selectedIdsFlow.value = emptySet()
            statusMessageFlow.value = "Starred ${ids.size} item(s)"
        }
    }

    fun batchMarkSensitiveSelected() {
        val ids = selectedIdsFlow.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            batchActionRepository.batchSetSensitive(ids, true)
            selectedIdsFlow.value = emptySet()
            statusMessageFlow.value = "Moved ${ids.size} item(s) to Sensitive"
        }
    }

    fun batchDeleteSelectedFromIndex() {
        val ids = selectedIdsFlow.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            screenshotRepository.deleteScreenshots(ids, deleteSystemMedia = false)
            selectedIdsFlow.value = emptySet()
            statusMessageFlow.value = "Removed ${ids.size} item(s) from Recall index"
        }
    }

    fun refreshAccessAndSyncIfAllowed(showFeedback: Boolean = false) {
        val level = mediaAutoSyncManager.currentAccessLevel()
        accessLevelFlow.value = level
        if (level != MediaAccessLevel.NONE) {
            viewModelScope.launch {
                mediaAutoSyncManager.ensureAutoSyncScheduled()
                val res = mediaAutoSyncManager.syncNow()
                if (showFeedback) {
                    statusMessageFlow.value = when (res) {
                        is com.recall.app.core.model.AppResult.Success ->
                            "Synced ${res.value.scannedCount} • ${res.value.newlyQueuedCount} new"
                        is com.recall.app.core.model.AppResult.Failure -> res.error.message
                    }
                }
            }
        } else if (showFeedback) {
            statusMessageFlow.value = "Allow photo access or open Import to sync."
        }
    }

    fun onPermissionResult(grantedAny: Boolean) {
        val level = mediaAutoSyncManager.currentAccessLevel()
        accessLevelFlow.value = level
        viewModelScope.launch {
            preferencesRepository.setAutoImportScreenshots(grantedAny || level != MediaAccessLevel.NONE)
            if (level != MediaAccessLevel.NONE) {
                mediaAutoSyncManager.ensureAutoSyncScheduled()
                mediaAutoSyncManager.syncNow()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenSearch: () -> Unit,
    onOpenIndexing: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenMemories: () -> Unit,
    onOpenClean: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenScreenshot: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmBatchDelete by remember { mutableStateOf(false) }

    val mediaPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val grantedAny = results.values.any { it } ||
            MediaPermissionHelper.resolveAccessLevel(context) != MediaAccessLevel.NONE
        viewModel.onPermissionResult(grantedAny)
    }

    LaunchedEffect(Unit) {
        viewModel.refreshAccessAndSyncIfAllowed()
    }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeStatusMessage()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Recall", style = MaterialTheme.typography.headlineSmall) },
                actions = {
                    IconButton(
                        onClick = {
                            if (state.activeJobsCount > 0) {
                                onOpenIndexing()
                            } else {
                                viewModel.refreshAccessAndSyncIfAllowed(showFeedback = true)
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = if (state.activeJobsCount > 0) "Indexing queue" else "Sync library",
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onOpenIndexing,
                icon = { Icon(Icons.Default.AddPhotoAlternate, contentDescription = null) },
                text = { Text("Import") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.lg),
        ) {
            item {
                RecallSearchPill(
                    placeholder = "Search receipts, tickets, code, deadlines...",
                    onClick = onOpenSearch,
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md),
                ) {
                    QuickHubCard(
                        icon = Icons.Default.NotificationsActive,
                        title = "Reminders",
                        subtitle = "${state.remindersCount} scheduled",
                        onClick = onOpenReminders,
                        modifier = Modifier.weight(1f),
                    )
                    QuickHubCard(
                        icon = Icons.Default.Hub,
                        title = "Memories",
                        subtitle = "${state.clustersCount} clusters",
                        onClick = onOpenMemories,
                        modifier = Modifier.weight(1f),
                    )
                    QuickHubCard(
                        icon = Icons.Default.CleaningServices,
                        title = "Clean",
                        subtitle = "Duplicates",
                        onClick = onOpenClean,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (state.autoImportEnabled && state.mediaAccessLevel == MediaAccessLevel.NONE) {
                item {
                    AutoImportPermissionCard(
                        onAllowClick = {
                            mediaPermLauncher.launch(MediaPermissionHelper.requiredMediaPermissions())
                        },
                    )
                }
            }

            if (state.recentScreenshots.isEmpty()) {
                item {
                    RecallEmptyState(
                        icon = Icons.Default.PhotoLibrary,
                        title = "Your visual memory is empty",
                        description = "Allow automatic photo & screenshot import above or pick images manually. " +
                            "Offline OCR, semantic search, and entity extraction run automatically on-device.",
                        primaryActionLabel = "Open Import & Queue",
                        onPrimaryAction = onOpenIndexing,
                    )
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (state.selectedIds.isEmpty()) {
                                "Recent Captures (${state.totalIndexedCount})"
                            } else {
                                "${state.selectedIds.size} Selected"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (state.selectedIds.isNotEmpty()) {
                            TextButton(onClick = viewModel::clearSelection) {
                                Text("Done")
                            }
                        }
                    }
                    if (state.selectedIds.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(RecallSpacing.xs))
                        Row(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.xs)) {
                            FilterChip(
                                selected = false,
                                onClick = viewModel::batchFavoriteSelected,
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Favorite,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                label = { Text("Star") },
                            )
                            FilterChip(
                                selected = false,
                                onClick = viewModel::batchMarkSensitiveSelected,
                                leadingIcon = {
                                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("Sensitive") },
                            )
                            FilterChip(
                                selected = false,
                                onClick = { confirmBatchDelete = true },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                label = { Text("Remove") },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(RecallSpacing.md))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md)) {
                        items(state.recentScreenshots, key = { it.id }) { item ->
                            val inSelectionMode = state.selectedIds.isNotEmpty()
                            ScreenshotGridCard(
                                screenshot = item,
                                isSelected = item.id in state.selectedIds,
                                onLongClick = { viewModel.toggleSelection(item.id) },
                                onClick = {
                                    if (inSelectionMode) {
                                        viewModel.toggleSelection(item.id)
                                    } else {
                                        onOpenScreenshot(item.id)
                                    }
                                },
                                modifier = Modifier.width(136.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmBatchDelete) {
        AlertDialog(
            onDismissRequest = { confirmBatchDelete = false },
            title = { Text("Remove ${state.selectedIds.size} screenshot(s)?") },
            text = {
                Text(
                    "Selected items will be removed from Recall's local search index. " +
                        "Original files in your system gallery are untouched.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmBatchDelete = false
                        viewModel.batchDeleteSelectedFromIndex()
                    },
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchDelete = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun QuickHubCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(RecallSpacing.md),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(text = title, style = MaterialTheme.typography.labelLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AutoImportPermissionCard(onAllowClick: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
        ) {
            Text(
                text = "Enable Automatic Photo & Screenshot Import",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Grant photo access so Recall automatically indexes saved photos, receipts, and screenshots " +
                    "100% offline in the background.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onAllowClick) {
                Text("Allow Auto-Import")
            }
        }
    }
}
