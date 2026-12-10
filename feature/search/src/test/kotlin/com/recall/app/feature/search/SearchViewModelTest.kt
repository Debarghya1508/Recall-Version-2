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
    }
}
