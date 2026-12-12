package com.recall.app.core.retrieval

import com.recall.app.core.common.DefaultDispatcher
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.EmbeddingEntity
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * In-memory exact cosine similarity index backed by Room Int8 embedding blobs (ADR-003).
 */
@Singleton
class InMemoryVectorIndex @Inject constructor(
    private val searchDao: SearchDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
) {
    data class VectorEntry(
        val screenshotId: String,
        val chunkIndex: Int,
        val blockId: String?,
        val quantized: ByteArray,
        val scale: Float,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is VectorEntry) return false
            return screenshotId == other.screenshotId &&
                chunkIndex == other.chunkIndex &&
                scale == other.scale &&
                quantized.contentEquals(other.quantized)
        }

        override fun hashCode(): Int {
            var result = screenshotId.hashCode()
            result = 31 * result + chunkIndex
            result = 31 * result + quantized.contentHashCode()
            return result
        }
    }

    data class VectorHit(val screenshotId: String, val score: Float, val bestBlockId: String?)

    private val mutex = Mutex()
    private val entriesByScreenshot = LinkedHashMap<String, List<VectorEntry>>()

    @Volatile
    private var flatSnapshot: Array<VectorEntry> = emptyArray()

    @Volatile
    private var warmedUp = false

    suspend fun warmup(modelId: String, modelVersion: Int, expectedDim: Int): Int {
        val loaded = withContext(ioDispatcher) {
            loadAllEmbeddingsPaged(searchDao)
                .filter { it.modelId == modelId && it.modelVersion == modelVersion && it.dimension == expectedDim }
        }
        return mutex.withLock {
            entriesByScreenshot.clear()
            loaded
                .groupBy { it.screenshotId }
                .forEach { (id, items) ->
                    entriesByScreenshot[id] = items.map { it.toVectorEntry() }
                }
            rebuildSnapshotLocked()
            warmedUp = true
            loaded.size
        }
    }

    internal companion object {
        const val EMBEDDING_PAGE_SIZE = 1000

        suspend fun loadAllEmbeddingsPaged(searchDao: SearchDao): List<EmbeddingEntity> {
            val all = ArrayList<EmbeddingEntity>()
            var offset = 0
            do {
                val page = searchDao.loadIndexedEmbeddingsPage(EMBEDDING_PAGE_SIZE, offset)
                all.addAll(page)
                offset += page.size
            } while (page.size >= EMBEDDING_PAGE_SIZE)
            return all
        }
    }

    suspend fun upsertForScreenshot(screenshotId: String, entities: List<EmbeddingEntity>) {
        val converted = entities.map { it.toVectorEntry() }
        mutex.withLock {
            if (converted.isEmpty()) {
                entriesByScreenshot.remove(screenshotId)
            } else {
                entriesByScreenshot[screenshotId] = converted
            }
            rebuildSnapshotLocked()
        }
    }

    suspend fun removeScreenshot(screenshotId: String) {
        mutex.withLock {
            entriesByScreenshot.remove(screenshotId)
            rebuildSnapshotLocked()
        }
    }

    suspend fun clear() {
        mutex.withLock {
            entriesByScreenshot.clear()
            flatSnapshot = emptyArray()
            warmedUp = false
        }
    }

    suspend fun searchTopK(
        queryNormalized: FloatArray,
        allowedScreenshotIds: Set<String>? = null,
        topK: Int = 200,
        minScore: Float = 0.20f,
    ): List<VectorHit> = withContext(defaultDispatcher) {
        val snapshot = flatSnapshot
        if (snapshot.isEmpty()) return@withContext emptyList()

        val initialCap = minOf(topK * 4, snapshot.size).coerceAtLeast(16)
        val bestByScreenshot = HashMap<String, VectorHit>(initialCap)
        val queryDim = queryNormalized.size

        for (i in snapshot.indices) {
            val entry = snapshot[i]
            val allowed = allowedScreenshotIds == null || entry.screenshotId in allowedScreenshotIds
            if (!allowed || entry.quantized.size != queryDim) continue

            val sim = VectorBlobCodec.dotProductNormalizedInt8(queryNormalized, entry.quantized, entry.scale)
            val existing = bestByScreenshot[entry.screenshotId]
            if (sim >= minScore && (existing == null || sim > existing.score)) {
                bestByScreenshot[entry.screenshotId] = VectorHit(
                    screenshotId = entry.screenshotId,
                    score = sim,
                    bestBlockId = entry.blockId,
                )
            }
        }

        bestByScreenshot.values
            .sortedByDescending { it.score }
            .take(topK)
    }

    fun isWarmedUp(): Boolean = warmedUp

    suspend fun entryCount(): Int = flatSnapshot.size

    private fun rebuildSnapshotLocked() {
        val total = entriesByScreenshot.values.sumOf { it.size }
        val flat = ArrayList<VectorEntry>(total)
        entriesByScreenshot.values.forEach { flat.addAll(it) }
        flatSnapshot = flat.toTypedArray()
    }

    private fun EmbeddingEntity.toVectorEntry() = VectorEntry(
        screenshotId = screenshotId,
        chunkIndex = chunkIndex,
        blockId = blockId,
        quantized = vectorBlob,
        scale = scale,
    )
}
