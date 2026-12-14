package com.recall.app.core.model

/**
 * Unified modality classification across Recall 2.0 memory records while keeping full backward
 * compatibility with `v1.x` screenshot and photograph items.
 */
enum class MemoryType {
    SCREENSHOT,
    PHOTO,
    PDF,
    SCANNED_DOCUMENT,
    TEXT_NOTE,
    URL_BOOKMARK,
    STRUCTURED_RECORD,
    AUDIO_TRANSCRIPT,
    VIDEO_TRANSCRIPT,
}

/**
 * Explicit durable 9-stage ingestion state machine (`DISCOVERED -> GRAPH_UPDATED`).
 */
enum class IngestionStage(val orderIndex: Int) {
    DISCOVERED(0),
    AUTHORIZED(1),
    DECODED(2),
    OCR_DONE(3),
    ENTITIES_DONE(4),
    EMBEDDED(5),
    CLASSIFIED(6),
    PUBLISHED(7),
    GRAPH_UPDATED(8),
    ;

    fun isTerminal(): Boolean = this == GRAPH_UPDATED
}

enum class MemoryPermissionState {
    GRANTED_PERSISTED,
    GRANTED_SESSION,
    PRIVATE_OWNED,
    REVOKED,
    UNAVAILABLE,
}

enum class VectorNormalization {
    L2_UNIT,
    NONE,
}

/**
 * Explicit embedding space descriptor preventing cross-model vector comparisons.
 */
data class ModelProvenance(
    val modelId: String,
    val modelVersion: Int,
    val dimension: Int,
    val normalization: VectorNormalization = VectorNormalization.L2_UNIT,
) {
    val spaceKey: String
        get() = "${modelId}_v${modelVersion}_d${dimension}_${normalization.name.lowercase()}"
}

/**
 * Block- and page-level source provenance attached to every extracted artifact or citation.
 */
data class MemoryArtifactProvenance(
    val memoryId: String,
    val blockId: String? = null,
    val pageNumber: Int = 1,
    val bounds: NormalizedRect? = null,
)

/**
 * Backward-compatible unified domain representation for any Recall memory item.
 */
data class MemoryItem(
    val id: String,
    val memoryType: MemoryType,
    val sourceType: ScreenshotSourceType,
    val contentHash: String? = null,
    val sourceUri: String? = null,
    val thumbnailPath: String? = null,
    val capturedAtMs: Long,
    val contentDateMs: Long? = null,
    val importedAtMs: Long = capturedAtMs,
    val permissionState: MemoryPermissionState,
    val stage: IngestionStage,
    val indexingStatus: IndexingStatus,
    val isSensitive: Boolean = false,
    val isFavorite: Boolean = false,
    val isVaulted: Boolean = false,
    val isDemo: Boolean = false,
    val categories: List<SmartCategory> = emptyList(),
    val visualTags: List<String> = emptyList(),
    val dominantColors: List<String> = emptyList(),
    val modelProvenance: ModelProvenance? = null,
)

fun ScreenshotSummary.toMemoryItem(
    memoryType: MemoryType = MemoryType.SCREENSHOT,
    stage: IngestionStage = if (indexingStatus == IndexingStatus.INDEXED) {
        IngestionStage.GRAPH_UPDATED
    } else {
        IngestionStage.DISCOVERED
    },
    modelProvenance: ModelProvenance? = null,
): MemoryItem = MemoryItem(
    id = id,
    memoryType = memoryType,
    sourceType = if (isDemo) ScreenshotSourceType.DEMO else ScreenshotSourceType.MEDIASTORE,
    sourceUri = sourceUri,
    thumbnailPath = thumbnailPath,
    capturedAtMs = capturedAtMs,
    contentDateMs = contentDateMs,
    permissionState = when {
        isVaulted -> MemoryPermissionState.PRIVATE_OWNED
        mediaStatus == MediaStatus.AVAILABLE -> MemoryPermissionState.GRANTED_PERSISTED
        mediaStatus == MediaStatus.MEDIA_UNAVAILABLE -> MemoryPermissionState.REVOKED
        else -> MemoryPermissionState.UNAVAILABLE
    },
    stage = stage,
    indexingStatus = indexingStatus,
    isSensitive = isSensitive,
    isFavorite = isFavorite,
    isVaulted = isVaulted,
    isDemo = isDemo,
    categories = categories,
    visualTags = visualTags,
    dominantColors = dominantColors,
    modelProvenance = modelProvenance,
)

/**
 * Quantized vector payload emitted during indexing for incremental persistent vector index publication.
 */
data class MemoryVectorChunk(
    val memoryId: String,
    val chunkIndex: Int,
    val blockId: String?,
    val quantized: ByteArray,
    val scale: Float,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        val o = other as? MemoryVectorChunk ?: return false
        return memoryId == o.memoryId &&
            chunkIndex == o.chunkIndex &&
            blockId == o.blockId &&
            scale == o.scale &&
            quantized.contentEquals(o.quantized)
    }

    override fun hashCode(): Int = 31 * memoryId.hashCode() + chunkIndex
}

/**
 * Incremental bridge allowing media/ingestion workers to publish or delete vectors in the active
 * persistent index engine without depending directly on `:core:retrieval`.
 */
interface VectorIndexUpdater {
    suspend fun upsertMemoryVectors(provenance: ModelProvenance, memoryId: String, chunks: List<MemoryVectorChunk>) =
        Unit

    suspend fun deleteMemoryVectors(provenance: ModelProvenance, memoryIds: Set<String>) = Unit

    suspend fun clearSpace(provenance: ModelProvenance) = Unit
}
