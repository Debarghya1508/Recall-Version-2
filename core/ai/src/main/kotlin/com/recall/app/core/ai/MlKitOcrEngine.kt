package com.recall.app.core.ai

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.recall.app.core.common.InferenceDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Offline on-device OCR using bundled Google ML Kit Text Recognition v2 (Latin + Devanagari).
 * Bengali and other unsupported scripts are explicitly excluded per ADR-005.
 */
@Singleton
class MlKitOcrEngine @Inject constructor(
    @InferenceDispatcher private val inferenceDispatcher: CoroutineDispatcher,
    private val timeProvider: TimeProvider,
    private val logger: RecallLogger,
) : OcrEngine {

    override val engineVersion: Int = ENGINE_VERSION
    override val supportedScripts: Set<OcrScript> = setOf(OcrScript.LATIN, OcrScript.DEVANAGARI)

    private val latinRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val devanagariRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }

    override suspend fun recognize(bitmap: Bitmap, screenshotId: String): AppResult<OcrDocument> =
        withContext(inferenceDispatcher) {
            runCatching {
                val inputImage = InputImage.fromBitmap(bitmap, 0)
                val latinResult = latinRecognizer.process(inputImage).awaitResult()
                val devResult = devanagariRecognizer.process(inputImage).awaitResult()

                val width = bitmap.width
                val height = bitmap.height

                val latinBlocks = latinResult.toOcrBlocks(screenshotId, OcrScript.LATIN, width, height)
                val devBlocks = devResult.toOcrBlocks(screenshotId, OcrScript.DEVANAGARI, width, height)

                val mergedBlocks = OcrBlockMerger.merge(latinBlocks, devBlocks)
                val rawText = mergedBlocks.joinToString("\n\n") { it.text }.trim()
                val normalizedText = OcrTextNormalizer.normalize(rawText)
                val scripts = buildSet {
                    if (mergedBlocks.any { it.script == OcrScript.LATIN }) add(OcrScript.LATIN)
                    if (mergedBlocks.any {
                            it.script == OcrScript.DEVANAGARI ||
                                OcrTextNormalizer.containsDevanagari(it.text)
                        }
                    ) {
                        add(OcrScript.DEVANAGARI)
                    }
                }

                OcrDocument(
                    screenshotId = screenshotId,
                    rawText = rawText,
                    normalizedText = normalizedText,
                    detectedScripts = scripts,
                    blocks = mergedBlocks,
                    engineVersion = engineVersion,
                    processedAtMs = timeProvider.nowEpochMs(),
                )
            }.fold(
                onSuccess = { AppResult.Success(it) },
                onFailure = { error ->
                    logger.e(TAG, "Offline OCR failed for screenshot=$screenshotId", error)
                    AppResult.Failure(
                        AppError.ModelError("OCR recognition failed: ${error.javaClass.simpleName}"),
                    )
                },
            )
        }

    private fun Text.toOcrBlocks(
        screenshotId: String,
        defaultScript: OcrScript,
        imageWidth: Int,
        imageHeight: Int,
    ): List<OcrBlock> {
        return textBlocks.mapIndexedNotNull { idx, block ->
            val blockText = block.text.trim()
            if (blockText.isEmpty()) return@mapIndexedNotNull null
            val box = block.boundingBox ?: return@mapIndexedNotNull null
            val rect = OcrBlockMerger.clampNormalizedRect(
                leftPx = box.left,
                topPx = box.top,
                rightPx = box.right,
                bottomPx = box.bottom,
                imageWidth = imageWidth,
                imageHeight = imageHeight,
            )
            val script = if (OcrTextNormalizer.containsDevanagari(blockText)) {
                OcrScript.DEVANAGARI
            } else {
                defaultScript
            }
            OcrBlock(
                id = UUID.randomUUID().toString(),
                screenshotId = screenshotId,
                blockIndex = idx,
                text = blockText,
                bounds = rect,
                script = script,
            )
        }
    }

    private companion object {
        const val TAG = "MlKitOcrEngine"
        const val ENGINE_VERSION = 1
    }
}

internal suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { result ->
        if (continuation.isActive) continuation.resume(result)
    }
    addOnFailureListener { exception ->
        if (continuation.isActive) continuation.resumeWithException(exception)
    }
    addOnCanceledListener {
        continuation.cancel()
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AiModule {
    @Binds
    @Singleton
    abstract fun bindOcrEngine(impl: MlKitOcrEngine): OcrEngine

    @Binds
    @Singleton
    abstract fun bindTextEmbedder(impl: LiteRtTextEmbedder): TextEmbedder

    @Binds
    @Singleton
    abstract fun bindPerceptualHasher(impl: AndroidPerceptualHasher): PerceptualHasher

    @Binds
    @Singleton
    abstract fun bindVisualAnalyzer(impl: MlKitVisionAnalyzer): VisualAnalyzer

    @Binds
    @Singleton
    abstract fun bindVisionEmbeddingProvider(impl: LiteRtClipDualEncoder): VisionEmbeddingProvider
}
