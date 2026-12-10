package com.recall.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "embeddings",
    foreignKeys = [
        ForeignKey(
            entity = ScreenshotEntity::class,
            parentColumns = ["id"],
            childColumns = ["screenshot_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["screenshot_id"], name = "idx_embeddings_screenshot"),
        Index(value = ["model_version"], name = "idx_embeddings_model_ver"),
    ],
)
data class EmbeddingEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "screenshot_id") val screenshotId: String,
    @ColumnInfo(name = "chunk_index") val chunkIndex: Int,
    @ColumnInfo(name = "block_id") val blockId: String?,
    @ColumnInfo(name = "model_id") val modelId: String,
    @ColumnInfo(name = "model_version") val modelVersion: Int,
    @ColumnInfo(name = "dimension") val dimension: Int,
    @ColumnInfo(name = "quantization") val quantization: String,
    @ColumnInfo(name = "scale") val scale: Float,
    @ColumnInfo(name = "vector_blob", typeAffinity = ColumnInfo.BLOB) val vectorBlob: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EmbeddingEntity) return false
        return id == other.id &&
            screenshotId == other.screenshotId &&
            chunkIndex == other.chunkIndex &&
            modelId == other.modelId &&
            modelVersion == other.modelVersion &&
            vectorBlob.contentEquals(other.vectorBlob)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + screenshotId.hashCode()
        result = 31 * result + chunkIndex
        result = 31 * result + vectorBlob.contentHashCode()
        return result
    }
}

@Entity(
    tableName = "extracted_entities",
    foreignKeys = [
        ForeignKey(
            entity = ScreenshotEntity::class,
            parentColumns = ["id"],
            childColumns = ["screenshot_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["screenshot_id"], name = "idx_entities_screenshot"),
        Index(value = ["entity_type"], name = "idx_entities_type"),
        Index(value = ["normalized_value"], name = "idx_entities_norm_value"),
    ],
)
data class ExtractedEntityRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "screenshot_id") val screenshotId: String,
    @ColumnInfo(name = "block_id") val blockId: String?,
    @ColumnInfo(name = "entity_type") val entityType: String,
    @ColumnInfo(name = "raw_value") val rawValue: String,
    @ColumnInfo(name = "normalized_value") val normalizedValue: String,
    @ColumnInfo(name = "numeric_value") val numericValue: Double?,
    @ColumnInfo(name = "currency") val currency: String?,
    @ColumnInfo(name = "epoch_ms") val epochMs: Long?,
    @ColumnInfo(name = "confidence") val confidence: String,
    @ColumnInfo(name = "left_norm") val leftNorm: Float?,
    @ColumnInfo(name = "top_norm") val topNorm: Float?,
    @ColumnInfo(name = "right_norm") val rightNorm: Float?,
    @ColumnInfo(name = "bottom_norm") val bottomNorm: Float?,
)

@Entity(tableName = "collections")
data class CollectionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "is_system") val isSystem: Boolean,
    @ColumnInfo(name = "is_sensitive_masked") val isSensitiveMasked: Boolean,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
)

