package com.recall.app.core.media

import android.content.Context
import androidx.work.WorkManager
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.dao.CollectionDao
import com.recall.app.core.database.dao.DuplicateDao
import com.recall.app.core.database.dao.ScreenshotDao
import com.recall.app.core.database.dao.VaultAndBatchDao
import com.recall.app.core.database.entity.OcrBlockEntity
import com.recall.app.core.database.entity.OcrDocumentEntity
import com.recall.app.core.database.entity.ScreenshotEntity
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.BatchActionRepository
import com.recall.app.core.model.CleanupResult
import com.recall.app.core.model.CollectionRepository
import com.recall.app.core.model.IndexDiagnostics
import com.recall.app.core.model.IndexingJobStatus
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaAutoSyncManager
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import com.recall.app.core.model.ScreenshotDetail
import com.recall.app.core.model.ScreenshotRepository
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.model.SmartCategory
import com.recall.app.core.model.VaultRepository
import com.recall.app.core.model.VectorIndexUpdater
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class ScreenshotRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val screenshotDao: ScreenshotDao,
    private val collectionDao: CollectionDao,
    private val duplicateDao: DuplicateDao,
    private val vaultAndBatchDao: VaultAndBatchDao,
    private val ingestionCoordinator: MediaIngestionCoordinator,
    private val embeddingBuilder: ScreenshotEmbeddingBuilder,
    private val vectorIndexUpdater: VectorIndexUpdater,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ScreenshotRepository {

    override fun observeAll(includeSensitive: Boolean): Flow<List<ScreenshotSummary>> =
        vaultAndBatchDao.observeAllSummaryRows(includeSensitive).map { list -> list.map { it.toSummary() } }

    override fun observeById(id: String): Flow<ScreenshotDetail?> = combine(
        screenshotDao.observeById(id),
        screenshotDao.observeOcrDocument(id),
        screenshotDao.observeOcrBlocks(id),
        screenshotDao.observeEntities(id),
        collectionDao.observeCategoryIdsForScreenshot(id),
    ) { entity, ocrDoc, blocks, entityRows, catIds ->
        entity?.let { row ->
            val mappedCats = catIds.mapNotNull { catId -> categoryById[catId] }
            ScreenshotDetail(
                summary = row.toSummary(mappedCats),
                privateMediaPath = row.privateMediaPath,
                width = row.width,
                height = row.height,
                fileSizeBytes = row.fileSizeBytes,
                ocrDocument = ocrDoc?.toModel(blocks),
                entities = entityRows.map { it.toDomainModel() },
                vaultEncryptedPath = row.vaultEncryptedPath,
            )
        }
    }

    override fun observeIndexingJobs(): Flow<List<IndexingJobStatus>> =
        vaultAndBatchDao.observeIncompleteJobRows().map { rows ->
            rows.map { row ->
                IndexingJobStatus(
                    screenshotId = row.id,
                    status = IndexingStatus.valueOf(row.indexingStatus),
                    failureReason = row.failureReason,
                )
            }
        }

    override suspend fun retryFailedJobs(): AppResult<Int> = withContext(ioDispatcher) {
        runCatching {
            val resetCount = screenshotDao.markFailedAsQueued()
            ingestionCoordinator.recoverInterruptedJobs()
            AppResult.Success(resetCount)
        }.getOrElse { error ->
            logger.e(TAG, "retryFailedJobs failed", error)
            AppResult.Failure(AppError.StorageIo("Failed retrying jobs"))
        }
    }

    override suspend fun cancelActiveJobs(): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            WorkManager.getInstance(context).cancelAllWorkByTag(IndexScreenshotWorker.WORK_TAG_INDEXING)
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "cancelActiveJobs failed", error)
            AppResult.Failure(AppError.Unexpected("Failed cancelling indexing jobs"))
        }
    }

    override suspend fun deleteScreenshots(ids: List<String>, deleteSystemMedia: Boolean): AppResult<CleanupResult> =
        withContext(ioDispatcher) {
            if (ids.isEmpty()) return@withContext AppResult.Success(CleanupResult(0, 0L))
            runCatching {
                val items = screenshotDao.findByIds(ids)
                var freed = 0L
                items.forEach { item ->
                    item.privateMediaPath?.let { path ->
                        val f = File(path)
                        if (f.exists()) {
                            freed += f.length()
                            f.delete()
                        }
                    }
                    item.thumbnailPath?.let { path ->
                        File(path).delete()
                    }
                    item.vaultEncryptedPath?.let { path ->
                        val vf = File(path)
                        if (vf.exists()) {
                            freed += vf.length()
                            vf.delete()
                        }
                    }
                }
                val deleted = screenshotDao.deleteByIds(ids)
                val idSet = ids.toSet()
                vectorIndexUpdater.deleteMemoryVectors(embeddingBuilder.activeProvenance, idSet)
                embeddingBuilder.activeVisionProvenance?.let { visionSpace ->
                    vectorIndexUpdater.deleteMemoryVectors(visionSpace, idSet)
                }
                AppResult.Success(CleanupResult(removedFromRecallCount = deleted, freedBytesEstimate = freed))
            }.getOrElse { error ->
                logger.e(TAG, "deleteScreenshots failed", error)
                AppResult.Failure(AppError.StorageIo("Failed removing screenshots"))
            }
        }

    override suspend fun wipeAllIndexData(): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            cancelActiveJobs()
            duplicateDao.wipeAllTables()
            vectorIndexUpdater.clearSpace(embeddingBuilder.activeProvenance)
            embeddingBuilder.activeVisionProvenance?.let { vectorIndexUpdater.clearSpace(it) }
            File(context.filesDir, SafeBitmapDecoder.MEDIA_DIR).deleteRecursively()
            File(context.filesDir, SafeBitmapDecoder.THUMBS_DIR).deleteRecursively()
            File(context.filesDir, VaultRepositoryImpl.VAULT_DIR).deleteRecursively()
            File(context.filesDir, "demo_src").deleteRecursively()
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "wipeAllIndexData failed", error)
            AppResult.Failure(AppError.StorageIo("Failed wiping Recall data"))
        }
    }

    override suspend fun getIndexDiagnostics(): AppResult<IndexDiagnostics> = withContext(ioDispatcher) {
        runCatching {
            val row = vaultAndBatchDao.loadIndexDiagnostics()
            val cacheBytes = dirSizeBytes(File(context.filesDir, SafeBitmapDecoder.THUMBS_DIR)) +
                dirSizeBytes(File(context.filesDir, SafeBitmapDecoder.MEDIA_DIR)) +
                dirSizeBytes(File(context.cacheDir, "recall_image_cache"))
            AppResult.Success(
                IndexDiagnostics(
                    indexedCount = row.indexedCount,
                    vaultedCount = row.vaultedCount,
                    embeddingCount = row.embeddingCount,
                    unavailableCount = row.unavailableCount,
                    indexedMediaBytes = row.indexedMediaBytes,
                    appPrivateCacheBytes = cacheBytes,
                ),
            )
        }.getOrElse { error ->
            logger.e(TAG, "getIndexDiagnostics failed", error)
            AppResult.Failure(AppError.StorageIo("Unable to load index diagnostics"))
        }
    }

    override suspend fun trimThumbnailCache(): AppResult<Long> = withContext(ioDispatcher) {
        runCatching {
            var reclaimed = 0L
            val validIds = vaultAndBatchDao.findAllScreenshotIds().toHashSet()
            val thumbsDir = File(context.filesDir, SafeBitmapDecoder.THUMBS_DIR)
            if (thumbsDir.isDirectory) {
                thumbsDir.listFiles().orEmpty().forEach { file ->
                    val stem = file.nameWithoutExtension
                    if (stem !in validIds && file.isFile) {
                        reclaimed += file.length()
                        file.delete()
                    }
                }
            }
            val coilCache = File(context.cacheDir, "recall_image_cache")
            if (coilCache.isDirectory) {
                reclaimed += dirSizeBytes(coilCache)
                coilCache.deleteRecursively()
            }
            AppResult.Success(reclaimed)
        }.getOrElse { error ->
            logger.e(TAG, "trimThumbnailCache failed", error)
            AppResult.Failure(AppError.StorageIo("Unable to clear thumbnail cache"))
        }
    }

    private fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return if (dir.isFile) dir.length() else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun OcrDocumentEntity.toModel(blocks: List<OcrBlockEntity>): OcrDocument {
        val scripts = detectedScripts
            .split(",")
            .mapNotNull { token -> runCatching { OcrScript.valueOf(token.trim()) }.getOrNull() }
            .toSet()
        return OcrDocument(
            screenshotId = screenshotId,
            rawText = rawText,
            normalizedText = normalizedText,
            detectedScripts = scripts,
            blocks = blocks.map { block ->
                OcrBlock(
                    id = block.id,
                    screenshotId = block.screenshotId,
                    blockIndex = block.blockIndex,
                    text = block.text,
                    bounds = NormalizedRect(
                        left = block.leftNorm,
                        top = block.topNorm,
                        right = block.rightNorm,
                        bottom = block.bottomNorm,
                    ),
                    script = runCatching { OcrScript.valueOf(block.script) }.getOrDefault(OcrScript.LATIN),
                )
            },
            engineVersion = ocrEngineVersion,
            processedAtMs = processedAtMs,
        )
    }

    private companion object {
        const val TAG = "ScreenshotRepo"
        val categoryById = SmartCategory.entries.associateBy { it.collectionId }
    }
}

