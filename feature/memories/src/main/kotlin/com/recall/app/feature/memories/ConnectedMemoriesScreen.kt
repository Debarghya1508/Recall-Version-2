package com.recall.app.feature.memories

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material3.MaterialTheme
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
import com.recall.app.core.database.dao.MemoryClusterDao
import com.recall.app.core.database.entity.MemoryClusterEntity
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
data class MemoriesUiState(val clusters: List<MemoryClusterEntity> = emptyList())

@HiltViewModel
class MemoriesViewModel @Inject constructor(memoryClusterDao: MemoryClusterDao) : ViewModel() {
    val uiState: StateFlow<MemoriesUiState> = memoryClusterDao.observeClusters()
        .map { MemoriesUiState(clusters = it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = MemoriesUiState(),
        )
}

@Composable
fun ConnectedMemoriesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MemoriesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = { RecallTopBar(title = "Connected Memories", onNavigateBack = onBack) },
    ) { padding ->
        if (state.clusters.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                verticalArrangement = Arrangement.Center,
            ) {
                RecallEmptyState(
                    icon = Icons.Default.Hub,
                    title = "No connected memories yet",
                    description = "Related tickets, hotel bookings, and receipts are grouped into suggested " +
                        "activity bundles in Phase 9 for you to accept, edit, or reject.",
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(RecallSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
            ) {
                items(state.clusters, key = { it.id }) { cluster ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            RecallThemeTokens.extendedColors.hairlineBorder,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(RecallSpacing.lg)) {
                            Text(text = cluster.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${cluster.clusterType} • ${cluster.status}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
