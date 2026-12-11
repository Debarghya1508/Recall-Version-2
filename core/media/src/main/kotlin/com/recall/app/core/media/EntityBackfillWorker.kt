package com.recall.app.core.media

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.dao.ScreenshotDao
import com.recall.app.core.database.dao.SearchDao
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Extracts structured entities for previously indexed screenshots without re-running OCR.
 */
@HiltWorker
class EntityBackfillWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val screenshotDao: ScreenshotDao,
    private val searchDao: SearchDao,
    private val embeddingBuilder: ScreenshotEmbeddingBuilder,
    private val entityHelper: ScreenshotEntityHelper,
    private val suggestionGenerator: ReminderSuggestionGenerator,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(ioDispatcher) {
        val screenshotId = inputData.getString(KEY_SCREENSHOT_ID)
            ?: return@withContext Result.failure()

        val row = screenshotDao.findById(screenshotId)
        val docEntity = screenshotDao.findOcrDocument(screenshotId) ?: return@withContext Result.success()
        val blocks = screenshotDao.findOcrBlocks(screenshotId)
        val domainDoc = embeddingBuilder.toDomainOcrDocument(docEntity, blocks)
        val artifacts = entityHelper.extractAndPrepare(domainDoc)

        if (artifacts.rows.isNotEmpty()) {
            searchDao.replaceEntitiesForScreenshot(
                screenshotId = screenshotId,
                entities = artifacts.rows,
                contentDateMs = artifacts.contentDateMs,
                entityTokens = artifacts.ftsEntityTokens,
            )
            suggestionGenerator.saveSuggestionsForScreenshot(
                screenshotId = screenshotId,
                document = domainDoc,
                entities = artifacts.domainEntities,
                isSensitive = row?.isSensitive == true,
            )
            logger.d(TAG, "Backfilled ${artifacts.rows.size} entities for $screenshotId")
        }
        Result.success()
    }

    companion object {
        const val KEY_SCREENSHOT_ID = "screenshot_id"
        const val WORK_TAG_ENTITY_BACKFILL = "recall_entity_backfill"
        private const val TAG = "EntityBackfillWorker"
    }
}
