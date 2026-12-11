package com.recall.app.feature.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.SearchHistoryEntity
import com.recall.app.core.model.SearchEmptyReason
import com.recall.app.core.model.SearchMediaFilter
import com.recall.app.core.model.SearchSortOrder
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.components.ScreenshotGridCard
import com.recall.app.core.ui.components.ScreenshotThumbnailBox
import com.recall.app.core.ui.theme.RecallSpacing
import com.recall.app.core.ui.theme.RecallThemeTokens
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class SearchUiState(val recentQueries: List<String> = emptyList())

@HiltViewModel
class SearchViewModel @Inject constructor(private val searchDao: SearchDao, private val timeProvider: TimeProvider) :
    ViewModel() {

    val uiState: StateFlow<SearchUiState> = searchDao.observeSearchHistory()
        .map { entries -> SearchUiState(recentQueries = entries.map { it.queryText }) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SearchUiState(),
        )

    fun recordQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            searchDao.upsertSearchHistory(
                SearchHistoryEntity(
                    queryText = trimmed,
                    lastSearchedMs = timeProvider.nowEpochMs(),
                ),
            )
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            searchDao.clearSearchHistory()
        }
    }
}

private val suggestedPrompts = listOf(
    "UPI payment of 500 rupees",
    "Train ticket from last week",
    "AI internship December deadline",
    "Python binary search",
    "QR code",
    "blue shirt",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    onSubmitQuery: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    var query by rememberSaveable { mutableStateOf("") }
    var useContentDate by rememberSaveable { mutableStateOf(true) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = { RecallTopBar(title = "Natural Language Search") },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(RecallSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(RecallSpacing.lg),
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Ask or search by ID, amount, date, or topic") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear query")
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (query.isNotBlank()) {
                                viewModel.recordQuery(query)
                                onSubmitQuery(query.trim(), useContentDate)
                            }
                        },
                    ),
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm)) {
                    FilterChip(
                        selected = useContentDate,
                        onClick = { useContentDate = true },
                        label = { Text("Content Date") },
                    )
                    FilterChip(
                        selected = !useContentDate,
                        onClick = { useContentDate = false },
                        label = { Text("Capture Date") },
                    )
                }
            }

            item {
                Text(text = "Try searching for", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(RecallSpacing.sm))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
                ) {
                    suggestedPrompts.forEach { prompt ->
                        AssistChip(
                            onClick = {
                                viewModel.recordQuery(prompt)
                                onSubmitQuery(prompt, useContentDate)
                            },
                            label = { Text(prompt) },
                        )
                    }
                }
            }

            if (state.recentQueries.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = "Recent Searches", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = viewModel::clearHistory) {
                            Text("Clear")
                        }
                    }
                }
                items(state.recentQueries) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSubmitQuery(item, useContentDate) }
                            .padding(vertical = RecallSpacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(text = item, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchResultsScreen(
    initialQuery: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialPreferContentDate: Boolean = true,
    onOpenScreenshot: (String) -> Unit = {},
    onOpenIndexing: () -> Unit = {},
    viewModel: SearchResultsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var gridView by rememberSaveable { mutableStateOf(false) }
    var editableQuery by rememberSaveable(initialQuery) { mutableStateOf(initialQuery) }

    LaunchedEffect(initialQuery, initialPreferContentDate) {
        viewModel.initialize(initialQuery, initialPreferContentDate)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            RecallTopBar(
                title = "Search Results",
                onNavigateBack = onBack,
                actions = {
                    TextButton(onClick = { gridView = !gridView }) {
                        Text(if (gridView) "List" else "Grid")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            SearchResultsHeaderBar(
                queryText = editableQuery,
                onQueryChange = { editableQuery = it },
                onSubmit = { viewModel.submitQuery(editableQuery) },
                preferContentDate = state.preferContentDate,
                mediaFilter = state.mediaFilter,
                sortOrder = state.sortOrder,
                timeWindow = state.timeWindow,
                onToggleDateMode = viewModel::toggleDateMode,
                onSelectMediaFilter = viewModel::selectMediaFilter,
                onSelectSortOrder = viewModel::selectSortOrder,
                onSelectTimeWindow = viewModel::selectTimeWindow,
            )

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.isLoading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }

                    state.errorMessage != null -> {
                        RecallEmptyState(
                            icon = Icons.Default.SearchOff,
                            title = "Search unavailable",
                            description = state.errorMessage.orEmpty(),
                            primaryActionLabel = "Retry",
                            onPrimaryAction = viewModel::retry,
                        )
                    }

                    state.results.isEmpty() -> {
                        SearchEmptyContent(
                            emptyReason = state.emptyReason,
                            query = state.query,
                            onOpenIndexing = onOpenIndexing,
                        )
                    }

                    gridView -> {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 148.dp),
                            contentPadding = PaddingValues(RecallSpacing.lg),
                            horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(state.results, key = { it.screenshot.id }) { item ->
                                ScreenshotGridCard(
                                    screenshot = item.screenshot,
                                    onClick = { onOpenScreenshot(item.screenshot.id) },
                                )
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            contentPadding = PaddingValues(RecallSpacing.lg),
                            verticalArrangement = Arrangement.spacedBy(RecallSpacing.md),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(state.results, key = { it.screenshot.id }) { item ->
                                SearchResultListCard(
                                    item = item,
                                    query = state.query,
                                    onClick = { onOpenScreenshot(item.screenshot.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultsHeaderBar(
    queryText: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    preferContentDate: Boolean,
    mediaFilter: SearchMediaFilter,
    sortOrder: SearchSortOrder,
    timeWindow: SearchTimeWindow,
    onToggleDateMode: (Boolean) -> Unit,
    onSelectMediaFilter: (SearchMediaFilter) -> Unit,
    onSelectSortOrder: (SearchSortOrder) -> Unit,
    onSelectTimeWindow: (SearchTimeWindow) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = RecallSpacing.lg, vertical = RecallSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
    ) {
        OutlinedTextField(
            value = queryText,
            onValueChange = onQueryChange,
            placeholder = { Text("Refine search query") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(RecallSpacing.sm),
        ) {
            FilterChip(
                selected = preferContentDate,
                onClick = { onToggleDateMode(true) },
                label = { Text("Content Date") },
            )
            FilterChip(
                selected = !preferContentDate,
                onClick = { onToggleDateMode(false) },
                label = { Text("Capture Date") },
            )
            FilterChip(
                selected = mediaFilter == SearchMediaFilter.ALL,
                onClick = { onSelectMediaFilter(SearchMediaFilter.ALL) },
                label = { Text("All Media") },
            )
            FilterChip(
                selected = mediaFilter == SearchMediaFilter.HAS_QR_BARCODE,
                onClick = { onSelectMediaFilter(SearchMediaFilter.HAS_QR_BARCODE) },
                label = { Text("QR & Barcodes") },
            )
            FilterChip(
                selected = mediaFilter == SearchMediaFilter.VISUAL_NO_TEXT,
                onClick = { onSelectMediaFilter(SearchMediaFilter.VISUAL_NO_TEXT) },
                label = { Text("Visual / Objects") },
            )
            FilterChip(
                selected = mediaFilter == SearchMediaFilter.FAVORITES_ONLY,
                onClick = { onSelectMediaFilter(SearchMediaFilter.FAVORITES_ONLY) },
                label = { Text("Favorites") },
            )
            FilterChip(
                selected = sortOrder == SearchSortOrder.AMOUNT_DESC,
                onClick = {
                    val next = if (sortOrder == SearchSortOrder.AMOUNT_DESC) {
                        SearchSortOrder.RELEVANCE
                    } else {
                        SearchSortOrder.AMOUNT_DESC
                    }
                    onSelectSortOrder(next)
                },
                label = { Text("Amount ↓") },
            )
            FilterChip(
                selected = timeWindow == SearchTimeWindow.LAST_7_DAYS,
                onClick = {
                    val next = if (timeWindow == SearchTimeWindow.LAST_7_DAYS) {
                        SearchTimeWindow.ALL_TIME
                    } else {
                        SearchTimeWindow.LAST_7_DAYS
                    }
                    onSelectTimeWindow(next)
                },
                label = { Text("7 Days") },
            )
            FilterChip(
                selected = timeWindow == SearchTimeWindow.LAST_30_DAYS,
                onClick = {
                    val next = if (timeWindow == SearchTimeWindow.LAST_30_DAYS) {
                        SearchTimeWindow.ALL_TIME
                    } else {
                        SearchTimeWindow.LAST_30_DAYS
                    }
                    onSelectTimeWindow(next)
                },
                label = { Text("30 Days") },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchResultListCard(item: SearchResultCardUi, query: String, onClick: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, RecallThemeTokens.extendedColors.hairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(RecallSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(RecallSpacing.md),
        ) {
            ScreenshotThumbnailBox(
                screenshot = item.screenshot,
                modifier = Modifier
                    .size(width = 76.dp, height = 104.dp)
                    .clip(MaterialTheme.shapes.small),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
            ) {
                val dateMs = item.screenshot.contentDateMs ?: item.screenshot.capturedAtMs
                val platformLocale = LocalLocale.current.platformLocale
                val dateLabel = DateFormat.getDateInstance(DateFormat.MEDIUM, platformLocale)
                    .format(Date(dateMs))
                Text(
                    text = if (item.screenshot.contentDateMs != null) {
                        "Event date: $dateLabel"
                    } else {
                        "Captured: $dateLabel"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )

                val snippetText = if (item.screenshot.isSensitive) {
                    "Sensitive content hidden from preview"
                } else {
                    item.snippet ?: "Indexed screenshot"
                }
                Text(
                    text = highlightQueryTerms(snippetText, query),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                if (item.reasons.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(RecallSpacing.xs),
                    ) {
                        item.reasons.forEach { reason ->
                            SuggestionChip(
                                onClick = onClick,
                                label = {
                                    Text(
                                        text = reason.label,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun highlightQueryTerms(snippet: String, query: String) = buildAnnotatedString {
    val terms = query.lowercase(Locale.ROOT)
        .split(Regex("""[^\p{L}\p{N}]+"""))
        .filter { it.length >= 3 }
        .distinct()
    if (terms.isEmpty()) {
        append(snippet)
        return@buildAnnotatedString
    }
    val lower = snippet.lowercase(Locale.ROOT)
    var cursor = 0
    while (cursor < snippet.length) {
        val nextMatch = terms
            .mapNotNull { term ->
                val idx = lower.indexOf(term, cursor)
                if (idx >= 0) idx to term.length else null
            }
            .minByOrNull { it.first }
        if (nextMatch == null) {
            append(snippet.substring(cursor))
            break
        }
        if (nextMatch.first > cursor) {
            append(snippet.substring(cursor, nextMatch.first))
        }
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)) {
            append(snippet.substring(nextMatch.first, nextMatch.first + nextMatch.second))
        }
        cursor = nextMatch.first + nextMatch.second
    }
}

@Composable
private fun SearchEmptyContent(emptyReason: SearchEmptyReason?, query: String, onOpenIndexing: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
    ) {
        when (emptyReason) {
            SearchEmptyReason.NO_INDEXED_ITEMS -> RecallEmptyState(
                icon = Icons.Default.SearchOff,
                title = "No screenshots indexed yet",
                description = "Import screenshots or load the demo dataset first so Recall can search them offline.",
                primaryActionLabel = "Go to Indexing",
                onPrimaryAction = onOpenIndexing,
            )

            SearchEmptyReason.SENSITIVE_EXCLUDED -> RecallEmptyState(
                icon = Icons.Default.Lock,
                title = "Sensitive screenshots excluded",
                description = "Matching screenshots are marked sensitive and hidden from search " +
                    "by your privacy settings.",
            )

            else -> RecallEmptyState(
                icon = Icons.Default.SearchOff,
                title = "No matching results for \"$query\"",
                description = "Recall searches OCR text, extracted IDs, QR/barcodes, detected objects, " +
                    "colors, and categories offline. Try broader terms or clear active filters.",
            )
        }
    }
}
