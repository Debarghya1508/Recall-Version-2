package com.recall.app.feature.search

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.ScreenshotCategoryRefRow
import com.recall.app.core.database.dao.SearchBlockRow
import com.recall.app.core.database.dao.SearchCandidateRow
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.database.entity.SearchHistoryEntity
import com.recall.app.core.datastore.UserPreferences
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MatchReason
import com.recall.app.core.model.MatchReasonType
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.model.SearchQuery
import com.recall.app.core.model.SearchRepository
import com.recall.app.core.model.SearchResponse
import com.recall.app.core.model.SearchResultItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

class SearchResultsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initialize runs search using sensitivity preference and respects date toggle`() = runTest {
        val observedQueries = mutableListOf<SearchQuery>()
        val repo = object : SearchRepository {
            override suspend fun search(query: SearchQuery): AppResult<SearchResponse> {
                observedQueries.add(query)
                val hit = SearchResultItem(
                    screenshot = ScreenshotSummary(
                        id = "s1",
                        thumbnailPath = null,
                        sourceUri = null,
                        mediaStatus = MediaStatus.AVAILABLE,
                        indexingStatus = IndexingStatus.INDEXED,
                        capturedAtMs = 1000L,
                        contentDateMs = null,
                        isFavorite = false,
                        isSensitive = false,
                        isDemo = true,
                        categories = emptyList(),
                    ),
                    score = 0.05,
                    snippet = "Paid ₹500 via UPI",
                    reasons = listOf(MatchReason(MatchReasonType.EXACT_AMOUNT, "Amount: 500")),
                )
                return AppResult.Success(SearchResponse(listOf(hit)))
            }

            override suspend fun warmupVectorIndex(): AppResult<Unit> = AppResult.Success(Unit)
        }
        val prefs = FakePreferencesRepository(UserPreferences(includeSensitiveInSearch = false))
        val timeProvider = object : TimeProvider {
            override fun nowEpochMs(): Long = 500L
        }
        val viewModel = SearchResultsViewModel(repo, prefs, NoOpSearchDao(), timeProvider)

        viewModel.uiState.test {
            assertThat(awaitItem().query).isEmpty()
            viewModel.initialize("UPI 500", preferContentDate = true)
            testDispatcher.scheduler.advanceUntilIdle()

            val loaded = expectMostRecentItem()
            assertThat(loaded.isLoading).isFalse()
            assertThat(loaded.results).hasSize(1)
            assertThat(loaded.results.first().snippet).contains("500")
            assertThat(observedQueries.last().includeSensitive).isFalse()
            assertThat(observedQueries.last().preferContentDate).isTrue()

            viewModel.toggleDateMode(false)
            testDispatcher.scheduler.advanceUntilIdle()
            assertThat(observedQueries.last().preferContentDate).isFalse()

            viewModel.selectTimeWindow(SearchTimeWindow.LAST_7_DAYS)
            testDispatcher.scheduler.advanceUntilIdle()
            assertThat(observedQueries.last().dateFromMs).isEqualTo(0L)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private class FakePreferencesRepository(initial: UserPreferences) : UserPreferencesRepository {
        private val flow = MutableStateFlow(initial)
        override val preferences: Flow<UserPreferences> = flow
        override suspend fun setOnboardingCompleted(completed: Boolean) = Unit
        override suspend fun setThemeMode(mode: com.recall.app.core.datastore.ThemeMode) = Unit
        override suspend fun setBiometricLockEnabled(enabled: Boolean) = Unit
        override suspend fun setLockTimeoutSeconds(seconds: Int) = Unit
        override suspend fun setIncludeSensitiveInSearch(include: Boolean) = Unit
        override suspend fun setAutoImportScreenshots(enabled: Boolean) = Unit
        override suspend fun setAutoImportScope(scope: com.recall.app.core.model.AutoImportScope) = Unit
        override suspend fun clearAll() = Unit
    }

    private class NoOpSearchDao : SearchDao {
        override suspend fun searchFtsIds(ftsQuery: String, includeSensitive: Boolean, limit: Int) = emptyList<String>()
        override suspend fun loadIndexedEmbeddingsPage(limit: Int, offset: Int) = emptyList<EmbeddingEntity>()
        override suspend fun loadAllIndexedEmbeddings() = emptyList<EmbeddingEntity>()
        override suspend fun findExactEntities(normalizedValue: String, includeSensitive: Boolean) =
            emptyList<ExtractedEntityRow>()
        override fun observeSearchHistory(): Flow<List<SearchHistoryEntity>> = flowOf(emptyList())
        override suspend fun upsertSearchHistory(entry: SearchHistoryEntity) = Unit
        override suspend fun clearSearchHistory() = Unit
        override suspend fun countTotalIndexed(): Int = 0
        override suspend fun countIndexedEmbeddings(): Int = 0
        override suspend fun countVisibleIndexed(includeSensitive: Boolean): Int = 0
        override suspend fun findIdsByDateWindow(startMs: Long, endMs: Long, includeSensitive: Boolean, limit: Int) =
            emptyList<String>()
        override suspend fun findIdsByCollectionIds(
            collectionIds: List<String>,
            includeSensitive: Boolean,
            limit: Int,
        ) = emptyList<String>()
        override suspend fun findRecentIndexedIds(includeSensitive: Boolean, limit: Int) = emptyList<String>()
        override suspend fun loadSearchCandidates(ids: List<String>, includeSensitive: Boolean) =
            emptyList<SearchCandidateRow>()
        override suspend fun loadTopBlocksForScreenshots(ids: List<String>) = emptyList<SearchBlockRow>()
        override suspend fun loadAllBlocksForScreenshots(ids: List<String>) = emptyList<SearchBlockRow>()
        override suspend fun findSha256ForScreenshots(ids: List<String>) =
            emptyList<com.recall.app.core.database.dao.ScreenshotHashRow>()
        override suspend fun loadEntitiesForScreenshots(ids: List<String>) = emptyList<ExtractedEntityRow>()
        override suspend fun loadCategoryRefsForScreenshots(ids: List<String>) = emptyList<ScreenshotCategoryRefRow>()
        override suspend fun findIndexedIdsWithoutEntities() = emptyList<String>()
        override suspend fun deleteEntitiesForScreenshot(screenshotId: String) = Unit
        override suspend fun insertEntities(entities: List<ExtractedEntityRow>) = Unit
        override suspend fun updateContentDate(screenshotId: String, contentDateMs: Long?) = Unit
        override suspend fun updateFtsEntityTokens(screenshotId: String, entityTokens: String) = Unit
        override suspend fun replaceEntitiesForScreenshot(
            screenshotId: String,
            entities: List<ExtractedEntityRow>,
            contentDateMs: Long?,
            entityTokens: String,
        ) = Unit
    }
}
