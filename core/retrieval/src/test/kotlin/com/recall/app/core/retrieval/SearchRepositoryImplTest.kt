package com.recall.app.core.retrieval

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.ai.TextEmbedder
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.database.dao.ScreenshotCategoryRefRow
import com.recall.app.core.database.dao.SearchBlockRow
import com.recall.app.core.database.dao.SearchCandidateRow
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.database.entity.SearchHistoryEntity
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.SearchEmptyReason
import com.recall.app.core.model.SearchQuery
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

class SearchRepositoryImplTest {

    private class FakeLogger : RecallLogger {
        override fun d(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, throwable: Throwable?) = Unit
        override fun e(tag: String, message: String, throwable: Throwable?) = Unit
    }

    private class FakeEmbedder(private val vectorByQuery: Map<String, FloatArray>) : TextEmbedder {
        override val modelId: String = "minilm"
        override val modelVersion: Int = 1
        override val dimension: Int = 4

        override suspend fun embed(text: String): AppResult<FloatArray> {
            val vec = vectorByQuery.entries.firstOrNull { (k, _) ->
                text.contains(k, ignoreCase = true)
            }?.value ?: floatArrayOf(0f, 0f, 0f, 1f)
            return AppResult.Success(vec)
        }

        override suspend fun embedBatch(texts: List<String>): AppResult<List<FloatArray>> =
            AppResult.Success(texts.map { (embed(it) as AppResult.Success).value })
    }

    private class InMemorySearchDao : SearchDao {
        val candidates = mutableListOf<SearchCandidateRow>()
        val embeddings = mutableListOf<EmbeddingEntity>()
        val blocks = mutableListOf<SearchBlockRow>()

        override suspend fun searchFtsIds(ftsQuery: String, includeSensitive: Boolean, limit: Int): List<String> {
            val terms = ftsQuery.replace("*", "").split(" OR ").map { it.trim().lowercase() }
            return candidates
                .filter { includeSensitive || !it.isSensitive }
                .filter { row ->
                    terms.any { term -> term.isNotBlank() && row.normalizedText.lowercase().contains(term) }
                }
                .take(limit)
                .map { it.id }
        }

        override suspend fun loadIndexedEmbeddingsPage(limit: Int, offset: Int): List<EmbeddingEntity> =
            embeddings.drop(offset).take(limit)

        override suspend fun loadAllIndexedEmbeddings(): List<EmbeddingEntity> = embeddings
        override suspend fun findExactEntities(normalizedValue: String, includeSensitive: Boolean) =
            emptyList<ExtractedEntityRow>()
        override fun observeSearchHistory(): Flow<List<SearchHistoryEntity>> = flowOf(emptyList())
        override suspend fun upsertSearchHistory(entry: SearchHistoryEntity) = Unit
        override suspend fun clearSearchHistory() = Unit
        override suspend fun countTotalIndexed(): Int = candidates.size
        override suspend fun countIndexedEmbeddings(): Int = embeddings.size
        override suspend fun countVisibleIndexed(includeSensitive: Boolean): Int =
            candidates.count { includeSensitive || !it.isSensitive }
        override suspend fun findIdsByDateWindow(startMs: Long, endMs: Long, includeSensitive: Boolean, limit: Int) =
            candidates.filter { includeSensitive || !it.isSensitive }
                .filter {
                    it.capturedAtMs in startMs..endMs ||
                        (it.contentDateMs != null && it.contentDateMs in startMs..endMs)
                }
                .map { it.id }
        override suspend fun findIdsByCollectionIds(
            collectionIds: List<String>,
            includeSensitive: Boolean,
            limit: Int,
        ) = emptyList<String>()
        override suspend fun findRecentIndexedIds(includeSensitive: Boolean, limit: Int) =
            candidates.filter { includeSensitive || !it.isSensitive }.take(limit).map { it.id }
        override suspend fun loadSearchCandidates(ids: List<String>, includeSensitive: Boolean) =
            candidates.filter { it.id in ids && (includeSensitive || !it.isSensitive) }
        override suspend fun loadTopBlocksForScreenshots(ids: List<String>) = blocks.filter { it.screenshotId in ids }
        override suspend fun loadAllBlocksForScreenshots(ids: List<String>) = blocks.filter { it.screenshotId in ids }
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

