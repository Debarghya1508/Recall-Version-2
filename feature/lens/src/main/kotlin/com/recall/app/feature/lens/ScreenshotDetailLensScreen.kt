package com.recall.app.feature.lens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.ScreenshotDetail
import com.recall.app.core.ui.components.ConfidenceBadge
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallLensOverlay
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenshotDetailLensScreen(
    screenshotId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    focusBlockId: String? = null,
    viewModel: LensViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("OCR Text", "Entities (${state.detail?.entities?.size ?: 0})", "Details")

    LaunchedEffect(screenshotId, focusBlockId) {
        viewModel.initialize(screenshotId, focusBlockId)
    }

    val copyWithFeedback: (String) -> Unit = { text ->
        copyToClipboard(context, text, state.detail?.summary?.isSensitive == true)
        scope.launch { snackbarHostState.showSnackbar("Copied to clipboard") }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            LensTopBar(
                isFavorite = state.detail?.summary?.isFavorite == true,
                lensOverlayEnabled = state.lensOverlayEnabled,
                onBack = onBack,
                onToggleFavorite = viewModel::toggleFavorite,
                onToggleOverlay = viewModel::toggleLensOverlay,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                val item = state.detail
                if (item == null) {
                    RecallEmptyState(
                        icon = Icons.Default.Visibility,
                        title = "Screenshot unavailable",
                        description = "Item $screenshotId could not be found in the local index.",
                    )
                } else {
                    RecallLensOverlay(
                        imageModel = item.privateMediaPath ?: item.summary.sourceUri ?: item.summary.thumbnailPath,
                        imageWidth = item.width,
                        imageHeight = item.height,
                        blocks = item.ocrDocument?.blocks.orEmpty(),
                        entities = item.entities,
                        selectedBlockId = state.selectedBlockId,
                        overlayEnabled = state.lensOverlayEnabled,
                        onSelectBlock = { block -> viewModel.selectBlock(block?.id) },
                    )
                }
            }

            state.selectedBlockText?.let { blockText ->
                SelectedBlockBanner(
                    text = blockText,
                    onCopy = { copyWithFeedback(blockText) },
                    onDismiss = { viewModel.selectBlock(null) },
                )
            }

            LensBottomPanel(
                detail = state.detail,
                selectedTab = selectedTab,
                tabs = tabs,
                onSelectTab = { selectedTab = it },
                onCopyText = copyWithFeedback,
                onSelectEntity = viewModel::openEntityActions,
            )
        }
    }

    state.pendingActionEntity?.let { entity ->
        ModalBottomSheet(onDismissRequest = viewModel::dismissEntityActions) {
            EntityActionSheetContent(
                entity = entity,
                actions = viewModel.actionsFor(entity),
                onTriggerAction = { action ->
                    if (!action.requiresConfirmation && action.kind == SmartActionKind.COPY) {
                        copyWithFeedback(action.payload)
                        viewModel.dismissEntityActions()
                    } else {
                        viewModel.requestExternalActionConfirmation(action)
                    }
                },
            )
        }
    }

    state.pendingExternalAction?.let { action ->
        val entityForReminder = state.pendingActionEntity
        AlertDialog(
            onDismissRequest = viewModel::clearPendingExternalAction,
            title = { Text("Confirm ${action.label}") },
            text = {
                Text(
                    if (action.kind == SmartActionKind.CREATE_REMINDER) {
                        "Create a reminder in Recall Remind for:\n${action.payload}"
                    } else {
                        "Recall will open an external app or share sheet for:\n${action.payload}"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (action.kind == SmartActionKind.CREATE_REMINDER && entityForReminder != null) {
                            viewModel.confirmEntityReminder(entityForReminder)
                            scope.launch { snackbarHostState.showSnackbar("Reminder scheduled") }
                        } else {
                            dispatchExternalAction(context, action) { msg ->
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            }
                        }
                        viewModel.dismissEntityActions()
                    },
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::clearPendingExternalAction) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun LensTopBar(
    isFavorite: Boolean,
    lensOverlayEnabled: Boolean,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleOverlay: () -> Unit,
) {
    RecallTopBar(
        title = "Recall Lens",
        onNavigateBack = onBack,
        actions = {
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = if (isFavorite) "Remove favorite" else "Add favorite",
                    tint = if (isFavorite) {
                        RecallThemeTokens.extendedColors.warning
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            FilterChip(
                selected = lensOverlayEnabled,
                onClick = onToggleOverlay,
                label = { Text("Lens") },
                modifier = Modifier.padding(end = RecallSpacing.sm),
            )
        },
    )
}

@Composable
private fun SelectedBlockBanner(text: String, onCopy: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = RecallSpacing.md, vertical = RecallSpacing.xs),
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = RecallSpacing.md, vertical = RecallSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onCopy) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Copy selected block")
            }
            TextButton(onClick = onDismiss) { Text("Clear") }
        }
    }
}

