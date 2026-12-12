package com.recall.app.feature.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.ViewCarousel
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.CollectionCountRow
import com.recall.app.core.database.dao.CollectionDao
import com.recall.app.core.database.dao.HomeMetricsRow
import com.recall.app.core.database.dao.MemoryClusterDao
import com.recall.app.core.database.dao.ReminderDao
import com.recall.app.core.database.dao.ScreenshotSummaryRow
import com.recall.app.core.database.dao.VaultAndBatchDao
import com.recall.app.core.datastore.UserPreferences
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.BatchActionRepository
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaAccessLevel
import com.recall.app.core.model.MediaAutoSyncManager
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.ScreenshotRepository
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.ui.components.MemoryCoverageRing
import com.recall.app.core.ui.components.PulseDotIndicator
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallSearchPill
import com.recall.app.core.ui.components.ScreenshotGridCard
import com.recall.app.core.ui.permissions.MediaPermissionHelper
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class HomeCaptureFilter(val label: String) {
    ALL("All"),
    FAVORITES("Starred"),
    LAST_7_DAYS("7 Days"),
}

@Immutable
data class HomeCollectionChipUi(val id: String, val name: String, val itemCount: Int)

@Immutable
data class HomeUiState(
    val totalIndexedCount: Int = 0,
    val readyCount: Int = 0,
    val activeJobsCount: Int = 0,
    val remindersCount: Int = 0,
    val clustersCount: Int = 0,
    val vaultedCount: Int = 0,
    val favoritesCount: Int = 0,
    val last7DaysCount: Int = 0,
    val autoImportEnabled: Boolean = true,
    val mediaAccessLevel: MediaAccessLevel = MediaAccessLevel.NONE,
    val recentFilter: HomeCaptureFilter = HomeCaptureFilter.ALL,
    val topCollections: List<HomeCollectionChipUi> = emptyList(),
    val recentScreenshots: List<ScreenshotSummary> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val statusMessage: String? = null,
)

