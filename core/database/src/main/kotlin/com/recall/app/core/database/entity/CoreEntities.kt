package com.recall.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "screenshots",
    indices = [
        Index(value = ["sha256"], unique = true, name = "idx_screenshots_sha256"),
        Index(value = ["indexing_status"], name = "idx_screenshots_status"),
        Index(value = ["captured_at_ms"], name = "idx_screenshots_captured"),
        Index(value = ["content_date_ms"], name = "idx_screenshots_content_date"),
        Index(value = ["dhash"], name = "idx_screenshots_dhash"),
        Index(value = ["is_sensitive"], name = "idx_screenshots_sensitive"),
    ],
)
data class ScreenshotEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "sha256") val sha256: String,
    @ColumnInfo(name = "source_type") val sourceType: String,
    @ColumnInfo(name = "source_uri") val sourceUri: String?,
    @ColumnInfo(name = "private_media_path") val privateMediaPath: String?,
    @ColumnInfo(name = "thumbnail_path") val thumbnailPath: String?,
    @ColumnInfo(name = "media_status") val mediaStatus: String,
    @ColumnInfo(name = "indexing_status") val indexingStatus: String,
    @ColumnInfo(name = "failure_reason") val failureReason: String?,
    @ColumnInfo(name = "width") val width: Int,
    @ColumnInfo(name = "height") val height: Int,
    @ColumnInfo(name = "file_size_bytes") val fileSizeBytes: Long,
    @ColumnInfo(name = "captured_at_ms") val capturedAtMs: Long,
    @ColumnInfo(name = "content_date_ms") val contentDateMs: Long?,
    @ColumnInfo(name = "imported_at_ms") val importedAtMs: Long,
    @ColumnInfo(name = "dhash") val dhash: Long?,
    @ColumnInfo(name = "phash") val phash: Long?,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean = false,
    @ColumnInfo(name = "is_sensitive") val isSensitive: Boolean = false,
    @ColumnInfo(name = "is_demo") val isDemo: Boolean = false,
    @ColumnInfo(name = "ocr_version") val ocrVersion: Int = 0,
    @ColumnInfo(name = "embedding_model_version") val embeddingModelVersion: Int = 0,
    @ColumnInfo(name = "visual_tags", defaultValue = "") val visualTags: String = "",
    @ColumnInfo(name = "dominant_colors", defaultValue = "") val dominantColors: String = "",
    @ColumnInfo(name = "color_signature", typeAffinity = ColumnInfo.BLOB) val colorSignature: ByteArray? = null,
    @ColumnInfo(name = "is_vaulted", defaultValue = "0") val isVaulted: Boolean = false,
    @ColumnInfo(name = "vault_encrypted_path") val vaultEncryptedPath: String? = null,
    @ColumnInfo(name = "memory_type", defaultValue = "SCREENSHOT") val memoryType: String = "SCREENSHOT",
    @ColumnInfo(name = "pipeline_stage", defaultValue = "DISCOVERED") val pipelineStage: String = "DISCOVERED",
    @ColumnInfo(name = "operation_id") val operationId: String? = null,
    @ColumnInfo(name = "retry_count", defaultValue = "0") val retryCount: Int = 0,
    @ColumnInfo(name = "stage_updated_at_ms", defaultValue = "0") val stageUpdatedAtMs: Long = 0L,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        val o = other as? ScreenshotEntity ?: return false
        return matchesPrimaryFields(o) && matchesVisualAndVaultFields(o)
    }

    private fun matchesPrimaryFields(o: ScreenshotEntity): Boolean = listOf(
        id, sha256, sourceType, sourceUri, privateMediaPath, thumbnailPath, mediaStatus,
        indexingStatus, failureReason, width, height, fileSizeBytes, capturedAtMs, contentDateMs,
        importedAtMs, dhash, phash, isFavorite, isSensitive, isDemo, ocrVersion, embeddingModelVersion,
    ) == listOf(
        o.id, o.sha256, o.sourceType, o.sourceUri, o.privateMediaPath, o.thumbnailPath, o.mediaStatus,
        o.indexingStatus, o.failureReason, o.width, o.height, o.fileSizeBytes, o.capturedAtMs, o.contentDateMs,
        o.importedAtMs, o.dhash, o.phash, o.isFavorite, o.isSensitive, o.isDemo, o.ocrVersion, o.embeddingModelVersion,
    )

    private fun matchesVisualAndVaultFields(o: ScreenshotEntity): Boolean {
        val metaMatches = visualTags == o.visualTags &&
            dominantColors == o.dominantColors &&
            isVaulted == o.isVaulted &&
            vaultEncryptedPath == o.vaultEncryptedPath &&
            memoryType == o.memoryType &&
            pipelineStage == o.pipelineStage &&
            operationId == o.operationId &&
            retryCount == o.retryCount &&
            stageUpdatedAtMs == o.stageUpdatedAtMs
        val sigMatches = colorSignature?.let { cur -> o.colorSignature?.contentEquals(cur) ?: false }
            ?: (o.colorSignature == null)
        return metaMatches && sigMatches
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + sha256.hashCode()
        result = 31 * result + isVaulted.hashCode()
        result = 31 * result + (colorSignature?.contentHashCode() ?: 0)
        return result
    }
}

