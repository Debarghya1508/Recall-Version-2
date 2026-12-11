package com.recall.app.feature.collections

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.CollectionRepository
import com.recall.app.core.model.CollectionWithCount
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.model.SmartCategory
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.components.ScreenshotGridCard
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
data class CollectionsUiState(
    val favoritesCount: Int = 0,
    val systemCollections: List<CollectionWithCount> = emptyList(),
    val customCollections: List<CollectionWithCount> = emptyList(),
    val errorMessage: String? = null,
) {
    val collections: List<CollectionWithCount>
        get() = systemCollections + customCollections
}

@HiltViewModel
class CollectionsViewModel @Inject constructor(private val collectionRepository: CollectionRepository) : ViewModel() {

    private val errorFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<CollectionsUiState> = combine(
        collectionRepository.observeCollections(),
        collectionRepository.observeFavoritesCount(),
        errorFlow,
    ) { rows, favCount, err ->
        val all = rows.ifEmpty { defaultSystemCollections() }
        CollectionsUiState(
            favoritesCount = favCount,
            systemCollections = all.filter { it.isSystem },
            customCollections = all.filterNot { it.isSystem },
            errorMessage = err,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CollectionsUiState(systemCollections = defaultSystemCollections()),
    )

    fun createCustomCollection(name: String) {
        viewModelScope.launch {
            when (val res = collectionRepository.createCustomCollection(name)) {
                is AppResult.Success -> errorFlow.value = null
                is AppResult.Failure -> errorFlow.value = res.error.message
            }
        }
    }

    fun deleteCustomCollection(collectionId: String) {
        viewModelScope.launch {
            when (val res = collectionRepository.deleteCustomCollection(collectionId)) {
                is AppResult.Success -> errorFlow.value = null
                is AppResult.Failure -> errorFlow.value = res.error.message
            }
        }
    }

    fun clearError() {
        errorFlow.value = null
    }

    private fun defaultSystemCollections() = SmartCategory.entries.map { cat ->
        CollectionWithCount(
            id = cat.collectionId,
            name = cat.displayName,
            isSystem = true,
            isSensitiveMasked = cat.isSensitiveByDefault,
            itemCount = 0,
        )
    }
}

@Composable
fun CollectionsScreen(
    onOpenCollection: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CollectionsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var newCollectionName by rememberSaveable { mutableStateOf("") }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = { RecallTopBar(title = "Smart Collections") },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    newCollectionName = ""
                    showCreateDialog = true
                },
            ) {
                Icon(imageVector = Icons.Default.Add, contentDescription = "Create collection")
            }
        },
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
            item(span = { GridItemSpan(maxLineSpan) }) {
                FavoritesBannerCard(
                    favoritesCount = state.favoritesCount,
                    onClick = { onOpenCollection(CollectionRepository.FAVORITES_COLLECTION_ID) },
                )
            }

            if (state.customCollections.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = "Custom Collections",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                items(state.customCollections, key = { it.id }) { collection ->
                    CollectionCard(
                        collection = collection,
                        onOpen = { onOpenCollection(collection.id) },
                        onDelete = { viewModel.deleteCustomCollection(collection.id) },
                    )
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = "Smart Categories",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }

            items(state.systemCollections, key = { it.id }) { collection ->
                CollectionCard(
                    collection = collection,
                    onOpen = { onOpenCollection(collection.id) },
                    onDelete = null,
                )
            }
        }
    }

    if (showCreateDialog) {
        CreateCollectionDialog(
            name = newCollectionName,
            onNameChange = { newCollectionName = it },
            onDismiss = { showCreateDialog = false },
            onConfirm = {
                viewModel.createCustomCollection(newCollectionName)
                showCreateDialog = false
            },
        )
    }

    state.errorMessage?.let { errorMsg ->
        AlertDialog(
            onDismissRequest = viewModel::clearError,
            title = { Text("Collection Notice") },
            text = { Text(errorMsg) },
            confirmButton = {
                TextButton(onClick = viewModel::clearError) { Text("OK") }
            },
        )
    }
}

