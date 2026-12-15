package com.recall.app.core.model

import kotlinx.serialization.Serializable

enum class ScreenshotSourceType {
    PHOTO_PICKER,
    SHARE_INTENT,
    MEDIASTORE,
    DEMO,
}

enum class MediaStatus {
    AVAILABLE,
    MEDIA_UNAVAILABLE,
    CORRUPT,
}

enum class IndexingStatus {
    QUEUED,
    PROCESSING,
    INDEXED,
    FAILED_CORRUPT,
    FAILED_MODEL,
}

enum class OcrScript {
    LATIN,
    DEVANAGARI,
    BENGALI,
    OTHER_UNSUPPORTED,
}

@Serializable
data class NormalizedRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init {
        require(left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f) {
            "NormalizedRect coordinates must be in [0, 1]"
        }
        require(left <= right && top <= bottom) {
            "NormalizedRect must have left <= right and top <= bottom"
        }
    }
}

data class OcrBlock(
    val id: String,
    val screenshotId: String,
    val blockIndex: Int,
    val text: String,
    val bounds: NormalizedRect,
    val script: OcrScript,
    val pageNumber: Int = 1,
    val readingOrder: Int = blockIndex,
    val regionRole: BlockRegionRole = BlockRegionRole.UNKNOWN,
)

data class OcrDocument(
    val screenshotId: String,
    val rawText: String,
    val normalizedText: String,
    val detectedScripts: Set<OcrScript>,
    val blocks: List<OcrBlock>,
    val engineVersion: Int,
    val processedAtMs: Long,
    val layoutType: DocumentLayoutType = DocumentLayoutType.UNKNOWN,
)
