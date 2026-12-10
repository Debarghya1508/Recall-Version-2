package com.recall.app.feature.ingestion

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.recall.app.core.database.dao.ScreenshotDao
import com.recall.app.core.model.IndexingJobStatus
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@Immutable
data class IndexingUiState(val jobs: List<IndexingJobStatus> = emptyList())

@HiltViewModel
class IndexingViewModel @Inject constructor(screenshotDao: ScreenshotDao) : ViewModel() {
    val uiState: StateFlow<IndexingUiState> = screenshotDao.observeIncompleteJobs()
        .map { rows ->
            IndexingUiState(
                jobs = rows.map { row ->
                    IndexingJobStatus(
                        screenshotId = row.id,
                        status = IndexingStatus.valueOf(row.indexingStatus),
                        failureReason = row.failureReason,
                    )
                },
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = IndexingUiState(),
        )
}

@Composable
fun IndexingScreen(onBack: () -> Unit, modifier: Modifier = Modifier, viewModel: IndexingViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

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
                        text = "Permissionless Ingestion",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Photo Picker multi-import, Share Intent staging, and synthetic demo dataset " +
                            "seeding are wired into the offline WorkManager pipeline in Phase 3.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
                        Button(onClick = {}, enabled = false) {
                            Text("Pick Screenshots (Phase 3)")
                        }
                        OutlinedButton(onClick = {}, enabled = false) {
                            Text("Demo Set (Phase 3)")
                        }
                    }
                }
            }

            if (state.jobs.isEmpty()) {
                RecallEmptyState(
                    icon = Icons.Default.PhotoLibrary,
                    title = "No active indexing jobs",
                    description = "Queued, in-progress, and failed screenshot jobs appear here with " +
                        "retry and cancellation controls.",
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
                            border = BorderStroke(
                                1.dp,
                                RecallThemeTokens.extendedColors.hairlineBorder,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(RecallSpacing.md)) {
                                Text(
                                    text = job.screenshotId,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(
                                    text = job.status.name,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                if (job.status == IndexingStatus.PROCESSING) {
                                    LinearProgressIndicator(
                                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                    )
                                }
                                job.failureReason?.let { reason ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        androidx.compose.material3.Icon(
                                            Icons.Default.CloudOff,
                                            contentDescription = null,
                                        )
                                        Text(
                                            text = reason,
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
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
