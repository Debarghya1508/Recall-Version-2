package com.recall.app.feature.clean

import android.app.Activity
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recall.app.core.model.CleanupCandidateItem
import com.recall.app.core.model.ClutterItem
import com.recall.app.core.model.DuplicateCluster
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.components.ScreenshotThumbnailBox
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun RecallCleanScreen(
    onBack: () -> Unit,
    onOpenScreenshot: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: RecallCleanViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val deleteRequestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { activityResult ->
        val granted = activityResult.resultCode == Activity.RESULT_OK
        viewModel.confirmDeleteSelected(deleteSystemMedia = granted)
        if (!granted) {
            scope.launch {
                snackbarHostState.showSnackbar("System gallery delete cancelled; removed from Recall index only.")
            }
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    val tabs = listOf(
        "Exact (${state.overview.exactGroups.size})",
        "Near-Duplicates (${state.overview.nearDuplicateGroups.size})",
        "Clutter (${state.overview.clutterItems.size})",
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            RecallTopBar(
                title = "Recall Clean",
                onNavigateBack = onBack,
                actions = {
                    IconButton(
                        onClick = { viewModel.rescan(silent = false) },
                        enabled = !state.isScanning,
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Rescan duplicates")
                    }
                },
            )
        },
        bottomBar = {
            if (state.selectedCount > 0) {
                CleanupActionBar(
                    selectedCount = state.selectedCount,
                    onClear = viewModel::clearSelection,
                    onConfirmDelete = viewModel::openDeleteConfirmation,
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (state.isScanning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            RecallCleanTabContent(
                selectedTab = selectedTab,
                state = state,
                onRescan = { viewModel.rescan(silent = false) },
                onToggleSelect = viewModel::toggleSelection,
                onSelectExtras = viewModel::selectNonBestInGroup,
                onDismissGroup = viewModel::dismissGroup,
                onOpenScreenshot = onOpenScreenshot,
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (state.showDeleteConfirmDialog) {
        val contentUris = remember(state.selectedIds) {
            viewModel.collectSelectedMediaUris().map(Uri::parse)
        }
        ConfirmDeleteDialog(
            selectedCount = state.selectedCount,
            canRequestSystemDelete = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && contentUris.isNotEmpty(),
            onDismiss = viewModel::dismissDeleteConfirmation,
            onConfirm = { alsoDeleteSystem ->
                if (
                    alsoDeleteSystem &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    contentUris.isNotEmpty()
                ) {
                    runCatching {
                        val pending = MediaStore.createDeleteRequest(context.contentResolver, contentUris)
                        deleteRequestLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                    }.onFailure {
                        viewModel.confirmDeleteSelected(deleteSystemMedia = false)
                    }
                } else {
                    viewModel.confirmDeleteSelected(deleteSystemMedia = false)
                }
            },
        )
    }
}

@Composable
private fun RecallCleanTabContent(
    selectedTab: Int,
    state: RecallCleanUiState,
    onRescan: () -> Unit,
    onToggleSelect: (String) -> Unit,
    onSelectExtras: (DuplicateCluster) -> Unit,
    onDismissGroup: (String) -> Unit,
    onOpenScreenshot: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeClusters = when (selectedTab) {
        0 -> state.overview.exactGroups
        1 -> state.overview.nearDuplicateGroups
        else -> emptyList()
    }
    val clutter = if (selectedTab == 2) state.overview.clutterItems else emptyList()
    val isTabEmpty = if (selectedTab == 2) clutter.isEmpty() else activeClusters.isEmpty()

    if (isTabEmpty) {
        Column(
            modifier = modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
        ) {
            RecallEmptyState(
                icon = Icons.Default.CleaningServices,
                title = "Nothing to clean here",
                description = "Exact SHA-256 and perceptual-hash duplicates respect transaction IDs and amounts " +
                    "so distinct payment receipts stay safe. Recall never deletes screenshots automatically.",
                primaryActionLabel = "Scan Again",
                onPrimaryAction = onRescan,
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(RecallSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
    ) {
        item {
            SavingsSummaryBanner(totalReclaimableBytes = state.overview.totalReclaimableBytes)
        }
        if (selectedTab < 2) {
            items(activeClusters, key = { it.id }) { cluster ->
                DuplicateClusterCard(
                    cluster = cluster,
                    selectedIds = state.selectedIds,
                    onToggleSelect = onToggleSelect,
                    onSelectExtras = { onSelectExtras(cluster) },
                    onDismiss = { onDismissGroup(cluster.id) },
                    onOpenScreenshot = onOpenScreenshot,
                )
            }
        } else {
            items(clutter, key = { it.screenshot.id }) { item ->
                ClutterCandidateRow(
                    item = item,
                    selected = item.screenshot.id in state.selectedIds,
                    onToggleSelect = { onToggleSelect(item.screenshot.id) },
                    onOpenScreenshot = { onOpenScreenshot(item.screenshot.id) },
                )
            }
        }
    }
}

@Composable
private fun SavingsSummaryBanner(totalReclaimableBytes: Long, modifier: Modifier = Modifier) {
    val locale = LocalLocale.current.platformLocale
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(RecallSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.CleaningServices, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(RecallSpacing.md))
            Column {
                Text(
                    text = "Estimated savings: ${formatBytes(totalReclaimableBytes, locale)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Review and select items below. Deletions always require confirmation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DuplicateClusterCard(
    cluster: DuplicateCluster,
    selectedIds: Set<String>,
    onToggleSelect: (String) -> Unit,
    onSelectExtras: () -> Unit,
    onDismiss: () -> Unit,
    onOpenScreenshot: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${cluster.items.size} similar screenshots",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${cluster.reasonSummary} • Save ${formatBytes(cluster.potentialSavingsBytes, locale)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
                items(cluster.items, key = { it.screenshot.id }) { candidate ->
                    DuplicateSideBySideItem(
                        item = candidate,
                        selected = candidate.screenshot.id in selectedIds,
                        locale = locale,
                        onToggle = { onToggleSelect(candidate.screenshot.id) },
                        onInspect = { onOpenScreenshot(candidate.screenshot.id) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
            ) {
                OutlinedButton(onClick = onSelectExtras, modifier = Modifier.weight(1f)) {
                    Text("Select Extras")
                }
                TextButton(onClick = onDismiss) {
                    Text("Not Duplicate")
                }
            }
        }
    }
}

@Composable
private fun DuplicateSideBySideItem(
    item: CleanupCandidateItem,
    selected: Boolean,
    locale: Locale,
    onToggle: () -> Unit,
    onInspect: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.error
            } else {
                RecallThemeTokens.extendedColors.hairlineBorder
            },
        ),
        modifier = Modifier.width(136.dp),
    ) {
        Column(modifier = Modifier.padding(RecallSpacing.sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (item.isRecommendedKeep) {
                    AssistChip(
                        onClick = onInspect,
                        label = { Text("Keep Best", maxLines = 1) },
                        leadingIcon = {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                        },
                    )
                } else {
                    Spacer(modifier = Modifier.width(4.dp))
                    Checkbox(checked = selected, onCheckedChange = { onToggle() })
                }
            }
            ScreenshotThumbnailBox(
                screenshot = item.screenshot,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClick = onInspect),
            )
            Spacer(modifier = Modifier.height(RecallSpacing.xs))
            Text(text = item.resolutionLabel, style = MaterialTheme.typography.labelSmall)
            Text(
                text = formatBytes(item.fileSizeBytes, locale),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ClutterCandidateRow(
    item: ClutterItem,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onOpenScreenshot: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenScreenshot),
    ) {
        Row(
            modifier = Modifier.padding(RecallSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = selected, onCheckedChange = { onToggleSelect() })
            Spacer(modifier = Modifier.width(RecallSpacing.sm))
            ScreenshotThumbnailBox(
                screenshot = item.screenshot,
                modifier = Modifier
                    .size(width = 56.dp, height = 72.dp)
                    .clip(MaterialTheme.shapes.small),
            )
            Spacer(modifier = Modifier.width(RecallSpacing.md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.reason,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "${item.ageLabel} • ${formatBytes(item.fileSizeBytes, locale)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CleanupActionBar(selectedCount: Int, onClear: () -> Unit, onConfirmDelete: () -> Unit) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = RecallSpacing.lg, vertical = RecallSpacing.md),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onClear) {
                Text("Clear ($selectedCount)")
            }
            Button(
                onClick = onConfirmDelete,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) {
                Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(RecallSpacing.xs))
                Text("Remove ($selectedCount)")
            }
        }
    }
}

@Composable
private fun ConfirmDeleteDialog(
    selectedCount: Int,
    canRequestSystemDelete: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit,
) {
    var alsoDeleteSystem by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove $selectedCount screenshot(s)?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
                Text(
                    "Selected items will be removed from Recall's local index and app-private copies.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (canRequestSystemDelete) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { alsoDeleteSystem = !alsoDeleteSystem },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = alsoDeleteSystem, onCheckedChange = { alsoDeleteSystem = it })
                        Text(
                            text = "Also request OS permission to delete originals from Gallery",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(alsoDeleteSystem) }) {
                Text("Remove")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun formatBytes(bytes: Long, locale: Locale): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return if (mb >= 1.0) String.format(locale, "%.1f MB", mb) else String.format(locale, "%.0f KB", kb)
}
