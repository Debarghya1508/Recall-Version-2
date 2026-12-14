package com.recall.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.recall.app.core.database.entity.CollectionEntity
import com.recall.app.core.database.entity.DuplicateGroupEntity
import com.recall.app.core.database.entity.DuplicateGroupMemberCrossRef
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.database.entity.MemoryClusterEntity
import com.recall.app.core.database.entity.MemoryClusterMemberCrossRef
import com.recall.app.core.database.entity.RejectedMemoryPairEntity
import com.recall.app.core.database.entity.ReminderEntity
import com.recall.app.core.database.entity.ReminderSuggestionEntity
import com.recall.app.core.database.entity.ScreenshotCategoryCrossRef
import com.recall.app.core.database.entity.ScreenshotEntity
import com.recall.app.core.database.entity.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow

data class SearchCandidateRow(
    val id: String,
    val thumbnailPath: String?,
    val sourceUri: String?,
    val mediaStatus: String,
    val indexingStatus: String,
    val capturedAtMs: Long,
    val contentDateMs: Long?,
    val isFavorite: Boolean,
    val isSensitive: Boolean,
    val isDemo: Boolean,
    val normalizedText: String,
    val visualTags: String = "",
    val dominantColors: String = "",
    val isVaulted: Boolean = false,
)

data class VisualSignatureRow(
    val id: String,
    val thumbnailPath: String?,
    val sourceUri: String?,
    val mediaStatus: String,
    val indexingStatus: String,
    val capturedAtMs: Long,
    val contentDateMs: Long?,
    val isFavorite: Boolean,
    val isSensitive: Boolean,
    val isDemo: Boolean,
    val visualTags: String,
    val dominantColors: String,
    val colorSignature: ByteArray?,
    val dhash: Long?,
    val phash: Long?,
    val isVaulted: Boolean,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VisualSignatureRow) return false
        return id == other.id &&
            visualTags == other.visualTags &&
            dominantColors == other.dominantColors &&
            isVaulted == other.isVaulted &&
            (
                (colorSignature == null && other.colorSignature == null) ||
                    (
                        colorSignature != null &&
                            other.colorSignature != null &&
                            colorSignature.contentEquals(other.colorSignature)
                        )
                )
    }

    override fun hashCode(): Int = id.hashCode() * 31 + (colorSignature?.contentHashCode() ?: 0)
}

data class SpendEntityRow(
    val screenshotId: String,
    val rawValue: String,
    val normalizedValue: String,
    val numericValue: Double,
    val currency: String?,
    val epochMs: Long?,
    val capturedAtMs: Long,
    val contentDateMs: Long?,
    val categoryName: String?,
)

data class SearchBlockRow(val id: String, val screenshotId: String, val blockIndex: Int, val text: String)

data class ScreenshotCategoryRefRow(val screenshotId: String, val collectionId: String)

data class CollectionCountRow(
    val id: String,
    val name: String,
    val isSystem: Boolean,
    val isSensitiveMasked: Boolean,
    val itemCount: Int,
)

data class ScreenshotHashRow(val id: String, val sha256: String)

data class MemoryNodeRow(
    val id: String,
    val thumbnailPath: String?,
    val sourceUri: String?,
    val capturedAtMs: Long,
    val contentDateMs: Long?,
    val isSensitive: Boolean,
)

data class ScreenshotThumbRow(val id: String, val thumbnailPath: String?)

data class CleanupScreenshotRow(
    val id: String,
    val sha256: String,
    val thumbnailPath: String?,
    val sourceUri: String?,
    val privateMediaPath: String?,
    val mediaStatus: String,
    val indexingStatus: String,
    val capturedAtMs: Long,
    val contentDateMs: Long?,
    val dhash: Long?,
    val phash: Long?,
    val width: Int,
    val height: Int,
    val fileSizeBytes: Long,
    val isFavorite: Boolean,
    val isSensitive: Boolean,
    val isDemo: Boolean,
    val colorSignature: ByteArray? = null,
    val isVaulted: Boolean = false,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CleanupScreenshotRow) return false
        return id == other.id &&
            sha256 == other.sha256 &&
            mediaStatus == other.mediaStatus &&
            dhash == other.dhash &&
            phash == other.phash &&
            isFavorite == other.isFavorite &&
            isSensitive == other.isSensitive &&
            isVaulted == other.isVaulted &&
            (colorSignature?.contentEquals(other.colorSignature ?: byteArrayOf()) ?: (other.colorSignature == null))
    }

    override fun hashCode(): Int = id.hashCode() * 31 + sha256.hashCode()
}

data class CleanupHashSourceRow(
    val id: String,
    val privateMediaPath: String?,
    val sourceUri: String?,
    val thumbnailPath: String? = null,
)

data class MediaStoreUriRow(val id: String, val sourceUri: String, val mediaStatus: String)

data class IndexDiagnosticsRow(
    val indexedCount: Int,
    val vaultedCount: Int,
    val embeddingCount: Int,
    val unavailableCount: Int,
    val indexedMediaBytes: Long,
)

