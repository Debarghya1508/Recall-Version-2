package com.recall.app.feature.collections

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.CollectionRepository
import com.recall.app.core.model.CollectionWithCount
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaStatus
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

class CollectionDetailViewModelTest {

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
    fun `sensitive collection starts masked and supports preview reveal and category editing`() = runTest {
        val repo = FakeDetailCollectionRepository()
        val viewModel = CollectionDetailViewModel(repo)

        viewModel.uiState.test {
            assertThat(awaitItem().collectionId).isEmpty()

            viewModel.initialize(SmartCategory.SENSITIVE_INFO.collectionId)
            testDispatcher.scheduler.advanceUntilIdle()

            val loaded = expectMostRecentItem()
            assertThat(loaded.isSensitiveCollection).isTrue()
            assertThat(loaded.revealSensitivePreviews).isFalse()
            assertThat(loaded.screenshots).hasSize(1)

            viewModel.toggleRevealSensitivePreviews()
            assertThat(expectMostRecentItem().revealSensitivePreviews).isTrue()

            viewModel.openCategoryEditor("shot_1")
            testDispatcher.scheduler.advanceUntilIdle()
            val editing = expectMostRecentItem().editorState
            assertThat(editing).isNotNull()
            assertThat(editing?.selectedCategoryIds).containsExactly(SmartCategory.SENSITIVE_INFO.collectionId)

            viewModel.toggleEditorCategory(SmartCategory.DOCUMENTS.collectionId)
            viewModel.saveEditedCategories()
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(expectMostRecentItem().editorState).isNull()
            assertThat(repo.savedCategories["shot_1"]).containsAtLeast(
                SmartCategory.SENSITIVE_INFO.collectionId,
                SmartCategory.DOCUMENTS.collectionId,
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    private class FakeDetailCollectionRepository : CollectionRepository {
        val savedCategories = HashMap<String, List<String>>(
            mapOf("shot_1" to listOf(SmartCategory.SENSITIVE_INFO.collectionId)),
        )
        private val shots = MutableStateFlow(
            listOf(
                ScreenshotSummary(
                    id = "shot_1",
                    thumbnailPath = null,
                    sourceUri = null,
                    mediaStatus = MediaStatus.AVAILABLE,
                    indexingStatus = IndexingStatus.INDEXED,
                    capturedAtMs = 1000L,
                    contentDateMs = null,
                    isFavorite = false,
                    isSensitive = true,
                    isDemo = false,
                    categories = listOf(SmartCategory.SENSITIVE_INFO),
                ),
            ),
        )

        override fun observeCollections(): Flow<List<CollectionWithCount>> = flowOf(
            SmartCategory.entries.map {
                CollectionWithCount(it.collectionId, it.displayName, isSystem = true, it.isSensitiveByDefault, 0)
            },
        )
        override fun observeFavoritesCount(): Flow<Int> = flowOf(0)
        override fun observeCollectionName(collectionId: String): Flow<String> = flowOf("Sensitive Information")
        override fun observeScreenshotsInCollection(collectionId: String): Flow<List<ScreenshotSummary>> = shots
        override fun observeFavoriteScreenshots(): Flow<List<ScreenshotSummary>> = flowOf(emptyList())
        override suspend fun getCategoryIdsForScreenshot(screenshotId: String) =
            AppResult.Success(savedCategories[screenshotId].orEmpty())
        override suspend fun updateScreenshotCategories(
            screenshotId: String,
            categoryIds: List<String>,
        ): AppResult<Unit> {
            savedCategories[screenshotId] = categoryIds
            return AppResult.Success(Unit)
        }
        override suspend fun createCustomCollection(name: String) = AppResult.Success("usr_1")
        override suspend fun deleteCustomCollection(collectionId: String) = AppResult.Success(Unit)
        override suspend fun toggleFavorite(screenshotId: String) = AppResult.Success(Unit)
    }
}