@Entity(
    tableName = "ocr_documents",
    foreignKeys = [
        ForeignKey(
            entity = ScreenshotEntity::class,
            parentColumns = ["id"],
            childColumns = ["screenshot_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class OcrDocumentEntity(
    @PrimaryKey @ColumnInfo(name = "screenshot_id") val screenshotId: String,
    @ColumnInfo(name = "raw_text") val rawText: String,
    @ColumnInfo(name = "normalized_text") val normalizedText: String,
    @ColumnInfo(name = "detected_scripts") val detectedScripts: String,
    @ColumnInfo(name = "word_count") val wordCount: Int,
    @ColumnInfo(name = "ocr_engine_version") val ocrEngineVersion: Int,
    @ColumnInfo(name = "processed_at_ms") val processedAtMs: Long,
    @ColumnInfo(name = "layout_type", defaultValue = "UNKNOWN") val layoutType: String = "UNKNOWN",
)

@Entity(
    tableName = "ocr_blocks",
    foreignKeys = [
        ForeignKey(
            entity = ScreenshotEntity::class,
            parentColumns = ["id"],
            childColumns = ["screenshot_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["screenshot_id"], name = "idx_ocr_blocks_screenshot")],
)
data class OcrBlockEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "screenshot_id") val screenshotId: String,
    @ColumnInfo(name = "block_index") val blockIndex: Int,
    @ColumnInfo(name = "text") val text: String,
    @ColumnInfo(name = "left_norm") val leftNorm: Float,
    @ColumnInfo(name = "top_norm") val topNorm: Float,
    @ColumnInfo(name = "right_norm") val rightNorm: Float,
    @ColumnInfo(name = "bottom_norm") val bottomNorm: Float,
    @ColumnInfo(name = "script") val script: String,
    @ColumnInfo(name = "lines_json") val linesJson: String?,
    @ColumnInfo(name = "page_number", defaultValue = "1") val pageNumber: Int = 1,
    @ColumnInfo(name = "reading_order", defaultValue = "0") val readingOrder: Int = 0,
    @ColumnInfo(name = "region_role", defaultValue = "UNKNOWN") val regionRole: String = "UNKNOWN",
)

@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "screenshot_fts")
data class ScreenshotFtsEntity(
    @ColumnInfo(name = "screenshot_id") val screenshotId: String,
    @ColumnInfo(name = "normalized_text") val normalizedText: String,
    @ColumnInfo(name = "entity_tokens") val entityTokens: String,
    @ColumnInfo(name = "collection_labels") val collectionLabels: String,
    @ColumnInfo(name = "visual_tokens") val visualTokens: String = "",
)