@Composable
private fun FavoritesBannerCard(favoritesCount: Int, onClick: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(RecallSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = null,
                    tint = RecallThemeTokens.extendedColors.warning,
                )
                Spacer(modifier = Modifier.width(RecallSpacing.md))
                Column {
                    Text(text = "Favorites", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Pinned screenshots across collections",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = "$favoritesCount",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun CollectionCard(collection: CollectionWithCount, onOpen: () -> Unit, onDelete: (() -> Unit)?) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onOpen),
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${collection.itemCount}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (onDelete != null) {
                        IconButton(onClick = onDelete) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Delete ${collection.name}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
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

@Composable
private fun CreateCollectionDialog(
    name: String,
    onNameChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Custom Collection") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = onNameChange,
                label = { Text("Collection name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = name.isNotBlank()) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
fun CollectionDetailScreen(
    collectionId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenScreenshot: (String) -> Unit = {},
    viewModel: CollectionDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(collectionId) {
        viewModel.initialize(collectionId)
    }

    val title = state.collectionName.ifBlank {
        SmartCategory.entries.firstOrNull { it.collectionId == collectionId }?.displayName ?: collectionId
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            RecallTopBar(
                title = title,
                onNavigateBack = onBack,
                actions = {
                    if (state.isSensitiveCollection && state.screenshots.isNotEmpty()) {
                        IconButton(onClick = viewModel::toggleRevealSensitivePreviews) {
                            Icon(
                                imageVector = if (state.revealSensitivePreviews) {
                                    Icons.Default.VisibilityOff
                                } else {
                                    Icons.Default.Visibility
                                },
                                contentDescription = if (state.revealSensitivePreviews) {
                                    "Hide sensitive previews"
                                } else {
                                    "Reveal sensitive previews"
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (state.screenshots.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                verticalArrangement = Arrangement.Center,
            ) {
                RecallEmptyState(
                    icon = Icons.Default.CollectionsBookmark,
                    title = if (collectionId == CollectionRepository.FAVORITES_COLLECTION_ID) {
                        "No favorite screenshots yet"
                    } else {
                        "No items in $title yet"
                    },
                    description = "Screenshots are automatically organized into Smart Collections during " +
                        "indexing, and manual overrides persist across re-indexing.",
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 152.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(RecallSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md),
                verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
            ) {
                items(state.screenshots, key = { it.id }) { shot ->
                    CollectionScreenshotTile(
                        screenshot = shot.copy(
                            isSensitive = shot.isSensitive && !state.revealSensitivePreviews,
                        ),
                        onOpen = { onOpenScreenshot(shot.id) },
                        onToggleFavorite = { viewModel.toggleFavorite(shot.id) },
                        onEditCategories = { viewModel.openCategoryEditor(shot.id) },
                    )
                }
            }
        }
    }

    state.editorState?.let { editor ->
        CategoryPickerDialog(
            collections = state.availableCollections,
            selectedIds = editor.selectedCategoryIds,
            onToggle = viewModel::toggleEditorCategory,
            onDismiss = viewModel::dismissCategoryEditor,
            onSave = viewModel::saveEditedCategories,
        )
    }

    state.errorMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = viewModel::clearError,
            title = { Text("Collection Error") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = viewModel::clearError) { Text("OK") } },
        )
    }
}

@Composable
private fun CollectionScreenshotTile(
    screenshot: ScreenshotSummary,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onEditCategories: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(RecallSpacing.xs)) {
        Box {
            ScreenshotGridCard(screenshot = screenshot, onClick = onOpen)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (screenshot.isFavorite) {
                        Icons.Default.Favorite
                    } else {
                        Icons.Default.FavoriteBorder
                    },
                    contentDescription = "Toggle favorite",
                    tint = if (screenshot.isFavorite) {
                        RecallThemeTokens.extendedColors.warning
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            IconButton(onClick = onEditCategories) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = "Edit collections",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CategoryPickerDialog(
    collections: List<CollectionWithCount>,
    selectedIds: Set<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Assign Collections (Locked)") },
        text = {
            LazyColumn(modifier = Modifier.height(300.dp)) {
                items(collections, key = { it.id }) { collection ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggle(collection.id) }
                            .padding(vertical = RecallSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = collection.id in selectedIds,
                            onCheckedChange = { onToggle(collection.id) },
                        )
                        Spacer(modifier = Modifier.width(RecallSpacing.sm))
                        Text(
                            text = collection.name,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSave) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
