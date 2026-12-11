package com.recall.app.feature.lens

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.CollectionRepository
import com.recall.app.core.model.CollectionWithCount
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.IndexingJobStatus
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import com.recall.app.core.model.ReminderItem
import com.recall.app.core.model.ReminderRepository
import com.recall.app.core.model.ReminderSchedule
import com.recall.app.core.model.ScreenshotDetail
import com.recall.app.core.model.ScreenshotRepository
import com.recall.app.core.model.ScreenshotSummary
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

class LensViewModelTest {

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
    fun `observes detail, selects block, toggles favorite, and gates external actions behind confirmation`() = runTest {
        val upiEntity = ExtractedEntity(
            id = "e1",
            screenshotId = "s1",
            blockId = "b1",
            type = EntityType.UPI_ID,
            rawValue = "rahul@okaxis",
            normalizedValue = "rahul@okaxis",
            confidence = ConfidenceLevel.HIGH,
            bounds = NormalizedRect(0.1f, 0.2f, 0.5f, 0.3f),
        )
        val detail = ScreenshotDetail(
            summary = ScreenshotSummary(
                id = "s1",
                thumbnailPath = null,
                sourceUri = null,
                mediaStatus = MediaStatus.AVAILABLE,
                indexingStatus = IndexingStatus.INDEXED,
                capturedAtMs = 100L,
                contentDateMs = null,
                isFavorite = false,
                isSensitive = false,
                isDemo = true,
                categories = emptyList(),
            ),
            privateMediaPath = null,
            width = 1080,
            height = 1920,
            fileSizeBytes = 2048L,
            ocrDocument = OcrDocument(
                screenshotId = "s1",
                rawText = "Pay to rahul@okaxis",
                normalizedText = "Pay to rahul@okaxis",
                detectedScripts = setOf(OcrScript.LATIN),
                blocks = listOf(
                    OcrBlock(
                        "b1",
                        "s1",
                        0,
                        "Pay to rahul@okaxis",
                        NormalizedRect(0.1f, 0.2f, 0.5f, 0.3f),
                        OcrScript.LATIN,
                    ),
                ),
                engineVersion = 1,
                processedAtMs = 1L,
            ),
            entities = listOf(upiEntity),
        )

        var toggledFavId: String? = null
        val repo = object : ScreenshotRepository {
            override fun observeAll(includeSensitive: Boolean) = flowOf(emptyList<ScreenshotSummary>())
            override fun observeById(id: String): Flow<ScreenshotDetail?> = MutableStateFlow(detail)
            override fun observeIndexingJobs() = flowOf(emptyList<IndexingJobStatus>())
            override suspend fun retryFailedJobs() = AppResult.Success(0)
            override suspend fun cancelActiveJobs() = AppResult.Success(Unit)
            override suspend fun deleteScreenshots(ids: List<String>, deleteSystemMedia: Boolean) =
                AppResult.Success(com.recall.app.core.model.CleanupResult(0, 0L))
            override suspend fun wipeAllIndexData() = AppResult.Success(Unit)
        }
        val colRepo = object : CollectionRepository {
            override fun observeCollections(): Flow<List<CollectionWithCount>> = flowOf(emptyList())
            override fun observeFavoritesCount(): Flow<Int> = flowOf(0)
            override fun observeCollectionName(collectionId: String): Flow<String> = flowOf("")
            override fun observeScreenshotsInCollection(collectionId: String) = flowOf(emptyList<ScreenshotSummary>())
            override fun observeFavoriteScreenshots() = flowOf(emptyList<ScreenshotSummary>())
            override suspend fun getCategoryIdsForScreenshot(screenshotId: String) =
                AppResult.Success(emptyList<String>())
            override suspend fun updateScreenshotCategories(screenshotId: String, categoryIds: List<String>) =
                AppResult.Success(Unit)
            override suspend fun createCustomCollection(name: String) = AppResult.Success("usr_1")
            override suspend fun deleteCustomCollection(collectionId: String) = AppResult.Success(Unit)
            override suspend fun toggleFavorite(screenshotId: String): AppResult<Unit> {
                toggledFavId = screenshotId
                return AppResult.Success(Unit)
            }
        }

        val reminderRepo = object : ReminderRepository {
            override fun observeReminders(): Flow<List<ReminderItem>> = flowOf(emptyList())
            override suspend fun confirmReminder(suggestionId: String, schedule: ReminderSchedule) =
                AppResult.Success(Unit)
            override suspend fun createReminder(screenshotId: String?, schedule: ReminderSchedule) =
                AppResult.Success("rem_1")
            override suspend fun rescheduleReminder(reminderId: String, schedule: ReminderSchedule) =
                AppResult.Success(Unit)
            override suspend fun dismissSuggestion(suggestionId: String) = AppResult.Success(Unit)
            override suspend fun deleteReminder(reminderId: String) = AppResult.Success(Unit)
        }
        val timeProvider = object : TimeProvider {
            override fun nowEpochMs(): Long = 1000L
        }

        val viewModel = LensViewModel(repo, colRepo, reminderRepo, timeProvider)
        viewModel.uiState.test {
            assertThat(awaitItem().detail).isNull()
            viewModel.initialize("s1")
            testDispatcher.scheduler.advanceUntilIdle()

            val loaded = expectMostRecentItem()
            assertThat(loaded.detail?.entities).hasSize(1)

            viewModel.openEntityActions(upiEntity)
            val withSheet = expectMostRecentItem()
            assertThat(withSheet.selectedBlockId).isEqualTo("b1")
            assertThat(withSheet.pendingActionEntity).isEqualTo(upiEntity)

            val actions = viewModel.actionsFor(upiEntity)
            val openUpi = actions.first { it.kind == SmartActionKind.OPEN_UPI }
            assertThat(openUpi.requiresConfirmation).isTrue()
            assertThat(openUpi.payload).isEqualTo("upi://pay?pa=rahul@okaxis")

            viewModel.toggleFavorite()
            testDispatcher.scheduler.advanceUntilIdle()
            assertThat(toggledFavId).isEqualTo("s1")
            cancelAndIgnoreRemainingEvents()
        }
    }
}
