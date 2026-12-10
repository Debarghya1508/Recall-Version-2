package com.recall.app.feature.lens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.recall.app.core.model.ScreenshotDetail
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens

@Composable
fun ScreenshotDetailLensScreen(
    screenshotId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LensViewModel = hiltViewModel(),
) {
    val detail by viewModel.observeScreenshot(screenshotId).collectAsStateWithLifecycle()
    var lensOverlayEnabled by rememberSaveable { mutableStateOf(true) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("OCR Text", "Entities", "Details")

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            RecallTopBar(
                title = "Recall Lens",
                onNavigateBack = onBack,
                actions = {
                    FilterChip(
                        selected = lensOverlayEnabled,
                        onClick = { lensOverlayEnabled = !lensOverlayEnabled },
                        label = { Text("Lens") },
                        modifier = Modifier.padding(end = RecallSpacing.sm),
                    )
                },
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
                val item = detail
                if (item == null) {
                    RecallEmptyState(
                        icon = Icons.Default.Visibility,
                        title = "Screenshot unavailable",
                        description = "Item $screenshotId could not be found in the local index.",
                    )
                } else {
                    AsyncImage(
                        model = item.privateMediaPath ?: item.summary.sourceUri ?: item.summary.thumbnailPath,
                        contentDescription = "Screenshot preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (lensOverlayEnabled && item.ocrDocument != null) {
                        val boxColor = MaterialTheme.colorScheme.primary
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            item.ocrDocument?.blocks.orEmpty().forEach { block ->
                                val left = block.bounds.left * size.width
                                val top = block.bounds.top * size.height
                                val w = (block.bounds.right - block.bounds.left) * size.width
                                val h = (block.bounds.bottom - block.bounds.top) * size.height
                                drawRect(
                                    color = boxColor.copy(alpha = 0.7f),
                                    topLeft = Offset(left, top),
                                    size = Size(w, h),
                                    style = Stroke(width = 2.dp.toPx()),
                                )
                            }
                        }
                    }
                }
            }

            LensBottomPanel(
                detail = detail,
                selectedTab = selectedTab,
                tabs = tabs,
                onSelectTab = { selectedTab = it },
            )
        }
    }
}

@Composable
private fun LensBottomPanel(
    detail: ScreenshotDetail?,
    selectedTab: Int,
    tabs: List<String>,
    onSelectTab: (Int) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp),
    ) {
        Column(modifier = Modifier.padding(RecallSpacing.md)) {
            TabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { index, label ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { onSelectTab(index) },
                        text = { Text(label) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(RecallSpacing.md))
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(RecallSpacing.sm),
            ) {
                when (selectedTab) {
                    0 -> {
                        val ocr = detail?.ocrDocument
                        if (ocr == null || ocr.rawText.isBlank()) {
                            Text(
                                text = "No OCR text extracted yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            SelectionContainer {
                                Text(
                                    text = ocr.rawText,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                    1 -> {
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
                                text = "Structured entity extraction & smart actions connect in Phase 7.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    else -> {
                        val d = detail
                        if (d != null) {
                            Text(
                                text = "Status: ${d.summary.indexingStatus.name} • " +
                                    "${d.width}×${d.height} • " +
                                    "Scripts: ${d.ocrDocument?.detectedScripts?.joinToString() ?: "None"}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}