@Entity(
    tableName = "screenshot_categories",
    primaryKeys = ["screenshot_id", "collection_id"],
    foreignKeys = [
        ForeignKey(
            entity = ScreenshotEntity::class,
            parentColumns = ["id"],
            childColumns = ["screenshot_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = CollectionEntity::class,
            parentColumns = ["id"],
            childColumns = ["collection_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["collection_id"], name = "idx_sc_cat_collection")],
)
data class ScreenshotCategoryCrossRef(
    @ColumnInfo(name = "screenshot_id") val screenshotId: String,
    @ColumnInfo(name = "collection_id") val collectionId: String,
    @ColumnInfo(name = "confidence") val confidence: Float,
    @ColumnInfo(name = "is_user_locked") val isUserLocked: Boolean = false,
)

@Entity(
    tableName = "reminder_suggestions",
    foreignKeys = [
        ForeignKey(
            entity = ScreenshotEntity::class,
            parentColumns = ["id"],
            childColumns = ["screenshot_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["screenshot_id"], name = "idx_rem_sug_screenshot")],
)
data class ReminderSuggestionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "screenshot_id") val screenshotId: String,
    @ColumnInfo(name = "entity_id") val entityId: String?,
    @ColumnInfo(name = "suggested_title") val suggestedTitle: String,
    @ColumnInfo(name = "trigger_at_ms") val triggerAtMs: Long,
    @ColumnInfo(name = "status") val status: String,
)

@Entity(
    tableName = "reminders",
    foreignKeys = [
        ForeignKey(
            entity = ScreenshotEntity::class,
            parentColumns = ["id"],
            childColumns = ["screenshot_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["screenshot_id"], name = "idx_reminders_screenshot"),
        Index(value = ["trigger_at_ms"], name = "idx_reminders_trigger"),
    ],
)
data class ReminderEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "screenshot_id") val screenshotId: String?,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "notes") val notes: String?,
    @ColumnInfo(name = "trigger_at_ms") val triggerAtMs: Long,
    @ColumnInfo(name = "timezone_id") val timezoneId: String,
    @ColumnInfo(name = "is_exact_requested") val isExactRequested: Boolean,
    @ColumnInfo(name = "status") val status: String,
    @ColumnInfo(name = "notification_id") val notificationId: Int,
)

@Entity(tableName = "memory_clusters")
data class MemoryClusterEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "cluster_type") val clusterType: String,
    @ColumnInfo(name = "status") val status: String,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    @ColumnInfo(name = "confidence") val confidence: Float,
)

@Entity(
    tableName = "memory_cluster_members",
    primaryKeys = ["cluster_id", "screenshot_id"],
    foreignKeys = [
        ForeignKey(
            entity = MemoryClusterEntity::class,
            parentColumns = ["id"],
            childColumns = ["cluster_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ScreenshotEntity::class,
            parentColumns = ["id"],
            childColumns = ["screenshot_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["screenshot_id"], name = "idx_mcm_screenshot")],
)
data class MemoryClusterMemberCrossRef(
    @ColumnInfo(name = "cluster_id") val clusterId: String,
    @ColumnInfo(name = "screenshot_id") val screenshotId: String,
)

@Entity(
    tableName = "rejected_memory_pairs",
    primaryKeys = ["screenshot_a_id", "screenshot_b_id"],
)
data class RejectedMemoryPairEntity(
    @ColumnInfo(name = "screenshot_a_id") val screenshotAId: String,
    @ColumnInfo(name = "screenshot_b_id") val screenshotBId: String,
)

@Entity(tableName = "duplicate_groups")
data class DuplicateGroupEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "group_type") val groupType: String,
    @ColumnInfo(name = "dismissed") val dismissed: Boolean = false,
)

@Entity(
    tableName = "duplicate_group_members",
    primaryKeys = ["group_id", "screenshot_id"],
    foreignKeys = [
        ForeignKey(
            entity = DuplicateGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["group_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ScreenshotEntity::class,
            parentColumns = ["id"],
            childColumns = ["screenshot_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["screenshot_id"], name = "idx_dgm_screenshot")],
)
data class DuplicateGroupMemberCrossRef(
    @ColumnInfo(name = "group_id") val groupId: String,
    @ColumnInfo(name = "screenshot_id") val screenshotId: String,
    @ColumnInfo(name = "is_recommended_keep") val isRecommendedKeep: Boolean,
    @ColumnInfo(name = "similarity_score") val similarityScore: Float,
)

@Entity(
    tableName = "search_history",
    indices = [Index(value = ["query_text"], unique = true, name = "idx_search_history_query")],
)
data class SearchHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "query_text") val queryText: String,
    @ColumnInfo(name = "last_searched_ms") val lastSearchedMs: Long,
)
