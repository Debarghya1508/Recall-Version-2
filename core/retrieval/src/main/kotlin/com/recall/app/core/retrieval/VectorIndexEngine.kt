package com.recall.app.core.retrieval

import com.recall.app.core.model.ModelProvenance

/**
 * Quantized Int8 vector record bound to a specific memory block/chunk.
 */
data class VectorRecord(
    val memoryId: String,
    val chunkIndex: Int,
    val blockId: String?,
    val quantized: ByteArray,
    val scale: Float,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        val o = other as? VectorRecord ?: return false
        return memoryId == o.memoryId &&
            chunkIndex == o.chunkIndex &&
            blockId == o.blockId &&
            scale == o.scale &&
            quantized.contentEquals(o.quantized)
    }

    override fun hashCode(): Int {
        var result = memoryId.hashCode()
        result = 31 * result + chunkIndex
        result = 31 * result + quantized.contentHashCode()
        return result
    }
}

/**
 * Persistent index generation metadata committed atomically per model space.
 */
data class IndexGenerationManifest(
    val generation: Long,
    val spaceKey: String,
    val activeCount: Int,
    val tombstoneCount: Int,
    val binaryBytes: Long,
    val crc32: Long,
    val createdAtMs: Long,
    val verified: Boolean,
)

data class IndexIntegrityReport(
    val valid: Boolean,
    val activeGeneration: Long?,
    val recordCount: Int,
    val rolledBackFromCorrupt: Boolean = false,
    val rebuiltFromOracle: Boolean = false,
    val reason: String? = null,
)

/**
 * Pluggable persistent vector index contract supporting isolated model spaces,
 * atomic generation switching, tombstones, compaction, integrity checks, and rollback.
 */
interface VectorIndexEngine {
    suspend fun loadOrCreate(
        space: ModelProvenance,
        oracleLoader: suspend () -> List<VectorRecord>,
    ): IndexIntegrityReport

    suspend fun upsertBatch(space: ModelProvenance, memoryId: String, records: List<VectorRecord>)

    suspend fun markDeleted(space: ModelProvenance, memoryIds: Set<String>)

    suspend fun searchTopK(
        space: ModelProvenance,
        queryNormalized: FloatArray,
        allowedMemoryIds: Set<String>? = null,
        topK: Int = 200,
        minScore: Float = 0.20f,
    ): List<InMemoryVectorIndex.VectorHit>

    suspend fun compactAndPublishGeneration(space: ModelProvenance): IndexGenerationManifest

    suspend fun validateIntegrity(space: ModelProvenance): IndexIntegrityReport

    suspend fun rollbackToPreviousVerified(space: ModelProvenance): Boolean

    suspend fun activeCount(space: ModelProvenance): Int

    suspend fun currentManifest(space: ModelProvenance): IndexGenerationManifest?

    suspend fun clearSpace(space: ModelProvenance)
}
