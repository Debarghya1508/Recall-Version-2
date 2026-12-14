package com.recall.app.core.media

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.CollectionDao
import com.recall.app.core.database.dao.ScreenshotDao
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.ScreenshotEntity
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ImportBatchSummary
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.IngestionStage
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.ScreenshotSourceType
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

@Singleton
class MediaIngestionCoordinatorImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val screenshotDao: ScreenshotDao,
    private val collectionDao: CollectionDao,
    private val searchDao: SearchDao,
    private val bitmapDecoder: SafeBitmapDecoder,
    private val demoSeeder: DemoDatasetSeeder,
    private val embeddingBuilder: ScreenshotEmbeddingBuilder,
    private val stageTracker: IngestionStageTracker,
    private val timeProvider: TimeProvider,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : MediaIngestionCoordinator {

    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    override suspend fun enqueueImport(sources: List<ImportedSource>): AppResult<ImportBatchSummary> =
        withContext(ioDispatcher) {
            var enqueued = 0
            var skipped = 0
            var failed = 0

            for (source in sources) {
                when (stageSingleSource(source)) {
                    StageOutcome.ENQUEUED -> enqueued++
                    StageOutcome.DUPLICATE_SKIPPED -> skipped++
                    StageOutcome.FAILED -> failed++
                }
            }

            AppResult.Success(
                ImportBatchSummary(
                    enqueuedCount = enqueued,
                    deduplicatedSkippedCount = skipped,
                    failedCount = failed,
                ),
            )
        }

    override suspend fun enqueueDemoDataset(): AppResult<ImportBatchSummary> = withContext(ioDispatcher) {
        runCatching {
            val files = demoSeeder.generateDemoFiles()
            val sources = files.map { file ->
                ImportedSource(
                    uriString = Uri.fromFile(file).toString(),
                    sourceType = ScreenshotSourceType.DEMO,
                )
            }
            enqueueImport(sources)
        }.getOrElse { error ->
            logger.e(TAG, "Demo dataset generation failed", error)
            AppResult.Failure(AppError.StorageIo("Unable to create demo screenshots"))
        }
    }

    override suspend fun recoverInterruptedJobs(): AppResult<Int> = withContext(ioDispatcher) {
        runCatching {
            stageTracker.recoverStaleClaims()
            screenshotDao.resetInterruptedJobs()
            if (stageTracker.isIndexingPaused()) {
                return@runCatching AppResult.Success(0)
            }
            val pendingIds = screenshotDao.getRetryableIds()
            pendingIds.forEach(::enqueueWorker)
            AppResult.Success(pendingIds.size)
        }.getOrElse { error ->
            logger.e(TAG, "Failed recovering interrupted indexing jobs", error)
            AppResult.Failure(AppError.StorageIo("Failed recovering indexing jobs"))
        }
    }

    override suspend fun pauseIndexing(): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            stageTracker.setIndexingPaused(true)
            workManager.cancelAllWorkByTag(IndexScreenshotWorker.WORK_TAG_INDEXING)
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "Failed pausing indexing", error)
            AppResult.Failure(AppError.StorageIo("Failed pausing indexing"))
        }
    }

    override suspend fun resumeIndexing(): AppResult<Int> = withContext(ioDispatcher) {
        runCatching {
            stageTracker.setIndexingPaused(false)
            return@runCatching when (val res = recoverInterruptedJobs()) {
                is AppResult.Success -> res
                is AppResult.Failure -> res
            }
        }.getOrElse { error ->
            logger.e(TAG, "Failed resuming indexing", error)
            AppResult.Failure(AppError.StorageIo("Failed resuming indexing"))
        }
    }

    override suspend fun enqueueStaleEmbeddingReindex(): AppResult<Int> = withContext(ioDispatcher) {
        runCatching {
            val staleIds = screenshotDao.findIdsWithStaleEmbeddings(embeddingBuilder.targetModelVersion)
            staleIds.forEach(::enqueueReembedWorker)
            AppResult.Success(staleIds.size)
        }.getOrElse { error ->
            logger.e(TAG, "Failed enqueueing stale embedding reindex jobs", error)
            AppResult.Failure(AppError.StorageIo("Failed enqueueing stale embedding reindex"))
        }
    }

    override suspend fun enqueueUnclassifiedBackfill(): AppResult<Int> = withContext(ioDispatcher) {
        runCatching {
            val unclassified = collectionDao.findIndexedIdsWithoutCategories()
            unclassified.forEach(::enqueueClassifyWorker)
            AppResult.Success(unclassified.size)
        }.getOrElse { error ->
            logger.e(TAG, "Failed enqueueing classification backfill jobs", error)
            AppResult.Failure(AppError.StorageIo("Failed enqueueing classification backfill"))
        }
    }

    override suspend fun enqueueEntityBackfill(): AppResult<Int> = withContext(ioDispatcher) {
        runCatching {
            val ids = searchDao.findIndexedIdsWithoutEntities()
            ids.forEach(::enqueueEntityBackfillWorker)
            AppResult.Success(ids.size)
        }.getOrElse { error ->
            logger.e(TAG, "Failed enqueueing entity backfill jobs", error)
            AppResult.Failure(AppError.StorageIo("Failed enqueueing entity backfill"))
        }
    }

    private suspend fun stageSingleSource(source: ImportedSource): StageOutcome {
        val uri = Uri.parse(source.uriString)
        val stagedPrivateFile = stageToPrivateIfNeeded(uri, source.sourceType)
        val privatePath = stagedPrivateFile?.absolutePath
        val sourceUriForRead = if (privatePath == null) source.uriString else null

        val sha256 = runCatching {
            bitmapDecoder.openStream(privatePath, sourceUriForRead)?.use { stream ->
                MediaHashAndScale.computeSha256Hex(stream)
            }
        }.getOrNull() ?: return StageOutcome.FAILED

        val existing = screenshotDao.findBySha256(sha256)
        if (existing != null) {
            if (stagedPrivateFile != null && existing.privateMediaPath != privatePath) {
                stagedPrivateFile.delete()
            }
            return StageOutcome.DUPLICATE_SKIPPED
        }

        val metadata = bitmapDecoder.readMetadata(privatePath, sourceUriForRead)
        if (metadata == null) {
            stagedPrivateFile?.delete()
            return StageOutcome.FAILED
        }

        val id = UUID.randomUUID().toString()
        val thumbPath = generateThumbnailPath(privatePath, sourceUriForRead, id)
        val sizeBytes = stagedPrivateFile?.length() ?: queryContentSize(uri)
        val paused = stageTracker.isIndexingPaused()
        val entity = buildQueuedScreenshotEntity(
            id = id,
            sha256 = sha256,
            source = source,
            privatePath = privatePath,
            thumbPath = thumbPath,
            metadata = metadata,
            sizeBytes = sizeBytes,
        )
        withContext(NonCancellable) {
            screenshotDao.upsertScreenshot(entity)
            if (!paused) {
                enqueueWorker(id)
            }
        }
        return StageOutcome.ENQUEUED
    }

    private suspend fun generateThumbnailPath(privatePath: String?, sourceUriForRead: String?, id: String): String? =
        runCatching {
            val bmp = bitmapDecoder.decodeBoundedBitmap(
                privatePath = privatePath,
                sourceUri = sourceUriForRead,
                maxEdgePx = SafeBitmapDecoder.THUMB_MAX_EDGE_PX,
            ) ?: return@runCatching null
            try {
                bitmapDecoder.writeThumbnailWebp(bmp, id)
            } finally {
                bmp.recycle()
            }
        }.getOrNull()

    private fun buildQueuedScreenshotEntity(
        id: String,
        sha256: String,
        source: ImportedSource,
        privatePath: String?,
        thumbPath: String?,
        metadata: SafeBitmapDecoder.ImageMetadata,
        sizeBytes: Long,
    ): ScreenshotEntity {
        val now = timeProvider.nowEpochMs()
        val keepUri = source.sourceType == ScreenshotSourceType.PHOTO_PICKER ||
            source.sourceType == ScreenshotSourceType.MEDIASTORE
        return ScreenshotEntity(
            id = id,
            sha256 = sha256,
            sourceType = source.sourceType.name,
            sourceUri = if (keepUri) source.uriString else null,
            privateMediaPath = privatePath,
            thumbnailPath = thumbPath,
            mediaStatus = MediaStatus.AVAILABLE.name,
            indexingStatus = IndexingStatus.QUEUED.name,
            failureReason = null,
            width = metadata.width,
            height = metadata.height,
            fileSizeBytes = sizeBytes,
            capturedAtMs = metadata.capturedAtMs ?: source.capturedAtMsHint ?: now,
            contentDateMs = null,
            importedAtMs = now,
            dhash = null,
            phash = null,
            isDemo = source.sourceType == ScreenshotSourceType.DEMO,
            pipelineStage = IngestionStage.DISCOVERED.name,
            operationId = UUID.randomUUID().toString(),
            stageUpdatedAtMs = now,
        )
    }

    private fun stageToPrivateIfNeeded(uri: Uri, sourceType: ScreenshotSourceType): File? {
        if (sourceType == ScreenshotSourceType.MEDIASTORE) {
            return null
        }
        if (sourceType == ScreenshotSourceType.PHOTO_PICKER) {
            val persistable = runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
                true
            }.getOrDefault(false)
            if (persistable) return null
        }

        val mediaDir = File(context.filesDir, SafeBitmapDecoder.MEDIA_DIR).apply { mkdirs() }
        val target = File(mediaDir, "staged_${UUID.randomUUID()}.img")
        val copied = runCatching {
            openUriStream(uri)?.use { input ->
                FileOutputStream(target).use { output ->
                    input.copyTo(output)
                }
                true
            } ?: false
        }.getOrDefault(false)

        if (!copied) {
            target.delete()
            return null
        }
        return target
    }

    private fun openUriStream(uri: Uri) = if (uri.scheme == ContentResolver.SCHEME_FILE && uri.path != null) {
        FileInputStream(File(uri.path!!))
    } else {
        context.contentResolver.openInputStream(uri)
    }

    private fun queryContentSize(uri: Uri): Long {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return 0L
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.coerceAtLeast(0L) } ?: 0L
        }.getOrDefault(0L)
    }

    private fun enqueueWorker(screenshotId: String) {
        val request = OneTimeWorkRequestBuilder<IndexScreenshotWorker>()
            .setInputData(workDataOf(IndexScreenshotWorker.KEY_SCREENSHOT_ID to screenshotId))
            .addTag(IndexScreenshotWorker.WORK_TAG_INDEXING)
            .build()
        workManager.enqueueUniqueWork(
            "index_$screenshotId",
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    private fun enqueueReembedWorker(screenshotId: String) {
        val request = OneTimeWorkRequestBuilder<ReindexEmbeddingsWorker>()
            .setInputData(workDataOf(ReindexEmbeddingsWorker.KEY_SCREENSHOT_ID to screenshotId))
            .addTag(ReindexEmbeddingsWorker.WORK_TAG_REEMBED)
            .build()
        workManager.enqueueUniqueWork(
            "reembed_$screenshotId",
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    private fun enqueueClassifyWorker(screenshotId: String) {
        val request = OneTimeWorkRequestBuilder<ClassifyBackfillWorker>()
            .setInputData(workDataOf(ClassifyBackfillWorker.KEY_SCREENSHOT_ID to screenshotId))
            .addTag(ClassifyBackfillWorker.WORK_TAG_CLASSIFY)
            .build()
        workManager.enqueueUniqueWork(
            "classify_$screenshotId",
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    private fun enqueueEntityBackfillWorker(screenshotId: String) {
        val request = OneTimeWorkRequestBuilder<EntityBackfillWorker>()
            .setInputData(workDataOf(EntityBackfillWorker.KEY_SCREENSHOT_ID to screenshotId))
            .addTag(EntityBackfillWorker.WORK_TAG_ENTITY_BACKFILL)
            .build()
        workManager.enqueueUniqueWork(
            "entities_$screenshotId",
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    private enum class StageOutcome {
        ENQUEUED,
        DUPLICATE_SKIPPED,
        FAILED,
    }

    private companion object {
        const val TAG = "MediaIngestionCoord"
    }
}