@Composable
private fun LensBottomPanel(
    detail: ScreenshotDetail?,
    selectedTab: Int,
    tabs: List<String>,
    onSelectTab: (Int) -> Unit,
    onCopyText: (String) -> Unit,
    onSelectEntity: (ExtractedEntity) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(256.dp),
    ) {
        Column(modifier = Modifier.padding(RecallSpacing.md)) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { index, label ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { onSelectTab(index) },
                        text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(RecallSpacing.sm))
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(RecallSpacing.sm),
            ) {
                when (selectedTab) {
                    0 -> OcrTabContent(detail = detail, onCopyText = onCopyText)
                    1 -> EntitiesTabContent(
                        entities = detail?.entities.orEmpty(),
                        onCopyText = onCopyText,
                        onSelectEntity = onSelectEntity,
                    )
                    else -> DetailsTabContent(detail = detail)
                }
            }
        }
    }
}

@Composable
private fun OcrTabContent(detail: ScreenshotDetail?, onCopyText: (String) -> Unit) {
    val ocr = detail?.ocrDocument
    if (ocr == null || ocr.rawText.isBlank()) {
        Text(
            text = "No OCR text extracted yet.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = { onCopyText(ocr.rawText) }) {
                Icon(Icons.Default.ContentCopy, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Copy All OCR")
            }
        }
        SelectionContainer {
            Text(text = ocr.rawText, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun EntitiesTabContent(
    entities: List<ExtractedEntity>,
    onCopyText: (String) -> Unit,
    onSelectEntity: (ExtractedEntity) -> Unit,
) {
    if (entities.isEmpty()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.DocumentScanner,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "No structured IDs, amounts, links, or dates detected in this screenshot.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
            entities.forEach { entity ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onSelectEntity(entity) },
                ) {
                    Row(
                        modifier = Modifier.padding(RecallSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = entity.type.displayLabel(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = entity.rawValue,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            ConfidenceBadge(confidence = entity.confidence)
                        }
                        IconButton(onClick = { onCopyText(entity.rawValue) }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy ${entity.rawValue}")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailsTabContent(detail: ScreenshotDetail?) {
    if (detail == null) return
    Column(verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
        Text(
            text = "Status: ${detail.summary.indexingStatus.name} • ${detail.width}×${detail.height} • " +
                "${detail.fileSizeBytes / 1024} KB",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = "Scripts: ${detail.ocrDocument?.detectedScripts?.joinToString()?.ifBlank { "None" } ?: "None"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (detail.summary.categories.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
            ) {
                detail.summary.categories.forEach { cat ->
                    AssistChip(onClick = {}, label = { Text(cat.displayName) })
                }
            }
        }
    }
}

@Composable
private fun EntityActionSheetContent(
    entity: ExtractedEntity,
    actions: List<SmartActionItem>,
    onTriggerAction: (SmartActionItem) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = RecallSpacing.lg, vertical = RecallSpacing.md),
        verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
    ) {
        Text(text = entity.type.displayLabel(), style = MaterialTheme.typography.labelLarge)
        Text(text = entity.rawValue, style = MaterialTheme.typography.titleMedium)
        ConfidenceBadge(confidence = entity.confidence)
        Spacer(modifier = Modifier.height(RecallSpacing.xs))
        actions.forEach { action ->
            val icon = when (action.kind) {
                SmartActionKind.COPY -> Icons.Default.ContentCopy
                SmartActionKind.SHARE -> Icons.Default.Share
                else -> Icons.AutoMirrored.Filled.OpenInNew
            }
            ListItem(
                headlineContent = { Text(action.label) },
                leadingContent = { Icon(icon, contentDescription = null) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTriggerAction(action) },
            )
        }
        Spacer(modifier = Modifier.height(RecallSpacing.lg))
    }
}

private fun copyToClipboard(context: Context, text: String, isSensitive: Boolean) {
    val manager = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText("Recall", text)
    if (isSensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
    }
    manager.setPrimaryClip(clip)
}

private fun dispatchExternalAction(context: Context, action: SmartActionItem, onStatus: (String) -> Unit) {
    val intent = when (action.kind) {
        SmartActionKind.SHARE -> Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, action.payload)
            },
            "Share via",
        )
        SmartActionKind.DIAL_PHONE -> Intent(Intent.ACTION_DIAL, Uri.parse(action.payload))
        SmartActionKind.SEND_EMAIL -> Intent(Intent.ACTION_SENDTO, Uri.parse(action.payload))
        SmartActionKind.OPEN_URL,
        SmartActionKind.OPEN_UPI,
        -> Intent(Intent.ACTION_VIEW, Uri.parse(action.payload))
        SmartActionKind.COPY,
        SmartActionKind.CREATE_REMINDER,
        -> null
    }
    if (intent != null) {
        runCatching { context.startActivity(intent) }.onFailure {
            onStatus("No app available to handle this action")
        }
    }
}
