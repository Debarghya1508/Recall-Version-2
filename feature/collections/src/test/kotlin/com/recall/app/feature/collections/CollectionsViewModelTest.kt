package com.recall.app.feature.collections

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.CollectionRepository
import com.recall.app.core.model.CollectionWithCount
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.model.SmartCategory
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
    fun `emits system, custom collections, favorites count, and validation errors`() = runTest {
        val fakeRepo = FakeCollectionRepository()
        val viewModel = CollectionsViewModel(fakeRepo)

        viewModel.uiState.test {
            val initial = awaitItem()
            assertThat(initial.systemCollections).hasSize(12)

            fakeRepo.collections.value = listOf(
                CollectionWithCount(
                    id = SmartCategory.PAYMENTS_FINANCE.collectionId,
                    name = SmartCategory.PAYMENTS_FINANCE.displayName,
                    isSystem = true,
                    isSensitiveMasked = false,
                    itemCount = 7,
                ),
            )
            fakeRepo.favoritesCount.value = 3
            testDispatcher.scheduler.advanceUntilIdle()

            val updated = awaitItem()
            assertThat(updated.favoritesCount).isEqualTo(3)
            assertThat(updated.systemCollections.first().itemCount).isEqualTo(7)

            viewModel.createCustomCollection("Hackathon Ideas")
            testDispatcher.scheduler.advanceUntilIdle()
            val withCustom = awaitItem()
            assertThat(withCustom.customCollections.map { it.name }).contains("Hackathon Ideas")

            viewModel.createCustomCollection("  ")
            testDispatcher.scheduler.advanceUntilIdle()
            assertThat(awaitItem().errorMessage).contains("empty")
            cancelAndIgnoreRemainingEvents()
        }
    }

    private class FakeCollectionRepository : CollectionRepository {
        val collections = MutableStateFlow<List<CollectionWithCount>>(emptyList())
        val favoritesCount = MutableStateFlow(0)

        override fun observeCollections(): Flow<List<CollectionWithCount>> = collections
        override fun observeFavoritesCount(): Flow<Int> = favoritesCount
        override fun observeCollectionName(collectionId: String): Flow<String> = flowOf(collectionId)
        override fun observeScreenshotsInCollection(collectionId: String): Flow<List<ScreenshotSummary>> =
            flowOf(emptyList())
        override fun observeFavoriteScreenshots(): Flow<List<ScreenshotSummary>> = flowOf(emptyList())
        override suspend fun getCategoryIdsForScreenshot(screenshotId: String) = AppResult.Success(emptyList<String>())
        override suspend fun updateScreenshotCategories(screenshotId: String, categoryIds: List<String>) =
            AppResult.Success(Unit)

        override suspend fun createCustomCollection(name: String): AppResult<String> {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) return AppResult.Failure(AppError.Validation("Name cannot be empty"))
            val id = "usr_${trimmed.lowercase()}"
            collections.value = collections.value + CollectionWithCount(id, trimmed, isSystem = false, false, 0)
            return AppResult.Success(id)
        }

        override suspend fun deleteCustomCollection(collectionId: String): AppResult<Unit> {
            collections.value = collections.value.filterNot { it.id == collectionId }
            return AppResult.Success(Unit)
        }

        override suspend fun toggleFavorite(screenshotId: String) = AppResult.Success(Unit)
    }
}
