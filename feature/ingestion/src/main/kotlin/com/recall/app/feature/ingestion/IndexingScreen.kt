package com.recall.app.feature.ingestion

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens

@Composable
fun IndexingScreen(onBack: () -> Unit, modifier: Modifier = Modifier, viewModel: IndexingViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        viewModel.importPickedUris(uris)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            RecallTopBar(title = "Import & Indexing Queue", onNavigateBack = onBack)
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(RecallSpacing.lg),
            ) {
                Column(
                    modifier = Modifier.padding(RecallSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
                ) {
                    Text(
                        text = "Permissionless Ingestion & Offline OCR",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Import screenshots via Android Photo Picker or try the 6-image synthetic " +
                            "demo set. Latin and Devanagari text recognition run offline on-device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.statusMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
                        Button(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            enabled = !state.isImporting,
                        ) {
                            Text("Pick Screenshots")
                        }
                        OutlinedButton(
                            onClick = viewModel::loadDemoDataset,
                            enabled = !state.isImporting,
                        ) {
                            Text("Load Demo Set")
                        }
                    }
                    if (state.jobs.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
                            TextButton(onClick = viewModel::retryFailed) { Text("Retry Failed") }
                            TextButton(onClick = viewModel::cancelAll) { Text("Cancel Active") }
                        }
                    }
                }
            }

            if (state.jobs.isEmpty()) {
                RecallEmptyState(
                    icon = Icons.Default.PhotoLibrary,
                    title = "No active indexing jobs",
                    description = "All imported screenshots have finished offline OCR, or queue new ones above.",
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(RecallSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
                ) {
                    items(state.jobs, key = { it.screenshotId }) { job ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(RecallSpacing.md)) {
                                Text(text = job.screenshotId, style = MaterialTheme.typography.labelLarge)
                                Text(text = job.status.name, style = MaterialTheme.typography.labelMedium)
                                if (job.status == IndexingStatus.PROCESSING) {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 6.dp),
                                    )
                                }
                                job.failureReason?.let { reason ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        androidx.compose.material3.Icon(
                                            Icons.Default.CloudOff,
                                            contentDescription = null,
                                        )
                                        Text(text = reason, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
