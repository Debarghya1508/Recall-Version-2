package com.recall.app.core.retrieval

import com.recall.app.core.model.MemoryVectorChunk
import com.recall.app.core.model.ModelProvenance
import com.recall.app.core.model.VectorIndexUpdater
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bridges ingestion/indexing workers in `:core:media` to the persistent vector engine managed by
 * `:core:retrieval`, ensuring the target model space is initialized before applying deltas or tombstones.
 */
@Singleton
class RetrievalVectorIndexUpdater @Inject constructor(private val vectorIndex: InMemoryVectorIndex) :
    VectorIndexUpdater {

    override suspend fun upsertMemoryVectors(
        provenance: ModelProvenance,
        memoryId: String,
        chunks: List<MemoryVectorChunk>,
    ) {
        vectorIndex.upsertChunks(provenance, memoryId, chunks)
    }

    override suspend fun deleteMemoryVectors(provenance: ModelProvenance, memoryIds: Set<String>) {
        vectorIndex.deleteChunks(provenance, memoryIds)
    }

    override suspend fun clearSpace(provenance: ModelProvenance) {
        if (!vectorIndex.isWarmedUp() || vectorIndex.activeSpaceKey() != provenance.spaceKey) {
            vectorIndex.warmup(provenance.modelId, provenance.modelVersion, provenance.dimension)
        }
        vectorIndex.clear()
    }
}
