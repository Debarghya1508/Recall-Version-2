package com.recall.app.core.media

import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ImportBatchSummary
import com.recall.app.core.model.ScreenshotSourceType

data class ImportedSource(val uriString: String, val sourceType: ScreenshotSourceType)

/**
 * Media staging contract implemented fully in Phase 3 (Photo Picker, Share Intent, Demo Seeder).
 */
interface MediaIngestionCoordinator {
    suspend fun enqueueImport(sources: List<ImportedSource>): AppResult<ImportBatchSummary>
}
