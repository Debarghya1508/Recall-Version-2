package com.recall.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.database.entity.OcrBlockEntity
import com.recall.app.core.database.entity.OcrDocumentEntity
import com.recall.app.core.database.entity.ScreenshotCategoryCrossRef
import com.recall.app.core.database.entity.ScreenshotEntity
import com.recall.app.core.database.entity.ScreenshotFtsEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ScreenshotDao {
    @Query(
        """
        SELECT * FROM screenshots
        WHERE (:includeSensitive = 1 OR is_sensitive = 0)
        ORDER BY captured_at_ms DESC
        LIMIT 400
        """,
    )
    fun observeAll(includeSensitive: Boolean): Flow<List<ScreenshotEntity>>

    @Query("SELECT * FROM screenshots WHERE id = :id")
    fun observeById(id: String): Flow<ScreenshotEntity?>

    @Query("SELECT * FROM screenshots WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): ScreenshotEntity?

    @Query("SELECT * FROM ocr_documents WHERE screenshot_id = :screenshotId")
    fun observeOcrDocument(screenshotId: String): Flow<OcrDocumentEntity?>

    @Query("SELECT * FROM ocr_blocks WHERE screenshot_id = :screenshotId ORDER BY block_index ASC")
    fun observeOcrBlocks(screenshotId: String): Flow<List<OcrBlockEntity>>

    @Query("SELECT * FROM ocr_documents WHERE screenshot_id = :screenshotId LIMIT 1")
    suspend fun findOcrDocument(screenshotId: String): OcrDocumentEntity?

    @Query("SELECT * FROM ocr_blocks WHERE screenshot_id = :screenshotId ORDER BY block_index ASC")
    suspend fun findOcrBlocks(screenshotId: String): List<OcrBlockEntity>

    @Query(
        "SELECT id FROM screenshots WHERE indexing_status = 'INDEXED' AND embedding_model_version < :targetVersion",
    )
    suspend fun findIdsWithStaleEmbeddings(targetVersion: Int): List<String>

    @Query("UPDATE screenshots SET embedding_model_version = :modelVersion WHERE id = :id")
    suspend fun updateEmbeddingModelVersion(id: String, modelVersion: Int)

    @Query("SELECT * FROM extracted_entities WHERE screenshot_id = :screenshotId")
    fun observeEntities(screenshotId: String): Flow<List<ExtractedEntityRow>>

    @Query("SELECT * FROM screenshots WHERE sha256 = :sha256 LIMIT 1")
    suspend fun findBySha256(sha256: String): ScreenshotEntity?

    @Query(
        "SELECT * FROM screenshots " +
            "WHERE indexing_status IN ('QUEUED', 'PROCESSING', 'FAILED_CORRUPT', 'FAILED_MODEL') " +
            "ORDER BY imported_at_ms DESC LIMIT 200",
    )
    fun observeIncompleteJobs(): Flow<List<ScreenshotEntity>>

    @Query("SELECT id FROM screenshots WHERE indexing_status IN ('QUEUED', 'FAILED_CORRUPT', 'FAILED_MODEL')")
    suspend fun getRetryableIds(): List<String>

    @Query(
        "UPDATE screenshots SET indexing_status = 'QUEUED', failure_reason = NULL " +
            "WHERE indexing_status IN ('FAILED_CORRUPT', 'FAILED_MODEL')",
    )
    suspend fun markFailedAsQueued(): Int

    @Query("UPDATE screenshots SET indexing_status = :status, failure_reason = :reason WHERE id = :id")
    suspend fun updateIndexingStatus(id: String, status: String, reason: String?)

    @Query(
        "UPDATE screenshots SET media_status = :mediaStatus, indexing_status = :indexingStatus, " +
            "failure_reason = :reason WHERE id = :id",
    )
    suspend fun updateMediaAndIndexingStatus(id: String, mediaStatus: String, indexingStatus: String, reason: String?)

    @Query("SELECT * FROM screenshots WHERE id IN (:ids)")
    suspend fun findByIds(ids: List<String>): List<ScreenshotEntity>

    @Query(
        "UPDATE screenshots SET indexing_status = 'QUEUED', failure_reason = NULL WHERE indexing_status = 'PROCESSING'",
    )
    suspend fun resetInterruptedJobs(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertScreenshot(entity: ScreenshotEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOcrDocument(doc: OcrDocumentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOcrBlocks(blocks: List<OcrBlockEntity>)

    @Query("DELETE FROM ocr_blocks WHERE screenshot_id = :screenshotId")
    suspend fun deleteOcrBlocks(screenshotId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFts(fts: ScreenshotFtsEntity)

    @Query("DELETE FROM screenshot_fts WHERE screenshot_id = :screenshotId")
    suspend fun deleteFts(screenshotId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEmbeddings(embeddings: List<EmbeddingEntity>)

    @Query("DELETE FROM embeddings WHERE screenshot_id = :screenshotId")
    suspend fun deleteEmbeddings(screenshotId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntities(entities: List<ExtractedEntityRow>)

    @Query("DELETE FROM extracted_entities WHERE screenshot_id = :screenshotId")
    suspend fun deleteEntities(screenshotId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategoryCrossRefs(refs: List<ScreenshotCategoryCrossRef>)

    @Query(
        "DELETE FROM screenshot_categories WHERE screenshot_id = :screenshotId AND is_user_locked = 0",
    )
    suspend fun deleteUnlockedCategories(screenshotId: String)

    @Query("DELETE FROM screenshots WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>): Int

    @Query("DELETE FROM screenshots")
    suspend fun deleteAllScreenshots()

    @Transaction
    suspend fun commitIndexedArtifacts(
        screenshot: ScreenshotEntity,
        ocrDocument: OcrDocumentEntity,
        ocrBlocks: List<OcrBlockEntity>,
        fts: ScreenshotFtsEntity,
        embeddings: List<EmbeddingEntity>,
        entities: List<ExtractedEntityRow>,
        categories: List<ScreenshotCategoryCrossRef>,
    ) {
        upsertScreenshot(screenshot)
        upsertOcrDocument(ocrDocument)
        deleteOcrBlocks(screenshot.id)
        if (ocrBlocks.isNotEmpty()) insertOcrBlocks(ocrBlocks)
        deleteFts(screenshot.id)
        insertFts(fts)
        deleteEmbeddings(screenshot.id)
        if (embeddings.isNotEmpty()) insertEmbeddings(embeddings)
        deleteEntities(screenshot.id)
        if (entities.isNotEmpty()) insertEntities(entities)
        deleteUnlockedCategories(screenshot.id)
        if (categories.isNotEmpty()) insertCategoryCrossRefs(categories)
    }

    @Transaction
    suspend fun replaceEmbeddingsForScreenshot(
        screenshotId: String,
        modelVersion: Int,
        embeddings: List<EmbeddingEntity>,
    ) {
        deleteEmbeddings(screenshotId)
        if (embeddings.isNotEmpty()) insertEmbeddings(embeddings)
        updateEmbeddingModelVersion(screenshotId, modelVersion)
    }
}
