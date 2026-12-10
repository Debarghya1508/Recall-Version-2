package com.recall.app.core.media

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.ai.TextChunker
import com.recall.app.core.ai.TextEmbedder
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.database.entity.OcrBlockEntity
import com.recall.app.core.database.entity.OcrDocumentEntity
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ScreenshotEmbeddingBuilderTest {

    private class FakeLogger : RecallLogger {
        override fun d(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, throwable: Throwable?) = Unit
        override fun e(tag: String, message: String, throwable: Throwable?) = Unit
    }

    private class FakeEmbedder(private val shouldFail: Boolean = false, override val modelVersion: Int = 2) :
        TextEmbedder {
        override val modelId: String = "fake-minilm"
        override val dimension: Int = 4

        override suspend fun embed(text: String): AppResult<FloatArray> = if (shouldFail) {
            AppResult.Failure(
                AppError.ModelError("missing"),
            )
        } else {
            AppResult.Success(floatArrayOf(3f, 4f, 0f, 0f))
        }

        override suspend fun embedBatch(texts: List<String>): AppResult<List<FloatArray>> = if (shouldFail) {
            AppResult.Failure(AppError.ModelError("missing"))
        } else {
            AppResult.Success(texts.map { floatArrayOf(3f, 4f, 0f, 0f) })
        }
    }

    @Test
    fun `buildEmbeddings normalizes and quantizes Int8 vectors with target model version`() = runTest {
        val builder = ScreenshotEmbeddingBuilder(FakeEmbedder(shouldFail = false, modelVersion = 3), FakeLogger())
        val doc = OcrDocument(
            screenshotId = "shot_1",
            rawText = "IRCTC PNR 4829104512 Delhi to Mumbai",
            normalizedText = "IRCTC PNR 4829104512 Delhi to Mumbai",
            detectedScripts = setOf(OcrScript.LATIN),
            blocks = emptyList(),
            engineVersion = 1,
            processedAtMs = 100L,
        )

        val result = builder.buildEmbeddings("shot_1", doc)
        assertThat(result.succeeded).isTrue()
        assertThat(result.appliedModelVersion).isEqualTo(3)
        assertThat(result.entities).hasSize(1)

        val entity = result.entities.first()
        assertThat(entity.chunkIndex).isEqualTo(TextChunker.SCREENSHOT_SUMMARY_INDEX)
        assertThat(entity.quantization).isEqualTo(ScreenshotEmbeddingBuilder.QUANTIZATION_INT8_L2)
        assertThat(entity.vectorBlob).hasLength(4)

        val reconstructed = VectorBlobCodec.dequantizeInt8(entity.vectorBlob, entity.scale)
        assertThat(reconstructed[0]).isWithin(0.02f).of(0.6f)
        assertThat(reconstructed[1]).isWithin(0.02f).of(0.8f)
    }

    @Test
    fun `buildEmbeddings returns version 0 when embedder fails so OCR stays intact`() = runTest {
        val builder = ScreenshotEmbeddingBuilder(FakeEmbedder(shouldFail = true, modelVersion = 3), FakeLogger())
        val doc = OcrDocument(
            screenshotId = "shot_2",
            rawText = "Receipt total 500",
            normalizedText = "Receipt total 500",
            detectedScripts = setOf(OcrScript.LATIN),
            blocks = emptyList(),
            engineVersion = 1,
            processedAtMs = 100L,
        )

        val result = builder.buildEmbeddings("shot_2", doc)
        assertThat(result.succeeded).isFalse()
        assertThat(result.appliedModelVersion).isEqualTo(0)
        assertThat(result.entities).isEmpty()
    }

    @Test
    fun `toDomainOcrDocument clamps out-of-range block bounds safely`() {
        val builder = ScreenshotEmbeddingBuilder(FakeEmbedder(), FakeLogger())
        val docEntity = OcrDocumentEntity(
            screenshotId = "shot_3",
            rawText = "Hello",
            normalizedText = "Hello",
            detectedScripts = "LATIN,UNKNOWN_SCRIPT",
            wordCount = 1,
            ocrEngineVersion = 1,
            processedAtMs = 50L,
        )
        val blockEntity = OcrBlockEntity(
            id = "b1",
            screenshotId = "shot_3",
            blockIndex = 0,
            text = "Hello",
            leftNorm = -0.1f,
            topNorm = 0.2f,
            rightNorm = 1.4f,
            bottomNorm = 0.1f,
            script = "INVALID",
            linesJson = null,
        )

        val domain = builder.toDomainOcrDocument(docEntity, listOf(blockEntity))
        assertThat(domain.detectedScripts).containsExactly(OcrScript.LATIN)
        assertThat(domain.blocks).hasSize(1)
        val bounds = domain.blocks.first().bounds
        assertThat(bounds.left).isEqualTo(0f)
        assertThat(bounds.right).isEqualTo(1f)
        assertThat(bounds.bottom).isAtLeast(bounds.top)
    }
}
