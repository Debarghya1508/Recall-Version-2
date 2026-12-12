package com.recall.app.feature.search

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.database.entity.SearchHistoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

class SearchViewModelTest {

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
    fun `recordQuery trims input, ignores blanks, and clearHistory empties list`() = runTest {
        val fakeDao = FakeSearchDao()
        val fakeTimeProvider = object : TimeProvider {
            override fun nowEpochMs(): Long = 1234L
        }
        val viewModel = SearchViewModel(fakeDao, fakeTimeProvider)

        viewModel.uiState.test {
            assertThat(awaitItem().recentQueries).isEmpty()

            viewModel.recordQuery("   ")
            viewModel.recordQuery("  UPI 500  ")
            testDispatcher.scheduler.advanceUntilIdle()

            val afterInsert = awaitItem()
            assertThat(afterInsert.recentQueries).containsExactly("UPI 500")

            viewModel.clearHistory()
            testDispatcher.scheduler.advanceUntilIdle()
            assertThat(awaitItem().recentQueries).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    private class FakeSearchDao : SearchDao {
        private val history = MutableStateFlow<List<SearchHistoryEntity>>(emptyList())

        override suspend fun searchFtsIds(ftsQuery: String, includeSensitive: Boolean, limit: Int) = emptyList<String>()
        override suspend fun loadIndexedEmbeddingsPage(limit: Int, offset: Int): List<EmbeddingEntity> = emptyList()
        override suspend fun loadAllIndexedEmbeddings(): List<EmbeddingEntity> = emptyList()
        override suspend fun findExactEntities(normalizedValue: String, includeSensitive: Boolean) =
            emptyList<ExtractedEntityRow>()
        override fun observeSearchHistory(): Flow<List<SearchHistoryEntity>> = history

        override suspend fun upsertSearchHistory(entry: SearchHistoryEntity) {
            history.value = listOf(entry) + history.value.filterNot { it.queryText == entry.queryText }
        }

        override suspend fun clearSearchHistory() {
            history.value = emptyList()
        }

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
            emptyList<com.recall.app.core.database.dao.SearchCandidateRow>()
        override suspend fun loadTopBlocksForScreenshots(ids: List<String>) =
            emptyList<com.recall.app.core.database.dao.SearchBlockRow>()
        override suspend fun loadAllBlocksForScreenshots(ids: List<String>) =
            emptyList<com.recall.app.core.database.dao.SearchBlockRow>()
        override suspend fun findSha256ForScreenshots(ids: List<String>) =
            emptyList<com.recall.app.core.database.dao.ScreenshotHashRow>()
        override suspend fun loadEntitiesForScreenshots(ids: List<String>) = emptyList<ExtractedEntityRow>()
        override suspend fun loadCategoryRefsForScreenshots(ids: List<String>) =
            emptyList<com.recall.app.core.database.dao.ScreenshotCategoryRefRow>()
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
