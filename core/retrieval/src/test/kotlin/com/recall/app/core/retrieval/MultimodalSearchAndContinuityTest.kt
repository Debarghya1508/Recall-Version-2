package com.recall.app.core.retrieval

import android.graphics.Bitmap
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.ai.TextEmbedder
import com.recall.app.core.ai.VisionEmbeddingProvider
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.database.dao.ScreenshotHashRow
import com.recall.app.core.database.dao.SearchBlockRow
import com.recall.app.core.database.dao.SearchCandidateRow
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.database.entity.SearchHistoryEntity
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.MatchReasonType
import com.recall.app.core.model.ModelLicenseStatus
import com.recall.app.core.model.ModelProvenance
import com.recall.app.core.model.MultimodalModelManifest
import com.recall.app.core.model.SearchQuery
import java.nio.file.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MultimodalSearchAndContinuityTest {

    private class FakeLogger : RecallLogger {
        override fun d(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, throwable: Throwable?) = Unit
        override fun e(tag: String, message: String, throwable: Throwable?) = Unit
    }

    private class FakeTextEmbedder : TextEmbedder {
        override val modelId = "all-minilm-l6-v2-int8"
        override val modelVersion = 1
        override val dimension = 4
        override suspend fun embed(text: String) = AppResult.Success(floatArrayOf(1f, 0f, 0f, 0f))
        override suspend fun embedBatch(texts: List<String>) =
            AppResult.Success(texts.map { floatArrayOf(1f, 0f, 0f, 0f) })
    }

    private class FakeVisionProvider(private val space: ModelProvenance) : VisionEmbeddingProvider {
        override fun manifest() = MultimodalModelManifest(
            modelId = space.modelId,
            modelVersion = space.modelVersion,
            dimension = space.dimension,
            licenseSpdx = "Apache-2.0",
            licenseStatus = ModelLicenseStatus.APPROVED_COMMERCIAL,
            imageInputSizePx = 224,
            maxTextTokens = 64,
            quantization = "INT8",
            visionAssetFileName = "v.tflite",
            textAssetFileName = "t.tflite",
            sha256 = "",
        )
        override fun activeProvenance(): ModelProvenance = space
        override fun isModelInstalled(): Boolean = true
        override suspend fun embedImage(bitmap: Bitmap): AppResult<FloatArray> =
            AppResult.Failure(AppError.ModelError("unused in query test"))
        override suspend fun embedTextQuery(query: String): AppResult<FloatArray> =
            if ("mountain" in query.lowercase() || "lake" in query.lowercase()) {
                AppResult.Success(floatArrayOf(0.95f, 0.31f, 0f, 0f))
            } else {
                AppResult.Success(floatArrayOf(0f, 0f, 1f, 0f))
            }
    }

    private class StubSearchDao(private val candidates: List<SearchCandidateRow>) : SearchDao {
        override suspend fun countTotalIndexed() = candidates.size
        override suspend fun countVisibleIndexed(includeSensitive: Boolean) = candidates.size
        override suspend fun searchFtsIds(ftsQuery: String, includeSensitive: Boolean, limit: Int): List<String> =
            emptyList()
        override suspend fun findExactEntities(normalizedValue: String, includeSensitive: Boolean) =
            emptyList<ExtractedEntityRow>()
        override suspend fun findIdsByDateWindow(startMs: Long, endMs: Long, includeSensitive: Boolean, limit: Int) =
            emptyList<String>()
        override suspend fun findIdsByCollectionIds(
            collectionIds: List<String>,
            includeSensitive: Boolean,
            limit: Int,
        ) = emptyList<String>()
        override suspend fun findRecentIndexedIds(includeSensitive: Boolean, limit: Int) =
            candidates.map { it.id }.take(limit)
        override suspend fun loadAllIndexedEmbeddings() = emptyList<EmbeddingEntity>()
        override suspend fun countIndexedEmbeddings() = 0
        override suspend fun loadIndexedEmbeddingsPage(limit: Int, offset: Int) = emptyList<EmbeddingEntity>()
        override suspend fun loadSearchCandidates(ids: List<String>, includeSensitive: Boolean) =
            candidates.filter { it.id in ids }
        override suspend fun loadTopBlocksForScreenshots(ids: List<String>) = emptyList<SearchBlockRow>()
        override suspend fun loadAllBlocksForScreenshots(ids: List<String>) = emptyList<SearchBlockRow>()
        override suspend fun findSha256ForScreenshots(ids: List<String>) = emptyList<ScreenshotHashRow>()
        override suspend fun loadEntitiesForScreenshots(ids: List<String>) = emptyList<ExtractedEntityRow>()
        override suspend fun loadCategoryRefsForScreenshots(ids: List<String>) =
            emptyList<com.recall.app.core.database.dao.ScreenshotCategoryRefRow>()
        override suspend fun upsertSearchHistory(entry: SearchHistoryEntity) = Unit
        override fun observeSearchHistory(): Flow<List<SearchHistoryEntity>> = flowOf(emptyList())
        override suspend fun clearSearchHistory() = Unit
        override suspend fun findIndexedIdsWithoutEntities(): List<String> = emptyList()
        override suspend fun deleteEntitiesForScreenshot(screenshotId: String) = Unit
        override suspend fun insertEntities(entities: List<ExtractedEntityRow>) = Unit
        override suspend fun updateContentDate(screenshotId: String, contentDateMs: Long?) = Unit
        override suspend fun updateFtsEntityTokens(screenshotId: String, entityTokens: String) = Unit
    }

    @Test
    fun `multimodal visual space retrieves textless photos via RRF without touching MiniLM space`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val root = Files.createTempDirectory("recall_mm_search").toFile()
        try {
            val visionSpace = ModelProvenance("siglip-base-patch16-224-int8", 1, 4)
            val clock = object : TimeProvider {
                override fun nowEpochMs(): Long = 10_000L
            }
            val engine = PersistentQuantizedVectorEngine(root, clock, FakeLogger(), dispatcher, dispatcher)
            val mountainQ = VectorBlobCodec.quantizeInt8(
                VectorBlobCodec.l2Normalize(floatArrayOf(0.95f, 0.31f, 0f, 0f)),
            )
            val receiptQ = VectorBlobCodec.quantizeInt8(VectorBlobCodec.l2Normalize(floatArrayOf(0f, 0f, 0f, 1f)))
            engine.loadOrCreate(visionSpace) {
                listOf(
                    VectorRecord("photo_lake", 0, null, mountainQ.bytes, mountainQ.scale),
                    VectorRecord("shot_bill", 0, null, receiptQ.bytes, receiptQ.scale),
                )
            }

            val rows = listOf(
                SearchCandidateRow(
                    id = "photo_lake",
                    thumbnailPath = null,
                    sourceUri = "content://lake",
                    mediaStatus = "AVAILABLE",
                    indexingStatus = "INDEXED",
                    capturedAtMs = 9_000L,
                    contentDateMs = null,
                    isFavorite = false,
                    isSensitive = false,
                    isDemo = false,
                    normalizedText = "",
                    visualTags = "Nature, Water",
                    dominantColors = "Blue, Green",
                ),
                SearchCandidateRow(
                    id = "shot_bill",
                    thumbnailPath = null,
                    sourceUri = "content://bill",
                    mediaStatus = "AVAILABLE",
                    indexingStatus = "INDEXED",
                    capturedAtMs = 9_100L,
                    contentDateMs = null,
                    isFavorite = false,
                    isSensitive = false,
                    isDemo = false,
                    normalizedText = "Electricity Bill Rs 850",
                    visualTags = "Paper",
                    dominantColors = "White",
                ),
            )
            val dao = StubSearchDao(rows)
            val repo = SearchRepositoryImpl(
                searchDao = dao,
                vectorIndex = InMemoryVectorIndex(dao, dispatcher, dispatcher, engine),
                textEmbedder = FakeTextEmbedder(),
                timeProvider = clock,
                logger = FakeLogger(),
                ioDispatcher = dispatcher,
                defaultDispatcher = dispatcher,
                vaultAndBatchDao = null,
                visionEmbeddingProvider = FakeVisionProvider(visionSpace),
                vectorIndexEngine = engine,
            )

            val res = repo.search(SearchQuery(rawText = "mountains and a lake"))
            assertThat(res).isInstanceOf(AppResult.Success::class.java)
            val items = (res as AppResult.Success).value.results
            assertThat(items).hasSize(1)
            assertThat(items.first().screenshot.id).isEqualTo("photo_lake")
            assertThat(items.first().reasons.map { it.type }).contains(MatchReasonType.VISUAL_SEMANTIC)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `dark background red warning query ranks matching screenshot and page continuity groups related pages`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val clock = object : TimeProvider {
                override fun nowEpochMs(): Long = 10_000L
            }
            val rows = listOf(
                SearchCandidateRow(
                    id = "warn_dark",
                    thumbnailPath = null,
                    sourceUri = null,
                    mediaStatus = "AVAILABLE",
                    indexingStatus = "INDEXED",
                    capturedAtMs = 8_000L,
                    contentDateMs = null,
                    isFavorite = false,
                    isSensitive = false,
                    isDemo = false,
                    normalizedText = "System security warning invalid certificate",
                    visualTags = "Warning",
                    dominantColors = "Black, Red",
                ),
                SearchCandidateRow(
                    id = "notes_white",
                    thumbnailPath = null,
                    sourceUri = null,
                    mediaStatus = "AVAILABLE",
                    indexingStatus = "INDEXED",
                    capturedAtMs = 8_500L,
                    contentDateMs = null,
                    isFavorite = false,
                    isSensitive = false,
                    isDemo = false,
                    normalizedText = "Grocery list milk apples",
                    visualTags = "Document",
                    dominantColors = "White",
                ),
            )
            val dao = StubSearchDao(rows)
            val repo = SearchRepositoryImpl(
                searchDao = dao,
                vectorIndex = InMemoryVectorIndex(dao, dispatcher, dispatcher),
                textEmbedder = FakeTextEmbedder(),
                timeProvider = clock,
                logger = FakeLogger(),
                ioDispatcher = dispatcher,
                defaultDispatcher = dispatcher,
            )

            val res = repo.search(SearchQuery(rawText = "black background and red warning"))
            val items = (res as AppResult.Success).value.results
            assertThat(items.first().screenshot.id).isEqualTo("warn_dark")

            val continuitySameDoc = VisualSimilarityScorer.scoreDocumentPageContinuity(
                layoutA = "ACADEMIC_DOCUMENT",
                textA = "Stanford CS229 Machine Learning Lecture 4\nPage 1\nConvex Optimization",
                capturedAtA = 100_000L,
                layoutB = "ACADEMIC_DOCUMENT",
                textB = "Stanford CS229 Machine Learning Lecture 4\nPage 2\nGradient Descent",
                capturedAtB = 140_000L,
            )
            val continuityUnrelated = VisualSimilarityScorer.scoreDocumentPageContinuity(
                layoutA = "ACADEMIC_DOCUMENT",
                textA = "Stanford CS229 Machine Learning",
                capturedAtA = 100_000L,
                layoutB = "RECEIPT_INVOICE",
                textB = "Swiggy Food Order 450",
                capturedAtB = 140_000L,
            )
            assertThat(continuitySameDoc).isGreaterThan(0.70)
            assertThat(continuityUnrelated).isEqualTo(0.0)
        }
}