data class HomeMetricsRow(
    val totalCount: Int,
    val readyCount: Int,
    val vaultedCount: Int,
    val favoritesCount: Int,
    val recentCount: Int,
)

data class IncompleteJobRow(val id: String, val indexingStatus: String, val failureReason: String?)

data class ScreenshotSummaryRow(
    val id: String,
    val thumbnailPath: String?,
    val sourceUri: String?,
    val mediaStatus: String,
    val indexingStatus: String,
    val capturedAtMs: Long,
    val contentDateMs: Long?,
    val isFavorite: Boolean,
    val isSensitive: Boolean,
    val isDemo: Boolean,
    val visualTags: String,
    val dominantColors: String,
    val isVaulted: Boolean,
)

@Dao
interface CollectionDao {
    @Query(
        """
        SELECT c.id AS id, c.name AS name, c.is_system AS isSystem,
               c.is_sensitive_masked AS isSensitiveMasked,
               COUNT(sc.screenshot_id) AS itemCount
        FROM collections c
        LEFT JOIN screenshot_categories sc ON c.id = sc.collection_id
        GROUP BY c.id
        ORDER BY c.sort_order ASC, c.name ASC
        """,
    )
    fun observeCollectionsWithCounts(): Flow<List<CollectionCountRow>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDefaultCollections(collections: List<CollectionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCollection(collection: CollectionEntity)

    @Query("SELECT COUNT(*) FROM screenshots WHERE is_favorite = 1")
    fun observeFavoritesCount(): Flow<Int>

    @Query("SELECT * FROM collections WHERE id = :collectionId LIMIT 1")
    fun observeCollection(collectionId: String): Flow<CollectionEntity?>

    @Query("SELECT * FROM collections WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun findCollectionByName(name: String): CollectionEntity?

    @Query("SELECT name FROM collections WHERE id IN (:ids)")
    suspend fun findCollectionNamesByIds(ids: List<String>): List<String>

    @Query(
        """
        SELECT s.* FROM screenshots s
        INNER JOIN screenshot_categories sc ON sc.screenshot_id = s.id
        WHERE sc.collection_id = :collectionId
        ORDER BY s.captured_at_ms DESC
        LIMIT 400
        """,
    )
    fun observeScreenshotsInCollection(collectionId: String): Flow<List<ScreenshotEntity>>

    @Query("SELECT * FROM screenshots WHERE is_favorite = 1 ORDER BY captured_at_ms DESC LIMIT 400")
    fun observeFavoriteScreenshots(): Flow<List<ScreenshotEntity>>

    @Query("SELECT collection_id FROM screenshot_categories WHERE screenshot_id = :screenshotId")
    fun observeCategoryIdsForScreenshot(screenshotId: String): Flow<List<String>>

    @Query("SELECT collection_id FROM screenshot_categories WHERE screenshot_id = :screenshotId")
    suspend fun findCategoryIdsForScreenshot(screenshotId: String): List<String>

    @Query(
        "SELECT collection_id FROM screenshot_categories " +
            "WHERE screenshot_id = :screenshotId AND is_user_locked = 1",
    )
    suspend fun findLockedCategoryIds(screenshotId: String): List<String>

    @Query(
        """
        SELECT s.id FROM screenshots s
        LEFT JOIN screenshot_categories sc ON s.id = sc.screenshot_id
        WHERE s.indexing_status = 'INDEXED' AND sc.screenshot_id IS NULL
        """,
    )
    suspend fun findIndexedIdsWithoutCategories(): List<String>

    @Query(
        "UPDATE screenshots SET is_favorite = CASE WHEN is_favorite = 1 THEN 0 ELSE 1 END WHERE id = :screenshotId",
    )
    suspend fun toggleFavoriteFlag(screenshotId: String)

    @Query("UPDATE screenshots SET is_sensitive = :isSensitive WHERE id = :screenshotId")
    suspend fun updateSensitiveFlag(screenshotId: String, isSensitive: Boolean)

    @Query("DELETE FROM screenshot_categories WHERE screenshot_id = :screenshotId")
    suspend fun deleteAllCategoriesForScreenshot(screenshotId: String)

    @Query(
        "DELETE FROM screenshot_categories WHERE screenshot_id = :screenshotId AND is_user_locked = 0",
    )
    suspend fun deleteUnlockedCategoriesForScreenshot(screenshotId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategoryCrossRefs(refs: List<ScreenshotCategoryCrossRef>)

    @Query("DELETE FROM collections WHERE id = :collectionId AND is_system = 0")
    suspend fun deleteCustomCollection(collectionId: String): Int

    @Query("UPDATE screenshot_fts SET collection_labels = :labels WHERE screenshot_id = :screenshotId")
    suspend fun updateFtsCollectionLabels(screenshotId: String, labels: String)

    @Transaction
    suspend fun setManualCategories(
        screenshotId: String,
        refs: List<ScreenshotCategoryCrossRef>,
        isSensitive: Boolean,
        labels: String,
    ) {
        deleteAllCategoriesForScreenshot(screenshotId)
        if (refs.isNotEmpty()) insertCategoryCrossRefs(refs)
        updateSensitiveFlag(screenshotId, isSensitive)
        updateFtsCollectionLabels(screenshotId, labels)
    }

    @Transaction
    suspend fun applyAutoCategoriesIfUnlocked(
        screenshotId: String,
        refs: List<ScreenshotCategoryCrossRef>,
        isSensitive: Boolean,
        labels: String,
    ) {
        if (findLockedCategoryIds(screenshotId).isNotEmpty()) return
        deleteUnlockedCategoriesForScreenshot(screenshotId)
        if (refs.isNotEmpty()) insertCategoryCrossRefs(refs)
        updateSensitiveFlag(screenshotId, isSensitive)
        updateFtsCollectionLabels(screenshotId, labels)
    }
}

@Dao
interface SearchDao {
    @Query(
        """
        SELECT fts.screenshot_id FROM screenshot_fts fts
        INNER JOIN screenshots s ON s.id = fts.screenshot_id
        WHERE screenshot_fts MATCH :ftsQuery
          AND (:includeSensitive = 1 OR s.is_sensitive = 0)
          AND s.indexing_status = 'INDEXED'
        LIMIT :limit
        """,
    )
    suspend fun searchFtsIds(ftsQuery: String, includeSensitive: Boolean, limit: Int): List<String>

    @Query(
        """
        SELECT e.* FROM embeddings e
        INNER JOIN screenshots s ON s.id = e.screenshot_id
        WHERE s.indexing_status = 'INDEXED'
        ORDER BY e.screenshot_id ASC, e.chunk_index ASC
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun loadIndexedEmbeddingsPage(limit: Int, offset: Int): List<EmbeddingEntity>

    @Query(
        """
        SELECT e.* FROM embeddings e
        INNER JOIN screenshots s ON s.id = e.screenshot_id
        WHERE s.indexing_status = 'INDEXED'
        LIMIT 2500
        """,
    )
    suspend fun loadAllIndexedEmbeddings(): List<EmbeddingEntity>

    @Query(
        """
        SELECT ee.* FROM extracted_entities ee
        INNER JOIN screenshots s ON s.id = ee.screenshot_id
        WHERE ee.normalized_value = :normalizedValue
          AND (:includeSensitive = 1 OR s.is_sensitive = 0)
          AND s.indexing_status = 'INDEXED'
        """,
    )
    suspend fun findExactEntities(normalizedValue: String, includeSensitive: Boolean): List<ExtractedEntityRow>

    @Query("SELECT * FROM search_history ORDER BY last_searched_ms DESC LIMIT 20")
    fun observeSearchHistory(): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchHistory(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()

    @Query("SELECT COUNT(*) FROM screenshots WHERE indexing_status = 'INDEXED'")
    suspend fun countTotalIndexed(): Int

    @Query(
        """
        SELECT COUNT(*) FROM embeddings e
        INNER JOIN screenshots s ON s.id = e.screenshot_id
        WHERE s.indexing_status = 'INDEXED'
        """,
    )
    suspend fun countIndexedEmbeddings(): Int

    @Query(
        "SELECT COUNT(*) FROM screenshots " +
            "WHERE indexing_status = 'INDEXED' AND (:includeSensitive = 1 OR is_sensitive = 0)",
    )
    suspend fun countVisibleIndexed(includeSensitive: Boolean): Int

    @Query(
        """
        SELECT id FROM screenshots
        WHERE indexing_status = 'INDEXED'
          AND (:includeSensitive = 1 OR is_sensitive = 0)
          AND (
              (captured_at_ms BETWEEN :startMs AND :endMs)
              OR (content_date_ms IS NOT NULL AND content_date_ms BETWEEN :startMs AND :endMs)
          )
        ORDER BY captured_at_ms DESC
        LIMIT :limit
        """,
    )
    suspend fun findIdsByDateWindow(startMs: Long, endMs: Long, includeSensitive: Boolean, limit: Int): List<String>

    @Query(
        """
        SELECT DISTINCT sc.screenshot_id FROM screenshot_categories sc
        INNER JOIN screenshots s ON s.id = sc.screenshot_id
        WHERE s.indexing_status = 'INDEXED'
          AND (:includeSensitive = 1 OR s.is_sensitive = 0)
          AND sc.collection_id IN (:collectionIds)
        LIMIT :limit
        """,
    )
    suspend fun findIdsByCollectionIds(
        collectionIds: List<String>,
        includeSensitive: Boolean,
        limit: Int,
    ): List<String>

    @Query(
        """
        SELECT id FROM screenshots
        WHERE indexing_status = 'INDEXED'
          AND (:includeSensitive = 1 OR is_sensitive = 0)
        ORDER BY captured_at_ms DESC
        LIMIT :limit
        """,
    )
    suspend fun findRecentIndexedIds(includeSensitive: Boolean, limit: Int): List<String>

    @Query(
        """
        SELECT s.id AS id,
               s.thumbnail_path AS thumbnailPath,
               s.source_uri AS sourceUri,
               s.media_status AS mediaStatus,
               s.indexing_status AS indexingStatus,
               s.captured_at_ms AS capturedAtMs,
               s.content_date_ms AS contentDateMs,
               s.is_favorite AS isFavorite,
               s.is_sensitive AS isSensitive,
               s.is_demo AS isDemo,
               COALESCE(od.normalized_text, '') AS normalizedText,
               s.visual_tags AS visualTags,
               s.dominant_colors AS dominantColors,
               s.is_vaulted AS isVaulted
        FROM screenshots s
        LEFT JOIN ocr_documents od ON od.screenshot_id = s.id
        WHERE s.id IN (:ids)
          AND s.indexing_status = 'INDEXED'
          AND (:includeSensitive = 1 OR s.is_sensitive = 0)
        """,
    )
    suspend fun loadSearchCandidates(ids: List<String>, includeSensitive: Boolean): List<SearchCandidateRow>

    @Query(
        """
        SELECT id AS id,
               screenshot_id AS screenshotId,
               block_index AS blockIndex,
               text AS text
        FROM ocr_blocks
        WHERE screenshot_id IN (:ids) AND block_index <= 2
        ORDER BY block_index ASC
        """,
    )
    suspend fun loadTopBlocksForScreenshots(ids: List<String>): List<SearchBlockRow>

    @Query(
        """
        SELECT id AS id,
               screenshot_id AS screenshotId,
               block_index AS blockIndex,
               text AS text
        FROM ocr_blocks
        WHERE screenshot_id IN (:ids)
        ORDER BY block_index ASC
        """,
    )
    suspend fun loadAllBlocksForScreenshots(ids: List<String>): List<SearchBlockRow>

    @Query("SELECT id AS id, sha256 AS sha256 FROM screenshots WHERE id IN (:ids)")
    suspend fun findSha256ForScreenshots(ids: List<String>): List<ScreenshotHashRow>

    @Query("SELECT * FROM extracted_entities WHERE screenshot_id IN (:ids)")
    suspend fun loadEntitiesForScreenshots(ids: List<String>): List<ExtractedEntityRow>

    @Query(
        """
        SELECT screenshot_id AS screenshotId,
               collection_id AS collectionId
        FROM screenshot_categories
        WHERE screenshot_id IN (:ids)
        """,
    )
    suspend fun loadCategoryRefsForScreenshots(ids: List<String>): List<ScreenshotCategoryRefRow>

    @Query(
        """
        SELECT s.id FROM screenshots s
        LEFT JOIN extracted_entities ee ON s.id = ee.screenshot_id
        INNER JOIN ocr_documents od ON od.screenshot_id = s.id
        WHERE s.indexing_status = 'INDEXED'
          AND ee.screenshot_id IS NULL
          AND od.word_count >= 2
        """,
    )
    suspend fun findIndexedIdsWithoutEntities(): List<String>

    @Query("DELETE FROM extracted_entities WHERE screenshot_id = :screenshotId")
    suspend fun deleteEntitiesForScreenshot(screenshotId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntities(entities: List<ExtractedEntityRow>)

    @Query("UPDATE screenshots SET content_date_ms = :contentDateMs WHERE id = :screenshotId")
    suspend fun updateContentDate(screenshotId: String, contentDateMs: Long?)

    @Query("UPDATE screenshot_fts SET entity_tokens = :entityTokens WHERE screenshot_id = :screenshotId")
    suspend fun updateFtsEntityTokens(screenshotId: String, entityTokens: String)

    @Transaction
    suspend fun replaceEntitiesForScreenshot(
        screenshotId: String,
        entities: List<ExtractedEntityRow>,
        contentDateMs: Long?,
        entityTokens: String,
    ) {
        deleteEntitiesForScreenshot(screenshotId)
        if (entities.isNotEmpty()) insertEntities(entities)
        if (contentDateMs != null) updateContentDate(screenshotId, contentDateMs)
        updateFtsEntityTokens(screenshotId, entityTokens)
    }
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY trigger_at_ms ASC")
    fun observeReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminder_suggestions WHERE status = 'PENDING' ORDER BY trigger_at_ms ASC")
    fun observePendingSuggestions(): Flow<List<ReminderSuggestionEntity>>

    @Query("SELECT * FROM reminders WHERE status = 'SCHEDULED' ORDER BY trigger_at_ms ASC")
    suspend fun findScheduledReminders(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id LIMIT 1")
    suspend fun findReminderById(id: String): ReminderEntity?

    @Query("SELECT * FROM reminder_suggestions WHERE id = :id LIMIT 1")
    suspend fun findSuggestionById(id: String): ReminderSuggestionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReminder(reminder: ReminderEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSuggestions(suggestions: List<ReminderSuggestionEntity>)

    @Query("UPDATE reminder_suggestions SET status = :status WHERE id = :suggestionId")
    suspend fun updateSuggestionStatus(suggestionId: String, status: String)

    @Query("UPDATE reminders SET status = :status WHERE id = :reminderId")
    suspend fun updateReminderStatus(reminderId: String, status: String)

    @Query("SELECT is_sensitive FROM screenshots WHERE id = :screenshotId LIMIT 1")
    suspend fun isScreenshotSensitive(screenshotId: String): Boolean?

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteReminder(id: String)
}

@Dao
interface MemoryClusterDao {
    @Query("SELECT * FROM memory_clusters WHERE status != 'REJECTED' ORDER BY end_ms DESC")
    fun observeClusters(): Flow<List<MemoryClusterEntity>>

    @Query("SELECT * FROM memory_cluster_members")
    fun observeAllClusterMembers(): Flow<List<MemoryClusterMemberCrossRef>>

    @Query("SELECT * FROM memory_clusters WHERE status = 'ACCEPTED' ORDER BY end_ms DESC")
    suspend fun findAcceptedClusters(): List<MemoryClusterEntity>

    @Query("SELECT * FROM memory_clusters WHERE id = :clusterId LIMIT 1")
    suspend fun findClusterById(clusterId: String): MemoryClusterEntity?

    @Query("SELECT * FROM memory_cluster_members")
    suspend fun findAllClusterMembers(): List<MemoryClusterMemberCrossRef>

    @Query("SELECT screenshot_id FROM memory_cluster_members WHERE cluster_id = :clusterId")
    suspend fun findMembersForCluster(clusterId: String): List<String>

    @Query("SELECT * FROM rejected_memory_pairs")
    suspend fun findAllRejectedPairs(): List<RejectedMemoryPairEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCluster(cluster: MemoryClusterEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMembers(members: List<MemoryClusterMemberCrossRef>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRejectedPairs(pairs: List<RejectedMemoryPairEntity>)

    @Query("DELETE FROM memory_cluster_members WHERE cluster_id = :clusterId AND screenshot_id = :screenshotId")
    suspend fun removeMember(clusterId: String, screenshotId: String)

    @Query("DELETE FROM memory_clusters WHERE status = 'SUGGESTED'")
    suspend fun deleteSuggestedClusters()

    @Query("DELETE FROM memory_clusters WHERE id = :clusterId")
    suspend fun deleteCluster(clusterId: String)

    @Query("UPDATE memory_clusters SET status = :status, title = COALESCE(:title, title) WHERE id = :clusterId")
    suspend fun updateClusterStatusAndTitle(clusterId: String, status: String, title: String?)

    @Query(
        """
        SELECT id, thumbnail_path AS thumbnailPath, source_uri AS sourceUri,
               captured_at_ms AS capturedAtMs, content_date_ms AS contentDateMs,
               is_sensitive AS isSensitive
        FROM screenshots
        WHERE indexing_status = 'INDEXED' AND is_sensitive = 0
        ORDER BY COALESCE(content_date_ms, captured_at_ms) DESC
        """,
    )
    suspend fun loadNonSensitiveIndexedNodes(): List<MemoryNodeRow>

    @Query("SELECT id, thumbnail_path AS thumbnailPath FROM screenshots WHERE id IN (:ids) AND is_sensitive = 0")
    suspend fun loadNonSensitiveThumbnails(ids: List<String>): List<ScreenshotThumbRow>

    @Transaction
    suspend fun replaceSuggestedClusters(
        clusters: List<MemoryClusterEntity>,
        members: List<MemoryClusterMemberCrossRef>,
    ) {
        deleteSuggestedClusters()
        clusters.forEach { upsertCluster(it) }
        if (members.isNotEmpty()) insertMembers(members)
    }
}

@Dao
interface DuplicateDao {
    @Query("SELECT * FROM duplicate_groups WHERE dismissed = 0")
    fun observeActiveGroups(): Flow<List<DuplicateGroupEntity>>

    @Query("SELECT * FROM duplicate_group_members")
    fun observeAllGroupMembers(): Flow<List<DuplicateGroupMemberCrossRef>>

    @Query("SELECT COUNT(*) FROM duplicate_groups WHERE dismissed = 1")
    fun observeDismissedGroupCount(): Flow<Int>

    @Query("DELETE FROM duplicate_groups WHERE dismissed = 1")
    suspend fun restoreDismissedGroups(): Int

    @Query("SELECT id FROM duplicate_groups WHERE dismissed = 1")
    suspend fun findDismissedGroupIds(): List<String>

    @Query("UPDATE duplicate_groups SET dismissed = 1 WHERE id = :groupId")
    suspend fun dismissGroup(groupId: String)

    @Query("DELETE FROM duplicate_groups WHERE dismissed = 0")
    suspend fun deleteActiveGroups()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroups(groups: List<DuplicateGroupEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMembers(members: List<DuplicateGroupMemberCrossRef>)

    @Query(
        """
        SELECT id, sha256, thumbnail_path AS thumbnailPath, source_uri AS sourceUri,
               private_media_path AS privateMediaPath, media_status AS mediaStatus,
               indexing_status AS indexingStatus, captured_at_ms AS capturedAtMs,
               content_date_ms AS contentDateMs, dhash, phash, width, height,
               file_size_bytes AS fileSizeBytes, is_favorite AS isFavorite,
               is_sensitive AS isSensitive, is_demo AS isDemo,
               color_signature AS colorSignature, is_vaulted AS isVaulted
        FROM screenshots
        WHERE (:includeSensitive = 1 OR is_sensitive = 0)
        ORDER BY captured_at_ms DESC
        LIMIT 2000
        """,
    )
    suspend fun loadCleanupRows(includeSensitive: Boolean): List<CleanupScreenshotRow>

    @Query(
        """
        SELECT id, thumbnail_path AS thumbnailPath, source_uri AS sourceUri,
               media_status AS mediaStatus, indexing_status AS indexingStatus,
               captured_at_ms AS capturedAtMs, content_date_ms AS contentDateMs,
               dhash, phash, width, height, file_size_bytes AS fileSizeBytes,
               is_favorite AS isFavorite, is_sensitive AS isSensitive, is_demo AS isDemo,
               sha256, private_media_path AS privateMediaPath,
               color_signature AS colorSignature, is_vaulted AS isVaulted
        FROM screenshots
        WHERE (:includeSensitive = 1 OR is_sensitive = 0)
        ORDER BY captured_at_ms DESC
        LIMIT 2000
        """,
    )
    fun observeCleanupRows(includeSensitive: Boolean): Flow<List<CleanupScreenshotRow>>

    @Query(
        """
        SELECT id, private_media_path AS privateMediaPath, source_uri AS sourceUri,
               thumbnail_path AS thumbnailPath
        FROM screenshots
        WHERE indexing_status = 'INDEXED' AND (dhash IS NULL OR phash IS NULL)
        """,
    )
    suspend fun findRowsMissingHashes(): List<CleanupHashSourceRow>

    @Query("SELECT source_uri FROM screenshots WHERE source_uri IS NOT NULL")
    suspend fun findKnownSourceUris(): List<String>

    @Query(
        """
        SELECT id, source_uri AS sourceUri, media_status AS mediaStatus
        FROM screenshots
        WHERE source_type = 'MEDIASTORE' AND source_uri IS NOT NULL AND is_vaulted = 0
        """,
    )
    suspend fun findMediaStoreReconciliationRows(): List<MediaStoreUriRow>

    @Query("UPDATE screenshots SET media_status = :status WHERE id IN (:ids)")
    suspend fun markMediaStatusBatch(ids: List<String>, status: String)

    @Query("UPDATE screenshots SET dhash = :dhash, phash = :phash WHERE id = :id")
    suspend fun updatePerceptualHashes(id: String, dhash: Long, phash: Long)

    @Transaction
    suspend fun replaceActiveGroups(groups: List<DuplicateGroupEntity>, members: List<DuplicateGroupMemberCrossRef>) {
        deleteActiveGroups()
        if (groups.isNotEmpty()) insertGroups(groups)
        if (members.isNotEmpty()) insertMembers(members)
    }

    @Query("DELETE FROM screenshot_fts")
    suspend fun deleteAllFts()

    @Query("DELETE FROM screenshots")
    suspend fun deleteAllScreenshotsCascade()

    @Query("DELETE FROM reminder_suggestions")
    suspend fun deleteAllReminderSuggestions()

    @Query("DELETE FROM reminders")
    suspend fun deleteAllReminders()

    @Query("DELETE FROM memory_clusters")
    suspend fun deleteAllMemoryClusters()

    @Query("DELETE FROM rejected_memory_pairs")
    suspend fun deleteAllRejectedPairs()

    @Query("DELETE FROM duplicate_groups")
    suspend fun deleteAllDuplicateGroups()

    @Query("DELETE FROM search_history")
    suspend fun deleteAllSearchHistory()

    @Query("DELETE FROM collections WHERE is_system = 0")
    suspend fun deleteCustomCollections()

    @Transaction
    suspend fun wipeAllTables() {
        deleteAllFts()
        deleteAllReminderSuggestions()
        deleteAllReminders()
        deleteAllMemoryClusters()
        deleteAllRejectedPairs()
        deleteAllDuplicateGroups()
        deleteAllSearchHistory()
        deleteCustomCollections()
        deleteAllScreenshotsCascade()
    }
}

@Dao
interface VaultAndBatchDao {
    @Query(
        "UPDATE screenshots SET is_vaulted = 1, vault_encrypted_path = :vaultedPath, " +
            "is_sensitive = 1 WHERE id = :id",
    )
    suspend fun markVaulted(id: String, vaultedPath: String)

    @Query("UPDATE screenshots SET source_uri = NULL, private_media_path = NULL WHERE id = :id")
    suspend fun clearPublicSourceLinks(id: String)

    @Query("UPDATE screenshots SET is_favorite = :favorite WHERE id IN (:ids)")
    suspend fun batchSetFavorite(ids: List<String>, favorite: Boolean): Int

    @Query("UPDATE screenshots SET is_sensitive = :sensitive WHERE id IN (:ids)")
    suspend fun batchSetSensitive(ids: List<String>, sensitive: Boolean): Int

    @Query(
        """
        SELECT id, thumbnail_path AS thumbnailPath, source_uri AS sourceUri,
               media_status AS mediaStatus, indexing_status AS indexingStatus,
               captured_at_ms AS capturedAtMs, content_date_ms AS contentDateMs,
               is_favorite AS isFavorite, is_sensitive AS isSensitive, is_demo AS isDemo,
               visual_tags AS visualTags, dominant_colors AS dominantColors,
               color_signature AS colorSignature, dhash, phash, is_vaulted AS isVaulted
        FROM screenshots
        WHERE indexing_status = 'INDEXED'
          AND (:includeSensitive = 1 OR is_sensitive = 0)
        """,
    )
    suspend fun findVisualSignatures(includeSensitive: Boolean): List<VisualSignatureRow>

    @Query(
        """
        SELECT DISTINCT ee.screenshot_id
        FROM extracted_entities ee
        INNER JOIN screenshots s ON s.id = ee.screenshot_id
        WHERE s.indexing_status = 'INDEXED'
          AND (:includeSensitive = 1 OR s.is_sensitive = 0)
          AND ee.entity_type IN ('QR_CODE', 'BARCODE', 'WIFI_CONFIG')
        LIMIT :limit
        """,
    )
    suspend fun findQrAndBarcodeIds(includeSensitive: Boolean, limit: Int): List<String>

    @Query("SELECT id FROM screenshots WHERE indexing_status = 'INDEXED' AND is_vaulted = 1 LIMIT :limit")
    suspend fun findVaultedIds(limit: Int): List<String>

    @Query(
        """
        SELECT s.id
        FROM screenshots s
        LEFT JOIN ocr_documents od ON od.screenshot_id = s.id
        WHERE s.indexing_status = 'INDEXED'
          AND (:includeSensitive = 1 OR s.is_sensitive = 0)
          AND COALESCE(od.word_count, 0) <= 2
          AND (s.visual_tags != '' OR s.dominant_colors != '')
        ORDER BY s.captured_at_ms DESC
        LIMIT :limit
        """,
    )
    suspend fun findVisualOnlyIds(includeSensitive: Boolean, limit: Int): List<String>

    @Query(
        """
        SELECT ee.screenshot_id AS screenshotId,
               ee.raw_value AS rawValue,
               ee.normalized_value AS normalizedValue,
               ee.numeric_value AS numericValue,
               ee.currency AS currency,
               ee.epoch_ms AS epochMs,
               s.captured_at_ms AS capturedAtMs,
               s.content_date_ms AS contentDateMs,
               (
                   SELECT c.name FROM screenshot_categories sc
                   INNER JOIN collections c ON c.id = sc.collection_id
                   WHERE sc.screenshot_id = s.id AND c.is_system = 1
                   ORDER BY sc.confidence DESC
                   LIMIT 1
               ) AS categoryName
        FROM extracted_entities ee
        INNER JOIN screenshots s ON s.id = ee.screenshot_id
        WHERE ee.entity_type = 'AMOUNT'
          AND ee.numeric_value IS NOT NULL
          AND ee.numeric_value > 0
          AND s.indexing_status = 'INDEXED'
          AND (:includeSensitive = 1 OR s.is_sensitive = 0)
          AND COALESCE(s.content_date_ms, s.captured_at_ms) >= :sinceMs
        ORDER BY COALESCE(s.content_date_ms, s.captured_at_ms) DESC
        """,
    )
    suspend fun findAmountEntitiesForSpend(includeSensitive: Boolean, sinceMs: Long): List<SpendEntityRow>

    @Query(
        """
        SELECT s.id
        FROM screenshots s
        WHERE s.indexing_status = 'INDEXED'
          AND (:includeSensitive = 1 OR s.is_sensitive = 0)
          AND (:favoritesOnly = 0 OR s.is_favorite = 1)
          AND COALESCE(s.content_date_ms, s.captured_at_ms) BETWEEN :fromMs AND :toMs
        ORDER BY COALESCE(s.content_date_ms, s.captured_at_ms) DESC
        LIMIT :limit
        """,
    )
    suspend fun findFilteredIds(
        includeSensitive: Boolean,
        favoritesOnly: Boolean,
        fromMs: Long,
        toMs: Long,
        limit: Int,
    ): List<String>

    @Query(
        """
        SELECT COUNT(CASE WHEN indexing_status = 'INDEXED' THEN 1 END) AS indexedCount,
               COUNT(CASE WHEN is_vaulted = 1 THEN 1 END) AS vaultedCount,
               (SELECT COUNT(*) FROM embeddings) AS embeddingCount,
               COUNT(CASE WHEN media_status != 'AVAILABLE' THEN 1 END) AS unavailableCount,
               COALESCE(SUM(CASE WHEN indexing_status = 'INDEXED' THEN file_size_bytes ELSE 0 END), 0) AS indexedMediaBytes
        FROM screenshots
        """,
    )
    suspend fun loadIndexDiagnostics(): IndexDiagnosticsRow

    @Query("SELECT id FROM screenshots")
    suspend fun findAllScreenshotIds(): List<String>

    @Query(
        """
        SELECT id, thumbnail_path AS thumbnailPath, source_uri AS sourceUri,
               media_status AS mediaStatus, indexing_status AS indexingStatus,
               captured_at_ms AS capturedAtMs, content_date_ms AS contentDateMs,
               is_favorite AS isFavorite, is_sensitive AS isSensitive, is_demo AS isDemo,
               visual_tags AS visualTags, dominant_colors AS dominantColors,
               is_vaulted AS isVaulted
        FROM screenshots
        WHERE (:includeSensitive = 1 OR is_sensitive = 0)
        ORDER BY captured_at_ms DESC
        LIMIT :limit
        """,
    )
    fun observeAllSummaryRows(includeSensitive: Boolean, limit: Int = 400): Flow<List<ScreenshotSummaryRow>>

    @Query(
        """
        SELECT COUNT(*) AS totalCount,
               COALESCE(SUM(CASE WHEN indexing_status = 'INDEXED' THEN 1 ELSE 0 END), 0) AS readyCount,
               COALESCE(SUM(CASE WHEN is_vaulted = 1 THEN 1 ELSE 0 END), 0) AS vaultedCount,
               COALESCE(SUM(CASE WHEN is_favorite = 1 THEN 1 ELSE 0 END), 0) AS favoritesCount,
               COALESCE(
                   SUM(CASE WHEN COALESCE(content_date_ms, captured_at_ms) >= :sevenDaysAgoMs THEN 1 ELSE 0 END),
                   0
               ) AS recentCount
        FROM screenshots
        WHERE (:includeSensitive = 1 OR is_sensitive = 0)
        """,
    )
    fun observeHomeMetrics(includeSensitive: Boolean, sevenDaysAgoMs: Long): Flow<HomeMetricsRow>

    @Query(
        """
        SELECT id, thumbnail_path AS thumbnailPath, source_uri AS sourceUri,
               media_status AS mediaStatus, indexing_status AS indexingStatus,
               captured_at_ms AS capturedAtMs, content_date_ms AS contentDateMs,
               is_favorite AS isFavorite, is_sensitive AS isSensitive, is_demo AS isDemo,
               visual_tags AS visualTags, dominant_colors AS dominantColors,
               is_vaulted AS isVaulted
        FROM screenshots
        WHERE (:includeSensitive = 1 OR is_sensitive = 0)
          AND (:onlyFavorites = 0 OR is_favorite = 1)
          AND COALESCE(content_date_ms, captured_at_ms) >= :minEpochMs
        ORDER BY captured_at_ms DESC
        LIMIT :limit
        """,
    )
    fun observeRecentSummaryRows(
        includeSensitive: Boolean,
        onlyFavorites: Boolean,
        minEpochMs: Long,
        limit: Int = 24,
    ): Flow<List<ScreenshotSummaryRow>>

    @Query(
        "SELECT COUNT(*) FROM screenshots " +
            "WHERE indexing_status IN ('QUEUED', 'PROCESSING', 'FAILED_CORRUPT', 'FAILED_MODEL')",
    )
    fun observeIncompleteJobsCount(): Flow<Int>

    @Query(
        """
        SELECT id, indexing_status AS indexingStatus, failure_reason AS failureReason
        FROM screenshots
        WHERE indexing_status IN ('QUEUED', 'PROCESSING', 'FAILED_CORRUPT', 'FAILED_MODEL')
        ORDER BY imported_at_ms DESC
        LIMIT :limit
        """,
    )
    fun observeIncompleteJobRows(limit: Int = 200): Flow<List<IncompleteJobRow>>

    @Query(
        "UPDATE screenshots SET pipeline_stage = :stage, operation_id = COALESCE(:operationId, operation_id), " +
            "stage_updated_at_ms = :stageUpdatedAtMs WHERE id = :id",
    )
    suspend fun updatePipelineStage(id: String, stage: String, operationId: String?, stageUpdatedAtMs: Long)

    @Query(
        "UPDATE screenshots SET retry_count = retry_count + 1, stage_updated_at_ms = :stageUpdatedAtMs WHERE id = :id",
    )
    suspend fun incrementRetryCount(id: String, stageUpdatedAtMs: Long)

    @Query(
        """
        UPDATE screenshots
        SET indexing_status = 'QUEUED', pipeline_stage = 'DISCOVERED', stage_updated_at_ms = :nowMs
        WHERE indexing_status = 'PROCESSING' AND stage_updated_at_ms > 0 AND stage_updated_at_ms < :staleBeforeMs
        """,
    )
    suspend fun recoverStalePipelineClaims(staleBeforeMs: Long, nowMs: Long): Int
}
