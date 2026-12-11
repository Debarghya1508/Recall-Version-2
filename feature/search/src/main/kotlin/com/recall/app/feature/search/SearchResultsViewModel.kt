package com.recall.app.feature.search

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.SearchHistoryEntity
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.MatchReason
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.model.SearchEmptyReason
import com.recall.app.core.model.SearchMediaFilter
import com.recall.app.core.model.SearchQuery
import com.recall.app.core.model.SearchRepository
import com.recall.app.core.model.SearchSortOrder
import com.recall.app.core.model.SmartCategory
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SearchTimeWindow {
    ALL_TIME,
    LAST_7_DAYS,
    LAST_30_DAYS,
}

@Immutable
data class SearchResultCardUi(
    val screenshot: ScreenshotSummary,
    val score: Double,
    val snippet: String?,
    val reasons: List<MatchReason>,
)

@Immutable
data class SearchResultsUiState(
    val query: String = "",
    val preferContentDate: Boolean = true,
    val selectedCategoryId: String? = null,
    val mediaFilter: SearchMediaFilter = SearchMediaFilter.ALL,
    val sortOrder: SearchSortOrder = SearchSortOrder.RELEVANCE,
    val timeWindow: SearchTimeWindow = SearchTimeWindow.ALL_TIME,
    val isLoading: Boolean = false,
    val results: List<SearchResultCardUi> = emptyList(),
    val emptyReason: SearchEmptyReason? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class SearchResultsViewModel @Inject constructor(
    private val searchRepository: SearchRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val searchDao: SearchDao,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchResultsUiState())
    val uiState: StateFlow<SearchResultsUiState> = _uiState.asStateFlow()

    private var initialized = false
    private var searchJob: Job? = null

    fun initialize(query: String, preferContentDate: Boolean) {
        if (initialized) return
        initialized = true
        _uiState.update {
            it.copy(
                query = query,
                preferContentDate = preferContentDate,
                isLoading = true,
            )
        }
        runSearch()
    }

    fun submitQuery(newQuery: String) {
        val trimmed = newQuery.trim()
        val state = _uiState.value
        val hasStructuredFilter = state.selectedCategoryId != null ||
            state.mediaFilter != SearchMediaFilter.ALL ||
            state.timeWindow != SearchTimeWindow.ALL_TIME
        if (trimmed.isEmpty() && !hasStructuredFilter) return
        _uiState.update { it.copy(query = trimmed) }
        if (trimmed.isNotEmpty()) {
            viewModelScope.launch {
                searchDao.upsertSearchHistory(
                    SearchHistoryEntity(
                        queryText = trimmed,
                        lastSearchedMs = timeProvider.nowEpochMs(),
                    ),
                )
            }
        }
        runSearch()
    }

    fun selectMediaFilter(filter: SearchMediaFilter) {
        if (_uiState.value.mediaFilter == filter) return
        _uiState.update { it.copy(mediaFilter = filter) }
        runSearch()
    }

    fun selectSortOrder(sort: SearchSortOrder) {
        if (_uiState.value.sortOrder == sort) return
        _uiState.update { it.copy(sortOrder = sort) }
        runSearch()
    }

    fun toggleDateMode(preferContentDate: Boolean) {
        if (_uiState.value.preferContentDate == preferContentDate) return
        _uiState.update { it.copy(preferContentDate = preferContentDate) }
        runSearch()
    }

    fun selectCategoryFilter(category: SmartCategory?) {
        val nextId = category?.collectionId
        if (_uiState.value.selectedCategoryId == nextId) return
        _uiState.update { it.copy(selectedCategoryId = nextId) }
        runSearch()
    }

    fun selectTimeWindow(window: SearchTimeWindow) {
        if (_uiState.value.timeWindow == window) return
        _uiState.update { it.copy(timeWindow = window) }
        runSearch()
    }

    fun retry() {
        runSearch()
    }

    private fun runSearch() {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val snapshot = _uiState.value
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }

            val includeSensitive = runCatching {
                preferencesRepository.preferences.first().includeSensitiveInSearch
            }.getOrDefault(false)

            val categoryFilter = snapshot.selectedCategoryId?.let(::setOf) ?: emptySet()
            val dateFromMs = when (snapshot.timeWindow) {
                SearchTimeWindow.ALL_TIME -> null
                SearchTimeWindow.LAST_7_DAYS -> (timeProvider.nowEpochMs() - 7L * 86_400_000L).coerceAtLeast(0L)
                SearchTimeWindow.LAST_30_DAYS -> (timeProvider.nowEpochMs() - 30L * 86_400_000L).coerceAtLeast(0L)
            }
            when (
                val result = searchRepository.search(
                    SearchQuery(
                        rawText = snapshot.query,
                        categoryFilter = categoryFilter,
                        includeSensitive = includeSensitive,
                        preferContentDate = snapshot.preferContentDate,
                        dateFromMs = dateFromMs,
                        mediaFilter = snapshot.mediaFilter,
                        sortBy = snapshot.sortOrder,
                        limit = 50,
                    ),
                )
            ) {
                is AppResult.Success -> {
                    val cards = result.value.results.map { item ->
                        SearchResultCardUi(
                            screenshot = item.screenshot,
                            score = item.score,
                            snippet = item.snippet,
                            reasons = item.reasons,
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            results = cards,
                            emptyReason = result.value.emptyReason,
                            errorMessage = null,
                        )
                    }
                }

                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = result.error.message,
                        )
                    }
                }
            }
        }
    }
}
