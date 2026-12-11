package com.recall.app.core.media

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.dao.CollectionDao
import com.recall.app.core.database.dao.ScreenshotDao
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Classifies existing INDEXED screenshots lacking Smart Collection assignments without re-running OCR.
 */
@HiltWorker
class ClassifyBackfillWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val screenshotDao: ScreenshotDao,
    private val collectionDao: CollectionDao,
    private val embeddingBuilder: ScreenshotEmbeddingBuilder,
    private val categoryHelper: ScreenshotCategoryHelper,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(ioDispatcher) {
        val screenshotId = inputData.getString(KEY_SCREENSHOT_ID)
            ?: return@withContext Result.failure()

        val docEntity = screenshotDao.findOcrDocument(screenshotId) ?: return@withContext Result.success()
        val blocks = screenshotDao.findOcrBlocks(screenshotId)
        val domainDoc = embeddingBuilder.toDomainOcrDocument(docEntity, blocks)
        val outcome = categoryHelper.classifyRespectingLocks(screenshotId, domainDoc)

        if (outcome.crossRefsToInsert.isNotEmpty()) {
            collectionDao.applyAutoCategoriesIfUnlocked(
                screenshotId = screenshotId,
                refs = outcome.crossRefsToInsert,
                isSensitive = outcome.isSensitive,
                labels = outcome.ftsCollectionLabels,
            )
            logger.d(TAG, "Classified $screenshotId into ${outcome.crossRefsToInsert.size} collections")
        }
        Result.success()
    }

    companion object {
        const val KEY_SCREENSHOT_ID = "screenshot_id"
        const val WORK_TAG_CLASSIFY = "recall_classify"
        private const val TAG = "ClassifyBackfillWorker"
    }
}
