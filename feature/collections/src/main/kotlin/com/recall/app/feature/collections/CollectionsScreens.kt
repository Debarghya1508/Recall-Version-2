package com.recall.app.feature.collections

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.recall.app.core.database.dao.CollectionDao
import com.recall.app.core.model.CollectionWithCount
import com.recall.app.core.model.SmartCategory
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
data class CollectionsUiState(val collections: List<CollectionWithCount> = emptyList())

@HiltViewModel
class CollectionsViewModel @Inject constructor(collectionDao: CollectionDao) : ViewModel() {

    val uiState: StateFlow<CollectionsUiState> = collectionDao.observeCollectionsWithCounts()
        .map { rows ->
            val mapped = if (rows.isEmpty()) {
                SmartCategory.entries.map { cat ->
                    CollectionWithCount(
                        id = cat.collectionId,
                        name = cat.displayName,
                        isSystem = true,
                        isSensitiveMasked = cat.isSensitiveByDefault,
                        itemCount = 0,
                    )
                }
            } else {
                rows.map { row ->
                    CollectionWithCount(
                        id = row.id,
                        name = row.name,
                        isSystem = row.isSystem,
                        isSensitiveMasked = row.isSensitiveMasked,
                        itemCount = row.itemCount,
                    )
                }
            }
            CollectionsUiState(collections = mapped)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = CollectionsUiState(
                collections = SmartCategory.entries.map { cat ->
                    CollectionWithCount(
                        id = cat.collectionId,
                        name = cat.displayName,
                        isSystem = true,
                        isSensitiveMasked = cat.isSensitiveByDefault,
                        itemCount = 0,
                    )
                },
            ),
        )
}

@Composable
fun CollectionsScreen(
    onOpenCollection: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CollectionsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = { RecallTopBar(title = "Smart Collections") },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 160.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(RecallSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
        ) {
            items(state.collections, key = { it.id }) { collection ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(role = Role.Button) { onOpenCollection(collection.id) },
                ) {
                    Column(
                        modifier = Modifier.padding(RecallSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (collection.isSensitiveMasked) {
                                    Icons.Default.Lock
                                } else {
                                    Icons.Default.Folder
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "${collection.itemCount}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = collection.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (collection.isSensitiveMasked) {
                            Text(
                                text = "Preview masked",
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

@Composable
fun CollectionDetailScreen(collectionId: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val categoryName = SmartCategory.entries
        .firstOrNull { it.collectionId == collectionId }
        ?.displayName
        ?: collectionId

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = { RecallTopBar(title = categoryName, onNavigateBack = onBack) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            verticalArrangement = Arrangement.Center,
        ) {
            RecallEmptyState(
                icon = Icons.Default.CollectionsBookmark,
                title = "No items in $categoryName yet",
                description = "Screenshots are automatically categorized into Smart Collections " +
                    "during Phase 6 processing.",
            )
        }
    }
}
