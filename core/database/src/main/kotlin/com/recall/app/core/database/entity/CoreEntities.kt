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
)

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
)

@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "screenshot_fts")
data class ScreenshotFtsEntity(
    @ColumnInfo(name = "screenshot_id") val screenshotId: String,
    @ColumnInfo(name = "normalized_text") val normalizedText: String,
    @ColumnInfo(name = "entity_tokens") val entityTokens: String,
    @ColumnInfo(name = "collection_labels") val collectionLabels: String,
)
