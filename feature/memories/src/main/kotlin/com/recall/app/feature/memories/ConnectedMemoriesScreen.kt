package com.recall.app.feature.memories

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.MemoryCluster
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.components.ScreenshotThumbnailBox
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens
import java.text.DateFormat
import java.util.Date

@Composable
fun ConnectedMemoriesScreen(
    onBack: () -> Unit,
    onOpenScreenshot: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MemoriesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var constellationMode by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            RecallTopBar(
                title = "Connected Memories",
                onNavigateBack = onBack,
                actions = {
                    if (state.suggested.isNotEmpty() || state.accepted.isNotEmpty()) {
                        IconButton(onClick = { constellationMode = !constellationMode }) {
                            Icon(
                                imageVector = if (constellationMode) {
                                    Icons.Default.ViewAgenda
                                } else {
                                    Icons.Default.Hub
                                },
                                contentDescription = if (constellationMode) {
                                    "Switch to cards view"
                                } else {
                                    "Switch to constellation graph"
                                },
                            )
                        }
                    }
                    IconButton(
                        onClick = { viewModel.recomputeSuggestions(silent = false) },
                        enabled = !state.isRecomputing,
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh memory suggestions")
                    }
                },
            )
        },
    ) { padding ->
        ConnectedMemoriesBody(
            state = state,
            constellationMode = constellationMode,
            onRefresh = { viewModel.recomputeSuggestions(silent = false) },
            onOpenScreenshot = onOpenScreenshot,
            onAccept = viewModel::acceptCluster,
            onReject = viewModel::rejectCluster,
            onOpenRename = viewModel::openRenameDialog,
            onOpenAddMember = viewModel::openAddMemberDialog,
            onRemoveMember = viewModel::removeMember,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        )
    }

    state.renamingCluster?.let { cluster ->
        RenameMemoryDialog(
            initialTitle = cluster.title,
            onDismiss = viewModel::dismissRenameDialog,
            onConfirm = { title -> viewModel.confirmRename(cluster.id, title) },
        )
    }

    state.addingToCluster?.let { cluster ->
        val candidates = state.availableScreenshots.filter { it.id !in cluster.screenshotIds }
        AddMemberDialog(
            candidates = candidates,
            onDismiss = viewModel::dismissAddMemberDialog,
            onSelect = { sid -> viewModel.addMember(cluster.id, sid) },
        )
    }
}

