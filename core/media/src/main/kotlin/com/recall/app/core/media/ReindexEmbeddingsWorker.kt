package com.recall.app.core.media

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.dao.ScreenshotDao
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.VectorIndexUpdater
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Incrementally re-embeds indexed screenshots when `embedding_model_version` increases,
 * reusing persisted [OcrDocumentEntity] and [OcrBlockEntity] rows without re-running OCR.
 */
@HiltWorker
class ReindexEmbeddingsWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val screenshotDao: ScreenshotDao,
    private val embeddingBuilder: ScreenshotEmbeddingBuilder,
    private val vectorIndexUpdater: VectorIndexUpdater,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(ioDispatcher) {
        val screenshotId = inputData.getString(KEY_SCREENSHOT_ID)
            ?: return@withContext Result.failure()

        val row = screenshotDao.findById(screenshotId) ?: return@withContext Result.success()
        if (row.indexingStatus != IndexingStatus.INDEXED.name) {
            return@withContext Result.success()
        }
        val targetVersion = embeddingBuilder.targetModelVersion
        if (row.embeddingModelVersion >= targetVersion) {
            return@withContext Result.success()
        }

        val docEntity = screenshotDao.findOcrDocument(screenshotId)
        if (docEntity == null) {
            screenshotDao.updateEmbeddingModelVersion(screenshotId, targetVersion)
            return@withContext Result.success()
        }

        val blockEntities = screenshotDao.findOcrBlocks(screenshotId)
        val domainDoc = embeddingBuilder.toDomainOcrDocument(docEntity, blockEntities)
        val buildResult = embeddingBuilder.buildEmbeddings(screenshotId, domainDoc)

        if (!buildResult.succeeded) {
            return@withContext if (runAttemptCount < 2) Result.retry() else Result.failure()
        }

        screenshotDao.replaceEmbeddingsForScreenshot(
            screenshotId = screenshotId,
            modelVersion = buildResult.appliedModelVersion,
            embeddings = buildResult.entities,
        )
        if (buildResult.entities.isNotEmpty()) {
            vectorIndexUpdater.upsertMemoryVectors(
                provenance = embeddingBuilder.activeProvenance,
                memoryId = screenshotId,
                chunks = embeddingBuilder.toMemoryVectorChunks(screenshotId, buildResult.entities),
            )
        }
        logger.d(
            TAG,
            "Re-embedded $screenshotId (${buildResult.entities.size} chunks -> v${buildResult.appliedModelVersion})",
        )
        Result.success()
    }

    companion object {
        const val KEY_SCREENSHOT_ID = "screenshot_id"
        const val WORK_TAG_REEMBED = "recall_reembed"
        private const val TAG = "ReindexEmbedWorker"
    }
}
