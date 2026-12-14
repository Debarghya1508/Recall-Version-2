package com.recall.app.core.retrieval

import com.recall.app.core.common.DefaultDispatcher
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.model.MemoryVectorChunk
import com.recall.app.core.model.ModelProvenance
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Vector similarity index facade backed on-device by persistent checksummed binary storage
 * ([PersistentQuantizedVectorEngine]) with automatic pure-memory fallback for isolated unit tests.
 */
@Singleton
class InMemoryVectorIndex @Inject constructor(
    private val searchDao: SearchDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
    private val persistentEngine: PersistentQuantizedVectorEngine?,
) {
    constructor(
        searchDao: SearchDao,
        ioDispatcher: CoroutineDispatcher,
        defaultDispatcher: CoroutineDispatcher,
    ) : this(
        searchDao = searchDao,
        ioDispatcher = ioDispatcher,
        defaultDispatcher = defaultDispatcher,
        persistentEngine = null,
    )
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

    @Volatile
    private var activeSpace: ModelProvenance? = null

    suspend fun warmup(modelId: String, modelVersion: Int, expectedDim: Int): Int {
        val space = ModelProvenance(modelId, modelVersion, expectedDim)
        val engine = persistentEngine
        if (engine != null) {
            val report = engine.loadOrCreate(space) {
                withContext(ioDispatcher) {
                    loadAllEmbeddingsPaged(searchDao)
                        .filter {
                            it.modelId == modelId &&
                                it.modelVersion == modelVersion &&
                                it.dimension == expectedDim
                        }
                        .map { it.toVectorRecord() }
                }
            }
            activeSpace = space
            warmedUp = true
            return report.recordCount
        }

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
            activeSpace = space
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
        val engine = persistentEngine
        val space = activeSpace
        if (engine != null && space != null) {
            val matching = entities
                .filter {
                    it.modelId == space.modelId &&
                        it.modelVersion == space.modelVersion &&
                        it.dimension == space.dimension
                }
                .map { it.toVectorRecord() }
            engine.upsertBatch(space, screenshotId, matching)
            return
        }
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
        val engine = persistentEngine
        val space = activeSpace
        if (engine != null && space != null) {
            engine.markDeleted(space, setOf(screenshotId))
            return
        }
        mutex.withLock {
            entriesByScreenshot.remove(screenshotId)
            rebuildSnapshotLocked()
        }
    }

    suspend fun upsertChunks(space: ModelProvenance, memoryId: String, chunks: List<MemoryVectorChunk>) {
        val engine = persistentEngine
        if (engine != null) {
            if (!warmedUp || activeSpace?.spaceKey != space.spaceKey) {
                warmup(space.modelId, space.modelVersion, space.dimension)
            }
            val records = chunks.map {
                VectorRecord(
                    memoryId = it.memoryId,
                    chunkIndex = it.chunkIndex,
                    blockId = it.blockId,
                    quantized = it.quantized,
                    scale = it.scale,
                )
            }
            engine.upsertBatch(space, memoryId, records)
            return
        }
        val converted = chunks.map {
            VectorEntry(
                screenshotId = it.memoryId,
                chunkIndex = it.chunkIndex,
                blockId = it.blockId,
                quantized = it.quantized,
                scale = it.scale,
            )
        }
        mutex.withLock {
            if (converted.isEmpty()) {
                entriesByScreenshot.remove(memoryId)
            } else {
                entriesByScreenshot[memoryId] = converted
            }
            rebuildSnapshotLocked()
            activeSpace = space
        }
    }

    suspend fun deleteChunks(space: ModelProvenance, memoryIds: Set<String>) {
        if (memoryIds.isEmpty()) return
        val engine = persistentEngine
        if (engine != null) {
            if (!warmedUp || activeSpace?.spaceKey != space.spaceKey) {
                warmup(space.modelId, space.modelVersion, space.dimension)
            }
            engine.markDeleted(space, memoryIds)
            return
        }
        mutex.withLock {
            var changed = false
            memoryIds.forEach { id ->
                if (entriesByScreenshot.remove(id) != null) changed = true
            }
            if (changed) rebuildSnapshotLocked()
        }
    }

    suspend fun clear() {
        val engine = persistentEngine
        val space = activeSpace
        if (engine != null && space != null) {
            engine.clearSpace(space)
            warmedUp = false
            return
        }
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
    ): List<VectorHit> {
        val engine = persistentEngine
        val space = activeSpace
        if (engine != null && space != null) {
            return engine.searchTopK(space, queryNormalized, allowedScreenshotIds, topK, minScore)
        }
        return withContext(defaultDispatcher) {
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
    }

    fun isWarmedUp(): Boolean = warmedUp

    fun activeSpaceKey(): String? = activeSpace?.spaceKey

    suspend fun entryCount(): Int {
        val engine = persistentEngine
        val space = activeSpace
        return if (engine != null && space != null) engine.activeCount(space) else flatSnapshot.size
    }

    private fun EmbeddingEntity.toVectorRecord() = VectorRecord(
        memoryId = screenshotId,
        chunkIndex = chunkIndex,
        blockId = blockId,
        quantized = vectorBlob,
        scale = scale,
    )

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
