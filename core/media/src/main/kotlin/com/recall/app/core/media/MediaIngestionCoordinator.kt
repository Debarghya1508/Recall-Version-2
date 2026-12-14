package com.recall.app.core.media

import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ImportBatchSummary
import com.recall.app.core.model.ScreenshotSourceType

data class ImportedSource(
    val uriString: String,
    val sourceType: ScreenshotSourceType,
    val capturedAtMsHint: Long? = null,
)

/**
 * Media staging contract for MediaStore auto-sync, Photo Picker, Share Intent, and Demo Dataset ingestion.
 */
interface MediaIngestionCoordinator {
    suspend fun enqueueImport(sources: List<ImportedSource>): AppResult<ImportBatchSummary>
    suspend fun enqueueDemoDataset(): AppResult<ImportBatchSummary>
    suspend fun recoverInterruptedJobs(): AppResult<Int>
    suspend fun enqueueStaleEmbeddingReindex(): AppResult<Int>
    suspend fun enqueueUnclassifiedBackfill(): AppResult<Int>
    suspend fun enqueueEntityBackfill(): AppResult<Int>
    suspend fun pauseIndexing(): AppResult<Unit> = AppResult.Success(Unit)
    suspend fun resumeIndexing(): AppResult<Int> = AppResult.Success(0)
}