private data class HomeDbSnapshot(
    val metrics: HomeMetricsRow,
    val recentRows: List<ScreenshotSummaryRow>,
    val jobsCount: Int,
    val remindersCount: Int,
    val clustersCount: Int,
    val collections: List<CollectionCountRow>,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    vaultAndBatchDao: VaultAndBatchDao,
    reminderDao: ReminderDao,
    memoryClusterDao: MemoryClusterDao,
    collectionDao: CollectionDao,
    private val timeProvider: TimeProvider,
    private val preferencesRepository: UserPreferencesRepository,
    private val mediaAutoSyncManager: MediaAutoSyncManager,
    private val batchActionRepository: BatchActionRepository,
    private val screenshotRepository: ScreenshotRepository,
) : ViewModel() {

    private val accessLevelFlow = MutableStateFlow(mediaAutoSyncManager.currentAccessLevel())
    private val selectedIdsFlow = MutableStateFlow<Set<String>>(emptySet())
    private val statusMessageFlow = MutableStateFlow<String?>(null)
    private val recentFilterFlow = MutableStateFlow(HomeCaptureFilter.ALL)

    private val sevenDaysAgoMs: Long = timeProvider.nowEpochMs() - SEVEN_DAYS_MS

    private val recentRowsFlow = recentFilterFlow.flatMapLatest { filter ->
        vaultAndBatchDao.observeRecentSummaryRows(
            includeSensitive = false,
            onlyFavorites = filter == HomeCaptureFilter.FAVORITES,
            minEpochMs = if (filter == HomeCaptureFilter.LAST_7_DAYS) sevenDaysAgoMs else 0L,
            limit = 18,
        )
    }

    private val countsFlow = combine(
        vaultAndBatchDao.observeHomeMetrics(includeSensitive = false, sevenDaysAgoMs = sevenDaysAgoMs),
        vaultAndBatchDao.observeIncompleteJobsCount(),
        reminderDao.observeReminders(),
        memoryClusterDao.observeClusters(),
        collectionDao.observeCollectionsWithCounts(),
    ) { metrics, jobsCount, reminders, clusters, collections ->
        HomeDbSnapshot(
            metrics = metrics,
            recentRows = emptyList(),
            jobsCount = jobsCount,
            remindersCount = reminders.size,
            clustersCount = clusters.size,
            collections = collections,
        )
    }

    private val dbSnapshotFlow = combine(countsFlow, recentRowsFlow) { base, recent ->
        base.copy(recentRows = recent)
    }

    private val controlsFlow = combine(
        preferencesRepository.preferences,
        accessLevelFlow,
        selectedIdsFlow,
        statusMessageFlow,
        recentFilterFlow,
    ) { prefs: UserPreferences, access: MediaAccessLevel, selected: Set<String>, msg: String?, filter ->
        HomeControls(prefs, access, selected, msg, filter)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        dbSnapshotFlow,
        controlsFlow,
    ) { db, controls ->
        HomeUiState(
            totalIndexedCount = db.metrics.totalCount,
            readyCount = db.metrics.readyCount,
            activeJobsCount = db.jobsCount,
            remindersCount = db.remindersCount,
            clustersCount = db.clustersCount,
            vaultedCount = db.metrics.vaultedCount,
            favoritesCount = db.metrics.favoritesCount,
            last7DaysCount = db.metrics.recentCount,
            autoImportEnabled = controls.prefs.autoImportScreenshots,
            mediaAccessLevel = controls.access,
            recentFilter = controls.filter,
            topCollections = db.collections
                .filter { !it.isSensitiveMasked && it.itemCount > 0 }
                .take(8)
                .map { HomeCollectionChipUi(id = it.id, name = it.name, itemCount = it.itemCount) },
            selectedIds = controls.selected,
            statusMessage = controls.statusMsg,
            recentScreenshots = db.recentRows.map { row ->
                ScreenshotSummary(
                    id = row.id,
                    thumbnailPath = row.thumbnailPath,
                    sourceUri = row.sourceUri,
                    mediaStatus = MediaStatus.valueOf(row.mediaStatus),
                    indexingStatus = IndexingStatus.valueOf(row.indexingStatus),
                    capturedAtMs = row.capturedAtMs,
                    contentDateMs = row.contentDateMs,
                    isFavorite = row.isFavorite,
                    isSensitive = row.isSensitive,
                    isDemo = row.isDemo,
                    categories = emptyList(),
                    isVaulted = row.isVaulted,
                )
            },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(),
    )

    fun selectRecentFilter(filter: HomeCaptureFilter) {
        recentFilterFlow.value = filter
    }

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
                        is AppResult.Success -> "Synced ${res.value.scannedCount} • ${res.value.newlyQueuedCount} new"
                        is AppResult.Failure -> res.error.message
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

    private data class HomeControls(
        val prefs: UserPreferences,
        val access: MediaAccessLevel,
        val selected: Set<String>,
        val statusMsg: String?,
        val filter: HomeCaptureFilter,
    )

    companion object {
        private const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L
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
    onOpenAsk: () -> Unit = {},
    onOpenCollection: (String) -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var gridView by rememberSaveable { mutableStateOf(false) }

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
                title = {
                    Text(
                        text = "Recall",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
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
            contentPadding = PaddingValues(
                start = RecallSpacing.lg,
                end = RecallSpacing.lg,
                top = RecallSpacing.md,
                bottom = 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.lg),
        ) {
            item {
                RecallSearchPill(
                    placeholder = "Search receipts, tickets, code, deadlines...",
                    onClick = onOpenSearch,
                )
            }

            if (state.totalIndexedCount > 0 || state.activeJobsCount > 0) {
                item {
                    MemoryCommandHeroCard(
                        state = state,
                        onOpenIndexing = onOpenIndexing,
                        onOpenAsk = onOpenAsk,
                    )
                }
            }

            item {
                QuickIntelligenceRow(
                    state = state,
                    onOpenAsk = onOpenAsk,
                    onOpenMemories = onOpenMemories,
                    onOpenReminders = onOpenReminders,
                    onOpenClean = onOpenClean,
                )
            }

            if (state.topCollections.isNotEmpty()) {
                item {
                    CollectionsSpotlightStrip(
                        collections = state.topCollections,
                        onSelectCollection = onOpenCollection,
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

            if (state.totalIndexedCount == 0 && state.recentScreenshots.isEmpty()) {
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
                    RecentCapturesSection(
                        state = state,
                        gridView = gridView,
                        onToggleGridView = { gridView = !gridView },
                        onSelectFilter = viewModel::selectRecentFilter,
                        onToggleSelection = viewModel::toggleSelection,
                        onClearSelection = viewModel::clearSelection,
                        onBatchStar = viewModel::batchFavoriteSelected,
                        onBatchSensitive = viewModel::batchMarkSensitiveSelected,
                        onRequestBatchDelete = { confirmBatchDelete = true },
                        onOpenScreenshot = onOpenScreenshot,
                    )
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
private fun MemoryCommandHeroCard(state: HomeUiState, onOpenIndexing: () -> Unit, onOpenAsk: () -> Unit) {
    val total = (state.totalIndexedCount + state.activeJobsCount).coerceAtLeast(1)
    val coverage = (state.readyCount.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val pctLabel = "${(coverage * 100).toInt()}%"
    val extended = RecallThemeTokens.extendedColors

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = if (state.activeJobsCount > 0) onOpenIndexing else onOpenAsk),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                            MaterialTheme.colorScheme.surface,
                        ),
                    ),
                )
                .padding(RecallSpacing.lg),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RecallSpacing.lg),
            ) {
                MemoryCoverageRing(
                    progress = coverage,
                    centerLabel = pctLabel,
                    size = 68.dp,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PulseDotIndicator(
                            color = if (state.activeJobsCount > 0) extended.warning else extended.success,
                        )
                        Text(
                            text = if (state.activeJobsCount > 0) {
                                "Indexing ${state.activeJobsCount} item(s) offline"
                            } else {
                                "On-Device AI Memory Ready"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = "${state.readyCount} indexed • ${state.last7DaysCount} this week • " +
                            "${state.vaultedCount} vaulted",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickIntelligenceRow(
    state: HomeUiState,
    onOpenAsk: () -> Unit,
    onOpenMemories: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenClean: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
    ) {
        QuickHubCard(
            icon = Icons.Default.AutoAwesome,
            title = "Ask AI",
            subtitle = "Instant Q&A",
            onClick = onOpenAsk,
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
            icon = Icons.Default.NotificationsActive,
            title = "Remind",
            subtitle = "${state.remindersCount} active",
            onClick = onOpenReminders,
            modifier = Modifier.weight(1f),
        )
        QuickHubCard(
            icon = Icons.Default.CleaningServices,
            title = "Clean",
            subtitle = "Dupes",
            onClick = onOpenClean,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CollectionsSpotlightStrip(collections: List<HomeCollectionChipUi>, onSelectCollection: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
        Text(
            text = "Smart Collections",
            style = MaterialTheme.typography.titleMedium,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
            items(collections, key = { it.id }) { item ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(role = Role.Button) { onSelectCollection(item.id) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        ) {
                            Text(
                                text = item.itemCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentCapturesSection(
    state: HomeUiState,
    gridView: Boolean,
    onToggleGridView: () -> Unit,
    onSelectFilter: (HomeCaptureFilter) -> Unit,
    onToggleSelection: (String) -> Unit,
    onClearSelection: () -> Unit,
    onBatchStar: () -> Unit,
    onBatchSensitive: () -> Unit,
    onRequestBatchDelete: () -> Unit,
    onOpenScreenshot: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.selectedIds.isNotEmpty()) {
                    TextButton(onClick = onClearSelection) { Text("Done") }
                }
                IconButton(onClick = onToggleGridView) {
                    Icon(
                        imageVector = if (gridView) Icons.Default.ViewCarousel else Icons.Default.GridView,
                        contentDescription = if (gridView) "Switch to carousel view" else "Switch to grid view",
                    )
                }
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.xs)) {
            items(HomeCaptureFilter.entries) { filter ->
                FilterChip(
                    selected = state.recentFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    label = { Text(filter.label) },
                )
            }
        }

        if (state.selectedIds.isNotEmpty()) {
            BatchActionRow(
                onBatchStar = onBatchStar,
                onBatchSensitive = onBatchSensitive,
                onRequestBatchDelete = onRequestBatchDelete,
            )
        }

        if (state.recentScreenshots.isEmpty()) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "No captures match this filter yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(RecallSpacing.lg),
                )
            }
        } else if (gridView) {
            val rows = state.recentScreenshots.take(9).chunked(3)
            Column(verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
                    ) {
                        rowItems.forEach { item ->
                            val inSelectionMode = state.selectedIds.isNotEmpty()
                            ScreenshotGridCard(
                                screenshot = item,
                                isSelected = item.id in state.selectedIds,
                                onLongClick = { onToggleSelection(item.id) },
                                onClick = {
                                    if (inSelectionMode) onToggleSelection(item.id) else onOpenScreenshot(item.id)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(3 - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md)) {
                items(state.recentScreenshots, key = { it.id }) { item ->
                    val inSelectionMode = state.selectedIds.isNotEmpty()
                    ScreenshotGridCard(
                        screenshot = item,
                        isSelected = item.id in state.selectedIds,
                        onLongClick = { onToggleSelection(item.id) },
                        onClick = {
                            if (inSelectionMode) onToggleSelection(item.id) else onOpenScreenshot(item.id)
                        },
                        modifier = Modifier.width(136.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BatchActionRow(onBatchStar: () -> Unit, onBatchSensitive: () -> Unit, onRequestBatchDelete: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.xs)) {
        FilterChip(
            selected = false,
            onClick = onBatchStar,
            leadingIcon = {
                Icon(Icons.Default.Favorite, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text("Star") },
        )
        FilterChip(
            selected = false,
            onClick = onBatchSensitive,
            leadingIcon = {
                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text("Sensitive") },
        )
        FilterChip(
            selected = false,
            onClick = onRequestBatchDelete,
            leadingIcon = {
                Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text("Remove") },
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
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.size(30.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
