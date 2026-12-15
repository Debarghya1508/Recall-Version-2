package com.recall.app.core.media

import android.content.Context
import android.graphics.Bitmap
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.recall.app.core.ai.DocumentLayoutAnalyzer
import com.recall.app.core.ai.IndianMultilingualNormalizer
import com.recall.app.core.ai.OcrEngine
import com.recall.app.core.ai.PerceptualHasher
import com.recall.app.core.ai.VisualAnalysisResult
import com.recall.app.core.ai.VisualAnalyzer
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.dao.ScreenshotDao
import com.recall.app.core.database.entity.OcrBlockEntity
import com.recall.app.core.database.entity.OcrDocumentEntity
import com.recall.app.core.database.entity.ScreenshotEntity
import com.recall.app.core.database.entity.ScreenshotFtsEntity
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.IngestionStage
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.MemoryVectorChunk
import com.recall.app.core.model.ModelProvenance
import com.recall.app.core.model.OcrDocument
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

@HiltWorker
class IndexScreenshotWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val screenshotDao: ScreenshotDao,
    private val bitmapDecoder: SafeBitmapDecoder,
    private val ocrEngine: OcrEngine,
    private val perceptualHasher: PerceptualHasher,
    private val visualAnalyzer: VisualAnalyzer,
    private val postOcrCoordinator: PostOcrPipelineCoordinator,
    private val stageTracker: IngestionStageTracker,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(ioDispatcher) {
        val screenshotId = inputData.getString(KEY_SCREENSHOT_ID)
        val row = if (screenshotId != null) screenshotDao.findById(screenshotId) else null
        when {
            screenshotId == null -> Result.failure()
            row == null -> Result.success()
            stageTracker.isIndexingPaused() -> {
                logger.d(TAG, "Indexing paused; deferring screenshot=$screenshotId")
                Result.retry()
            }
            stageTracker.shouldThrottleForThermal() -> {
                logger.w(TAG, "Thermal throttle active; yielding screenshot=$screenshotId")
                Result.retry()
            }
            else -> runPipeline(row)
        }
    }

    private suspend fun runPipeline(row: ScreenshotEntity): Result {
        val screenshotId = row.id
        val operationId = id.toString()
        screenshotDao.updateIndexingStatus(screenshotId, IndexingStatus.PROCESSING.name, null)
        stageTracker.recordStage(screenshotId, IngestionStage.AUTHORIZED, operationId)

        var hashes: Pair<Long, Long>? = null
        var visual = VisualAnalysisResult()
        var visionPayload: Pair<ModelProvenance, List<MemoryVectorChunk>>? = null
        val ocrResult = indexingSemaphore.withPermit {
            val bitmap = decodeSafely(row) ?: return@withPermit null
            try {
                stageTracker.recordStage(screenshotId, IngestionStage.DECODED, operationId)
                hashes = runCatching {
                    perceptualHasher.computeDHash(bitmap) to perceptualHasher.computePHash(bitmap)
                }.getOrNull()
                visual = runCatching { visualAnalyzer.analyze(bitmap, screenshotId) }
                    .getOrElse { VisualAnalysisResult() }
                visionPayload = runCatching { postOcrCoordinator.buildOptionalVisionVectors(screenshotId, bitmap) }
                    .getOrNull()
                ocrEngine.recognize(bitmap, screenshotId)
            } finally {
                bitmap.recycle()
            }
        } ?: return Result.failure()

        return when (ocrResult) {
            is AppResult.Failure -> {
                val failStatus = if (ocrResult.error is AppError.ModelError) {
                    IndexingStatus.FAILED_MODEL
                } else {
                    IndexingStatus.FAILED_CORRUPT
                }
                stageTracker.recordRetry(screenshotId)
                screenshotDao.updateIndexingStatus(
                    id = screenshotId,
                    status = failStatus.name,
                    reason = ocrResult.error.message.take(120),
                )
                Result.failure()
            }
            is AppResult.Success -> {
                stageTracker.recordStage(screenshotId, IngestionStage.OCR_DONE, operationId)
                val layoutDoc = DocumentLayoutAnalyzer.analyze(ocrResult.value).document
                persistOcrSuccess(row, layoutDoc, hashes, visual, operationId, visionPayload)
                Result.success()
            }
        }
    }

    private suspend fun decodeSafely(row: ScreenshotEntity): Bitmap? {
        val bitmap = try {
            bitmapDecoder.decodeBoundedBitmap(row.privateMediaPath, row.sourceUri)
        } catch (sec: SecurityException) {
            logger.w(TAG, "URI permission revoked for screenshot=${row.id}", sec)
            screenshotDao.updateMediaAndIndexingStatus(
                id = row.id,
                mediaStatus = MediaStatus.MEDIA_UNAVAILABLE.name,
                indexingStatus = IndexingStatus.FAILED_CORRUPT.name,
                reason = "MEDIA_UNAVAILABLE",
            )
            return null
        } catch (io: IOException) {
            logger.e(TAG, "IO failure decoding screenshot=${row.id}", io)
            null
        } catch (arg: IllegalArgumentException) {
            logger.e(TAG, "Invalid image args for screenshot=${row.id}", arg)
            null
        }

        if (bitmap == null) {
            screenshotDao.updateMediaAndIndexingStatus(
                id = row.id,
                mediaStatus = MediaStatus.CORRUPT.name,
                indexingStatus = IndexingStatus.FAILED_CORRUPT.name,
                reason = "DECODE_FAILED",
            )
        }
        return bitmap
    }

    private suspend fun persistOcrSuccess(
        row: ScreenshotEntity,
        doc: OcrDocument,
        hashes: Pair<Long, Long>?,
        visual: VisualAnalysisResult,
        operationId: String,
        visionPayload: Pair<ModelProvenance, List<MemoryVectorChunk>>?,
    ) {
        val docEntity = OcrDocumentEntity(
            screenshotId = row.id,
            rawText = doc.rawText,
            normalizedText = doc.normalizedText,
            detectedScripts = doc.detectedScripts.joinToString(",") { it.name },
            wordCount = doc.normalizedText.split(Regex("""\s+""")).count { it.isNotBlank() },
            ocrEngineVersion = doc.engineVersion,
            processedAtMs = doc.processedAtMs,
            layoutType = doc.layoutType.name,
        )
        val blockEntities = doc.blocks.map { block ->
            OcrBlockEntity(
                id = block.id,
                screenshotId = row.id,
                blockIndex = block.blockIndex,
                text = block.text,
                leftNorm = block.bounds.left,
                topNorm = block.bounds.top,
                rightNorm = block.bounds.right,
                bottomNorm = block.bounds.bottom,
                script = block.script.name,
                linesJson = null,
                pageNumber = block.pageNumber,
                readingOrder = block.readingOrder,
                regionRole = block.regionRole.name,
            )
        }
        val ftsEntity = ScreenshotFtsEntity(
            screenshotId = row.id,
            normalizedText = IndianMultilingualNormalizer.buildFtsAugmentedText(doc.normalizedText),
            entityTokens = "",
            collectionLabels = "",
        )

        val stage = postOcrCoordinator.buildArtifacts(
            screenshotId = row.id,
            doc = doc,
            visualAnalysis = visual,
            onStage = { pipelineStage ->
                stageTracker.recordStage(row.id, pipelineStage, operationId)
            },
        )
        val embeddingResult = stage.embeddings
        val entityArtifacts = stage.entities
        val classification = stage.classification

        screenshotDao.commitIndexedArtifacts(
            screenshot = row.copy(
                indexingStatus = IndexingStatus.INDEXED.name,
                failureReason = null,
                ocrVersion = doc.engineVersion,
                embeddingModelVersion = embeddingResult.appliedModelVersion,
                contentDateMs = entityArtifacts.contentDateMs ?: row.contentDateMs,
                dhash = hashes?.first ?: row.dhash,
                phash = hashes?.second ?: row.phash,
                isSensitive = classification.isSensitive,
                visualTags = visual.visualLabels.joinToString(", "),
                dominantColors = visual.dominantColors.joinToString(", "),
                colorSignature = visual.colorSignature ?: row.colorSignature,
                pipelineStage = IngestionStage.PUBLISHED.name,
                operationId = operationId,
                stageUpdatedAtMs = stageTracker.currentEpochMs(),
            ),
            ocrDocument = docEntity,
            ocrBlocks = blockEntities,
            fts = ftsEntity.copy(
                entityTokens = entityArtifacts.ftsEntityTokens,
                collectionLabels = classification.ftsCollectionLabels,
                visualTokens = stage.ftsVisualTokens,
            ),
            embeddings = embeddingResult.entities,
            entities = entityArtifacts.rows,
            categories = classification.crossRefsToInsert,
        )
        postOcrCoordinator.publishVectorsAndFollowUp(row.id, doc, stage, visionPayload)
    }

    companion object {
        const val KEY_SCREENSHOT_ID = "screenshot_id"
        const val WORK_TAG_INDEXING = "recall_indexing"
        private const val TAG = "IndexScreenshotWorker"

        // Serialize heavy hardware JPEG decoding & ML Kit vision inference to avoid native heap spikes.
        private val indexingSemaphore = Semaphore(permits = 1)
    }
}
