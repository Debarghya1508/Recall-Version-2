package com.recall.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.recall.app.core.database.entity.CollectionEntity
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.database.entity.MemoryClusterEntity
import com.recall.app.core.database.entity.ReminderEntity
import com.recall.app.core.database.entity.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow

data class CollectionCountRow(
    val id: String,
    val name: String,
    val isSystem: Boolean,
    val isSensitiveMasked: Boolean,
    val itemCount: Int,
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
    suspend fun findExactEntities(
        normalizedValue: String,
        includeSensitive: Boolean,
    ): List<ExtractedEntityRow>

    @Query("SELECT * FROM search_history ORDER BY last_searched_ms DESC LIMIT 20")
    fun observeSearchHistory(): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchHistory(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY trigger_at_ms ASC")
    fun observeReminders(): Flow<List<ReminderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReminder(reminder: ReminderEntity)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteReminder(id: String)
}

@Dao
interface MemoryClusterDao {
    @Query("SELECT * FROM memory_clusters ORDER BY end_ms DESC")
    fun observeClusters(): Flow<List<MemoryClusterEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCluster(cluster: MemoryClusterEntity)
}
