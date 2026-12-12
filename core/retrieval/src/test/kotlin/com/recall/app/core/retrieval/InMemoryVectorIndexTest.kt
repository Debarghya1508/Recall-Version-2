package com.recall.app.core.retrieval

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.database.entity.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

class InMemoryVectorIndexTest {

    private class FakeSearchDao(private val embeddings: List<EmbeddingEntity>) : SearchDao {
        override suspend fun searchFtsIds(ftsQuery: String, includeSensitive: Boolean, limit: Int): List<String> =
            emptyList()

        override suspend fun loadIndexedEmbeddingsPage(limit: Int, offset: Int): List<EmbeddingEntity> =
            embeddings.drop(offset).take(limit)

        override suspend fun loadAllIndexedEmbeddings(): List<EmbeddingEntity> = embeddings

        override suspend fun findExactEntities(
            normalizedValue: String,
            includeSensitive: Boolean,
        ): List<ExtractedEntityRow> = emptyList()

        override fun observeSearchHistory(): Flow<List<SearchHistoryEntity>> = flowOf(emptyList())

        override suspend fun upsertSearchHistory(entry: SearchHistoryEntity) = Unit

        override suspend fun clearSearchHistory() = Unit

        override suspend fun countTotalIndexed(): Int = 0

        override suspend fun countIndexedEmbeddings(): Int = embeddings.size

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

    @Test
    fun `warmup loads matching model version and ranks best chunk per screenshot`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val entities = listOf(
            makeEmbedding("s1", chunkIndex = -1, blockId = null, floatArrayOf(0.5f, 0.5f, 0f, 0f), version = 1),
            makeEmbedding("s1", chunkIndex = 0, blockId = "b_best", floatArrayOf(1f, 0f, 0f, 0f), version = 1),
            makeEmbedding("s2", chunkIndex = -1, blockId = null, floatArrayOf(0f, 1f, 0f, 0f), version = 1),
            makeEmbedding("s3_old", chunkIndex = -1, blockId = null, floatArrayOf(1f, 0f, 0f, 0f), version = 0),
        )
        val index = InMemoryVectorIndex(FakeSearchDao(entities), dispatcher, dispatcher)

        val loaded = index.warmup(modelId = "m1", modelVersion = 1, expectedDim = 4)
        assertThat(loaded).isEqualTo(3)
        assertThat(index.isWarmedUp()).isTrue()

        val query = VectorBlobCodec.l2Normalize(floatArrayOf(1f, 0f, 0f, 0f))
        val hits = index.searchTopK(queryNormalized = query, minScore = 0.5f)
        assertThat(hits).hasSize(1)
        assertThat(hits.first().screenshotId).isEqualTo("s1")
        assertThat(hits.first().bestBlockId).isEqualTo("b_best")
        assertThat(hits.first().score).isWithin(0.02f).of(1.0f)
    }

    @Test
    fun `searchTopK respects allowedScreenshotIds filter and removeScreenshot`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val index = InMemoryVectorIndex(FakeSearchDao(emptyList()), dispatcher, dispatcher)

        index.upsertForScreenshot(
            "s1",
            listOf(makeEmbedding("s1", -1, null, floatArrayOf(1f, 0f, 0f, 0f), version = 1)),
        )
        index.upsertForScreenshot(
            "s2",
            listOf(makeEmbedding("s2", -1, null, floatArrayOf(0.9f, 0.435f, 0f, 0f), version = 1)),
        )

        val query = VectorBlobCodec.l2Normalize(floatArrayOf(1f, 0f, 0f, 0f))
        val filtered = index.searchTopK(query, allowedScreenshotIds = setOf("s2"), minScore = 0.2f)
        assertThat(filtered.map { it.screenshotId }).containsExactly("s2")

        index.removeScreenshot("s2")
        val afterRemove = index.searchTopK(query, minScore = 0.2f)
        assertThat(afterRemove.map { it.screenshotId }).containsExactly("s1")
    }

    private fun makeEmbedding(
        screenshotId: String,
        chunkIndex: Int,
        blockId: String?,
        raw: FloatArray,
        version: Int,
    ): EmbeddingEntity {
        val norm = VectorBlobCodec.l2Normalize(raw)
        val q = VectorBlobCodec.quantizeInt8(norm)
        return EmbeddingEntity(
            id = "${screenshotId}_c$chunkIndex",
            screenshotId = screenshotId,
            chunkIndex = chunkIndex,
            blockId = blockId,
            modelId = "m1",
            modelVersion = version,
            dimension = raw.size,
            quantization = "INT8_L2",
            scale = q.scale,
            vectorBlob = q.bytes,
        )
    }
}