    @Test
    fun `returns NO_INDEXED_ITEMS when empty and SENSITIVE_EXCLUDED when only sensitive rows exist`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dao = InMemorySearchDao()
        val repo = SearchRepositoryImpl(
            searchDao = dao,
            vectorIndex = InMemoryVectorIndex(dao, dispatcher, dispatcher),
            textEmbedder = FakeEmbedder(emptyMap()),
            timeProvider = object : TimeProvider {
                override fun nowEpochMs() = 1_765_000_000_000L
            },
            logger = FakeLogger(),
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
        )

        val emptyRes = (repo.search(SearchQuery("upi")) as AppResult.Success).value
        assertThat(emptyRes.emptyReason).isEqualTo(SearchEmptyReason.NO_INDEXED_ITEMS)

        dao.candidates.add(makeRow("otp1", "OTP 842910 for netbanking", isSensitive = true))
        val maskedRes = (repo.search(SearchQuery("otp", includeSensitive = false)) as AppResult.Success).value
        assertThat(maskedRes.emptyReason).isEqualTo(SearchEmptyReason.SENSITIVE_EXCLUDED)
    }

    @Test
    fun `hybrid search resyncs vector index and returns ranked snippet and redacted sensitive preview`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dao = InMemorySearchDao()
        dao.candidates.add(makeRow("shot_upi", "Paid ₹500 to Cafe Coffee Day via UPI txn@okicici", isSensitive = false))
        dao.candidates.add(makeRow("shot_big", "Paid ₹5000 for flight ticket", isSensitive = false))
        dao.candidates.add(makeRow("shot_secret", "Bank PIN and ₹500 alert", isSensitive = true))
        dao.embeddings.add(makeEmbedding("shot_upi", floatArrayOf(1f, 0f, 0f, 0f)))
        dao.embeddings.add(makeEmbedding("shot_big", floatArrayOf(0.8f, 0.6f, 0f, 0f)))

        val repo = SearchRepositoryImpl(
            searchDao = dao,
            vectorIndex = InMemoryVectorIndex(dao, dispatcher, dispatcher),
            textEmbedder = FakeEmbedder(mapOf("500" to floatArrayOf(1f, 0f, 0f, 0f))),
            timeProvider = object : TimeProvider {
                override fun nowEpochMs() = 1_765_000_000_000L
            },
            logger = FakeLogger(),
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
        )

        val res = (
            repo.search(
                SearchQuery("UPI payment 500 rupees", includeSensitive = false),
            ) as AppResult.Success
            ).value
        assertThat(res.emptyReason).isNull()
        assertThat(res.results.map { it.screenshot.id }).doesNotContain("shot_secret")
        assertThat(res.results.first().screenshot.id).isEqualTo("shot_upi")
        assertThat(res.results.first().snippet).contains("500")

        val withSensitive = (repo.search(SearchQuery("500", includeSensitive = true)) as AppResult.Success).value
        val secretHit = withSensitive.results.firstOrNull { it.screenshot.id == "shot_secret" }
        assertThat(secretHit).isNotNull()
        assertThat(secretHit?.snippet).isNull()
    }

    private fun makeRow(id: String, text: String, isSensitive: Boolean) = SearchCandidateRow(
        id = id,
        thumbnailPath = null,
        sourceUri = null,
        mediaStatus = MediaStatus.AVAILABLE.name,
        indexingStatus = IndexingStatus.INDEXED.name,
        capturedAtMs = 1_765_000_000_000L,
        contentDateMs = null,
        isFavorite = false,
        isSensitive = isSensitive,
        isDemo = false,
        normalizedText = text,
    )

    private fun makeEmbedding(id: String, vec: FloatArray): EmbeddingEntity {
        val norm = VectorBlobCodec.l2Normalize(vec)
        val q = VectorBlobCodec.quantizeInt8(norm)
        return EmbeddingEntity(
            id = "${id}_c-1",
            screenshotId = id,
            chunkIndex = -1,
            blockId = null,
            modelId = "minilm",
            modelVersion = 1,
            dimension = 4,
            quantization = "INT8_L2",
            scale = q.scale,
            vectorBlob = q.bytes,
        )
    }
}
