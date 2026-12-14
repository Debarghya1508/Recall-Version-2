package com.recall.app.core.media

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.ai.CategoryClassifier
import com.recall.app.core.ai.EntityExtractor
import com.recall.app.core.ai.TextEmbedder
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.CollectionCountRow
import com.recall.app.core.database.dao.CollectionDao
import com.recall.app.core.database.dao.ReminderDao
import com.recall.app.core.database.entity.CollectionEntity
import com.recall.app.core.database.entity.ReminderEntity
import com.recall.app.core.database.entity.ReminderSuggestionEntity
import com.recall.app.core.database.entity.ScreenshotCategoryCrossRef
import com.recall.app.core.database.entity.ScreenshotEntity
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.IngestionStage
import com.recall.app.core.model.MemoryCluster
import com.recall.app.core.model.MemoryGraphRepository
import com.recall.app.core.model.MemoryVectorChunk
import com.recall.app.core.model.ModelProvenance
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import com.recall.app.core.model.SmartCategory
import com.recall.app.core.model.VectorIndexUpdater
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PostOcrPipelineCoordinatorTest {

    private class FakeLogger : RecallLogger {
        override fun d(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, throwable: Throwable?) = Unit
        override fun e(tag: String, message: String, throwable: Throwable?) = Unit
    }

    private class FakeEmbedder : TextEmbedder {
        override val modelId: String = "fake-minilm"
        override val modelVersion: Int = 2
        override val dimension: Int = 4
        override suspend fun embed(text: String) = AppResult.Success(floatArrayOf(1f, 0f, 0f, 0f))
        override suspend fun embedBatch(texts: List<String>) =
            AppResult.Success(texts.map { floatArrayOf(1f, 0f, 0f, 0f) })
    }

    private class StubCollectionDao : CollectionDao {
        override fun observeCollectionsWithCounts(): Flow<List<CollectionCountRow>> = flowOf(emptyList())
        override suspend fun insertDefaultCollections(collections: List<CollectionEntity>) = Unit
        override suspend fun upsertCollection(collection: CollectionEntity) = Unit
        override fun observeFavoritesCount(): Flow<Int> = flowOf(0)
        override fun observeCollection(collectionId: String): Flow<CollectionEntity?> = flowOf(null)
        override suspend fun findCollectionByName(name: String): CollectionEntity? = null
        override suspend fun findCollectionNamesByIds(ids: List<String>): List<String> = emptyList()
        override fun observeScreenshotsInCollection(collectionId: String): Flow<List<ScreenshotEntity>> =
            flowOf(emptyList())
        override fun observeFavoriteScreenshots(): Flow<List<ScreenshotEntity>> = flowOf(emptyList())
        override fun observeCategoryIdsForScreenshot(screenshotId: String): Flow<List<String>> = flowOf(emptyList())
        override suspend fun findCategoryIdsForScreenshot(screenshotId: String): List<String> = emptyList()
        override suspend fun findLockedCategoryIds(screenshotId: String): List<String> = emptyList()
        override suspend fun findIndexedIdsWithoutCategories(): List<String> = emptyList()
        override suspend fun toggleFavoriteFlag(screenshotId: String) = Unit
        override suspend fun updateSensitiveFlag(screenshotId: String, isSensitive: Boolean) = Unit
        override suspend fun deleteAllCategoriesForScreenshot(screenshotId: String) = Unit
        override suspend fun deleteUnlockedCategoriesForScreenshot(screenshotId: String) = Unit
        override suspend fun insertCategoryCrossRefs(refs: List<ScreenshotCategoryCrossRef>) = Unit
        override suspend fun deleteCustomCollection(collectionId: String): Int = 0
        override suspend fun updateFtsCollectionLabels(screenshotId: String, labels: String) = Unit
        override suspend fun setManualCategories(
            screenshotId: String,
            refs: List<ScreenshotCategoryCrossRef>,
            isSensitive: Boolean,
            labels: String,
        ) = Unit
        override suspend fun applyAutoCategoriesIfUnlocked(
            screenshotId: String,
            refs: List<ScreenshotCategoryCrossRef>,
            isSensitive: Boolean,
            labels: String,
        ) = Unit
    }

    private class StubReminderDao : ReminderDao {
        override fun observeReminders(): Flow<List<ReminderEntity>> = flowOf(emptyList())
        override fun observePendingSuggestions(): Flow<List<ReminderSuggestionEntity>> = flowOf(emptyList())
        override suspend fun findScheduledReminders() = emptyList<ReminderEntity>()
        override suspend fun findReminderById(id: String): ReminderEntity? = null
        override suspend fun findSuggestionById(id: String): ReminderSuggestionEntity? = null
        override suspend fun upsertReminder(reminder: ReminderEntity) = Unit
        override suspend fun insertSuggestions(suggestions: List<ReminderSuggestionEntity>) = Unit
        override suspend fun updateSuggestionStatus(suggestionId: String, status: String) = Unit
        override suspend fun updateReminderStatus(reminderId: String, status: String) = Unit
        override suspend fun isScreenshotSensitive(screenshotId: String): Boolean? = null
        override suspend fun deleteReminder(id: String) = Unit
    }

    private class RecordingGraphRepo : MemoryGraphRepository {
        val recomputeCount = AtomicInteger(0)
        override fun observeClusters(): Flow<List<MemoryCluster>> = flowOf(emptyList())
        override suspend fun recomputeClusters(): AppResult<Int> = AppResult.Success(recomputeCount.incrementAndGet())
        override suspend fun acceptCluster(clusterId: String, title: String?) = AppResult.Success(Unit)
        override suspend fun rejectCluster(clusterId: String) = AppResult.Success(Unit)
        override suspend fun renameCluster(clusterId: String, title: String) = AppResult.Success(Unit)
        override suspend fun addScreenshotToCluster(clusterId: String, screenshotId: String) = AppResult.Success(Unit)
        override suspend fun removeScreenshotFromCluster(clusterId: String, screenshotId: String) =
            AppResult.Success(Unit)
    }

    private class RecordingVectorUpdater : VectorIndexUpdater {
        val upsertedIds = mutableListOf<String>()
        override suspend fun upsertMemoryVectors(
            provenance: ModelProvenance,
            memoryId: String,
            chunks: List<MemoryVectorChunk>,
        ) {
            upsertedIds.add(memoryId)
        }
    }

    private fun buildCoordinator(
        graphRepo: MemoryGraphRepository,
        vectorUpdater: VectorIndexUpdater,
        debounceMs: Long,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher,
    ): PostOcrPipelineCoordinator = PostOcrPipelineCoordinator(
        embeddingBuilder = ScreenshotEmbeddingBuilder(FakeEmbedder(), FakeLogger()),
        entityHelper = ScreenshotEntityHelper(object : EntityExtractor {
            override fun extract(ocrDocument: OcrDocument): List<ExtractedEntity> = emptyList()
        }),
        categoryHelper = ScreenshotCategoryHelper(
            categoryClassifier = object : CategoryClassifier {
                override fun classify(ocrDocument: OcrDocument, entities: List<ExtractedEntity>) =
                    mapOf(SmartCategory.TRAVEL to 0.9f)
            },
            collectionDao = StubCollectionDao(),
        ),
        suggestionGenerator = ReminderSuggestionGenerator(
            reminderDao = StubReminderDao(),
            timeProvider = object : TimeProvider {
                override fun nowEpochMs(): Long = 1_000L
            },
        ),
        memoryGraphRepository = graphRepo,
        vectorIndexUpdater = vectorUpdater,
        stageTracker = null,
        graphDebounceMs = debounceMs,
        dispatcher = dispatcher,
    )

    @Test
    fun `buildArtifacts emits stages in canonical order and publishVectorsAndFollowUp coalesces graph rebuilds`() =
        runTest {
            val testDispatcher = StandardTestDispatcher(testScheduler)
            val graphRepo = RecordingGraphRepo()
            val vectorUpdater = RecordingVectorUpdater()
            val coordinator =
                buildCoordinator(graphRepo, vectorUpdater, debounceMs = 2_500L, dispatcher = testDispatcher)

            val recordedStages = mutableListOf<IngestionStage>()
            val docs = (1..5).map { idx ->
                OcrDocument(
                    screenshotId = "mem_$idx",
                    rawText = "Train booking $idx",
                    normalizedText = "Train booking $idx",
                    detectedScripts = setOf(OcrScript.LATIN),
                    blocks = emptyList(),
                    engineVersion = 1,
                    processedAtMs = 1_000L + idx,
                )
            }

            docs.forEachIndexed { idx, doc ->
                val artifacts = coordinator.buildArtifacts(doc.screenshotId, doc) { stage ->
                    if (idx == 0) recordedStages.add(stage)
                }
                coordinator.publishVectorsAndFollowUp(doc.screenshotId, doc, artifacts)
            }

            assertThat(recordedStages).containsExactly(
                IngestionStage.ENTITIES_DONE,
                IngestionStage.EMBEDDED,
                IngestionStage.CLASSIFIED,
            ).inOrder()
            assertThat(vectorUpdater.upsertedIds).containsExactly("mem_1", "mem_2", "mem_3", "mem_4", "mem_5").inOrder()
            assertThat(graphRepo.recomputeCount.get()).isEqualTo(0)

            advanceTimeBy(2_500L)
            advanceUntilIdle()
            assertThat(graphRepo.recomputeCount.get()).isEqualTo(1)
        }
}