internal fun com.recall.app.core.database.dao.ScreenshotSummaryRow.toSummary(
    categories: List<SmartCategory> = emptyList(),
): ScreenshotSummary = ScreenshotSummary(
    id = id,
    thumbnailPath = thumbnailPath,
    sourceUri = sourceUri,
    mediaStatus = MediaStatus.valueOf(mediaStatus),
    indexingStatus = IndexingStatus.valueOf(indexingStatus),
    capturedAtMs = capturedAtMs,
    contentDateMs = contentDateMs,
    isFavorite = isFavorite,
    isSensitive = isSensitive,
    isDemo = isDemo,
    categories = categories,
    visualTags = visualTags.split(',').mapNotNull { it.trim().takeIf(String::isNotEmpty) },
    dominantColors = dominantColors.split(',').mapNotNull { it.trim().takeIf(String::isNotEmpty) },
    isVaulted = isVaulted,
)

internal fun ScreenshotEntity.toSummary(categories: List<SmartCategory> = emptyList()): ScreenshotSummary =
    ScreenshotSummary(
        id = id,
        thumbnailPath = thumbnailPath,
        sourceUri = sourceUri,
        mediaStatus = MediaStatus.valueOf(mediaStatus),
        indexingStatus = IndexingStatus.valueOf(indexingStatus),
        capturedAtMs = capturedAtMs,
        contentDateMs = contentDateMs,
        isFavorite = isFavorite,
        isSensitive = isSensitive,
        isDemo = isDemo,
        categories = categories,
        visualTags = visualTags.split(',').mapNotNull { it.trim().takeIf(String::isNotEmpty) },
        dominantColors = dominantColors.split(',').mapNotNull { it.trim().takeIf(String::isNotEmpty) },
        isVaulted = isVaulted,
    )

@Module
@InstallIn(SingletonComponent::class)
abstract class MediaModule {
    @Binds
    @Singleton
    abstract fun bindIngestionCoordinator(impl: MediaIngestionCoordinatorImpl): MediaIngestionCoordinator

    @Binds
    @Singleton
    abstract fun bindScreenshotRepository(impl: ScreenshotRepositoryImpl): ScreenshotRepository

    @Binds
    @Singleton
    abstract fun bindCollectionRepository(impl: CollectionRepositoryImpl): CollectionRepository

    @Binds
    @Singleton
    abstract fun bindMediaAutoSyncManager(impl: MediaAutoSyncManagerImpl): MediaAutoSyncManager

    @Binds
    @Singleton
    abstract fun bindVaultRepository(impl: VaultRepositoryImpl): VaultRepository

    @Binds
    @Singleton
    abstract fun bindBatchActionRepository(impl: BatchActionRepositoryImpl): BatchActionRepository
}
