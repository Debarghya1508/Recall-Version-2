package com.recall.app.feature.collections

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.database.dao.CollectionCountRow
import com.recall.app.core.database.dao.CollectionDao
import com.recall.app.core.database.entity.CollectionEntity
import com.recall.app.core.model.SmartCategory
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

class CollectionsViewModelTest {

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
    fun `emits seeded 12 categories and updates counts from dao`() = runTest {
        val fakeDao = FakeCollectionDao()
        val viewModel = CollectionsViewModel(fakeDao)

        viewModel.uiState.test {
            val initial = awaitItem()
            assertThat(initial.collections).hasSize(12)

            fakeDao.rows.value = listOf(
                CollectionCountRow(
                    id = SmartCategory.PAYMENTS_FINANCE.collectionId,
                    name = SmartCategory.PAYMENTS_FINANCE.displayName,
                    isSystem = true,
                    isSensitiveMasked = false,
                    itemCount = 7,
                ),
            )
            testDispatcher.scheduler.advanceUntilIdle()
            val updated = awaitItem()
            assertThat(updated.collections).hasSize(1)
            assertThat(updated.collections.first().itemCount).isEqualTo(7)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private class FakeCollectionDao : CollectionDao {
        val rows = MutableStateFlow<List<CollectionCountRow>>(emptyList())
        override fun observeCollectionsWithCounts(): Flow<List<CollectionCountRow>> = rows
        override suspend fun insertDefaultCollections(collections: List<CollectionEntity>) = Unit
        override suspend fun upsertCollection(collection: CollectionEntity) = Unit
    }
}
