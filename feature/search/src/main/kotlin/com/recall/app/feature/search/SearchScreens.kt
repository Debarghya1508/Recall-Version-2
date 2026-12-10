package com.recall.app.feature.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.SearchHistoryEntity
import com.recall.app.core.ui.components.RecallEmptyState
import com.recall.app.core.ui.components.RecallTopBar
import com.recall.app.core.ui.theme.RecallSpacing
import dagger.hilt.android.lifecycle.HiltViewModel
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
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    onSubmitQuery: (String) -> Unit,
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
                                onSubmitQuery(query.trim())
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
                                onSubmitQuery(prompt)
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
                            .clickable { onSubmitQuery(item) }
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

@Composable
fun SearchResultsScreen(initialQuery: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    var gridView by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            RecallTopBar(
                title = "Results: $initialQuery",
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
            verticalArrangement = Arrangement.Center,
        ) {
            RecallEmptyState(
                icon = Icons.Default.SearchOff,
                title = "No matching indexed screenshots",
                description = "Hybrid FTS4 + dense semantic + exact entity search runs in Phase 5 " +
                    "once screenshots are imported and indexed. Note: v1.0 searches OCR text, " +
                    "entities, and categories rather than unlabelled visual-only attributes.",
            )
        }
    }
}