@Composable
private fun ConnectedMemoriesBody(
    state: MemoriesUiState,
    constellationMode: Boolean,
    onRefresh: () -> Unit,
    onOpenScreenshot: (String) -> Unit,
    onAccept: (String) -> Unit,
    onReject: (String) -> Unit,
    onOpenRename: (MemoryCluster) -> Unit,
    onOpenAddMember: (MemoryCluster) -> Unit,
    onRemoveMember: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTypeFilter by rememberSaveable { mutableStateOf("ALL") }

    if (state.suggested.isEmpty() && state.accepted.isEmpty()) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (state.isRecomputing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.6f))
                Spacer(modifier = Modifier.height(RecallSpacing.md))
            }
            RecallEmptyState(
                icon = Icons.Default.Hub,
                title = "No connected memories yet",
                description = "Related tickets, hotel bookings, shopping orders, and receipts within matching trips " +
                    "or entities appear here for you to review.",
                primaryActionLabel = "Scan for Connections",
                onPrimaryAction = onRefresh,
            )
        }
        return
    }

    val typeFilterPred: (MemoryCluster) -> Boolean = { c ->
        when (selectedTypeFilter) {
            "SUGGESTED" -> state.suggested.any { it.id == c.id }
            "TRIP" -> c.clusterType.equals("TRIP", ignoreCase = true)
            "TRANSACTION" -> c.clusterType.equals("TRANSACTION", ignoreCase = true)
            "VISUAL" -> c.clusterType.equals("VISUAL_STORY", ignoreCase = true)
            else -> true
        }
    }
    val filteredSuggested = state.suggested.filter(typeFilterPred)
    val filteredAccepted = state.accepted.filter(typeFilterPred)

    Column(modifier = modifier) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = RecallSpacing.lg, vertical = RecallSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
        ) {
            val filters = listOf(
                "ALL" to "All",
                "SUGGESTED" to "Suggested",
                "TRIP" to "Trips",
                "TRANSACTION" to "Payments",
                "VISUAL" to "Visual Moments",
            )
            items(filters, key = { it.first }) { (key, label) ->
                FilterChip(
                    selected = selectedTypeFilter == key,
                    onClick = { selectedTypeFilter = key },
                    label = { Text(label) },
                )
            }
        }

        if (constellationMode) {
            val combined = filteredSuggested + filteredAccepted
            MemoryConstellationView(
                clusters = combined,
                suggestedIds = filteredSuggested.map { it.id }.toSet(),
                onOpenScreenshot = onOpenScreenshot,
                onAccept = onAccept,
                onReject = onReject,
                modifier = Modifier
                    .weight(1f)
                    .padding(RecallSpacing.lg),
            )
            return
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
        ) {
            if (state.isRecomputing) {
                item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            }

            if (filteredSuggested.isNotEmpty()) {
                item {
                    Text(
                        text = "Suggested Memories (${filteredSuggested.size})",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                items(filteredSuggested, key = { it.id }) { cluster ->
                    MemoryClusterCard(
                        cluster = cluster,
                        isSuggested = true,
                        onOpenScreenshot = onOpenScreenshot,
                        onAccept = { onAccept(cluster.id) },
                        onReject = { onReject(cluster.id) },
                        onRename = { onOpenRename(cluster) },
                        onAddMember = { onOpenAddMember(cluster) },
                        onRemoveMember = { sid -> onRemoveMember(cluster.id, sid) },
                    )
                }
            }

            if (filteredAccepted.isNotEmpty()) {
                item {
                    Text(
                        text = "Saved Memories (${filteredAccepted.size})",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                items(filteredAccepted, key = { it.id }) { cluster ->
                    MemoryClusterCard(
                        cluster = cluster,
                        isSuggested = false,
                        onOpenScreenshot = onOpenScreenshot,
                        onAccept = {},
                        onReject = { onReject(cluster.id) },
                        onRename = { onOpenRename(cluster) },
                        onAddMember = { onOpenAddMember(cluster) },
                        onRemoveMember = { sid -> onRemoveMember(cluster.id, sid) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MemoryClusterCard(
    cluster: MemoryCluster,
    isSuggested: Boolean,
    onOpenScreenshot: (String) -> Unit,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onRename: () -> Unit,
    onAddMember: () -> Unit,
    onRemoveMember: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    val dateRange = remember(cluster.startMs, cluster.endMs, locale) {
        val formatter = DateFormat.getDateInstance(DateFormat.MEDIUM, locale)
        val start = formatter.format(Date(cluster.startMs))
        val end = formatter.format(Date(cluster.endMs))
        if (start == end) start else "$start – $end"
    }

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
                        text = cluster.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${cluster.clusterType} • ${cluster.screenshotIds.size} screenshots • $dateRange",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRename) {
                    Icon(Icons.Default.Edit, contentDescription = "Rename memory")
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(cluster.screenshotIds, key = { it }) { sid ->
                    Box(modifier = Modifier.size(width = 76.dp, height = 96.dp)) {
                        val previewSummary = ScreenshotSummary(
                            id = sid,
                            thumbnailPath = cluster.memberThumbnails[sid],
                            sourceUri = null,
                            mediaStatus = MediaStatus.AVAILABLE,
                            indexingStatus = IndexingStatus.INDEXED,
                            capturedAtMs = cluster.endMs,
                            contentDateMs = null,
                            isFavorite = false,
                            isSensitive = false,
                            isDemo = false,
                            categories = emptyList(),
                        )
                        ScreenshotThumbnailBox(
                            screenshot = previewSummary,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(MaterialTheme.shapes.small)
                                .clickable(role = Role.Button) { onOpenScreenshot(sid) }
                                .semantics { contentDescription = "Open memory screenshot $sid" },
                        )
                        IconButton(
                            onClick = { onRemoveMember(sid) },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(48.dp),
                        ) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                modifier = Modifier.size(22.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove from memory",
                                    modifier = Modifier.padding(3.dp),
                                )
                            }
                        }
                    }
                }
                item {
                    AssistChip(
                        onClick = onAddMember,
                        label = { Text("Add") },
                        leadingIcon = {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
            ) {
                if (isSuggested) {
                    Button(onClick = onAccept, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(RecallSpacing.xs))
                        Text("Accept")
                    }
                    OutlinedButton(onClick = onReject, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(RecallSpacing.xs))
                        Text("Reject")
                    }
                } else {
                    OutlinedButton(onClick = onReject, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(RecallSpacing.xs))
                        Text("Remove Memory")
                    }
                }
            }
        }
    }
}

@Composable
private fun RenameMemoryDialog(initialTitle: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var title by rememberSaveable(initialTitle) { mutableStateOf(initialTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Connected Memory") },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Memory title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(title) },
                enabled = title.isNotBlank(),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun AddMemberDialog(candidates: List<ScreenshotSummary>, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    val locale = LocalLocale.current.platformLocale
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Screenshot to Memory") },
        text = {
            if (candidates.isEmpty()) {
                Text("All non-sensitive screenshots are already linked to this memory.")
            } else {
                LazyColumn(
                    modifier = Modifier.height(280.dp),
                    verticalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
                ) {
                    items(candidates.take(25), key = { it.id }) { shot ->
                        val dateLabel = DateFormat.getDateInstance(DateFormat.MEDIUM, locale)
                            .format(Date(shot.contentDateMs ?: shot.capturedAtMs))
                        ListItem(
                            headlineContent = { Text(dateLabel) },
                            supportingContent = {
                                Text(
                                    shot.categories.joinToString(", ") { it.displayName }.ifBlank { "Screenshot" },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingContent = {
                                ScreenshotThumbnailBox(
                                    screenshot = shot,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(MaterialTheme.shapes.small),
                                )
                            },
                            modifier = Modifier.clickable { onSelect(shot.id) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
