package com.recall.app.core.ai

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.BlockRegionRole
import com.recall.app.core.model.DocumentLayoutType
import com.recall.app.core.model.ModelLicenseStatus
import com.recall.app.core.model.MultimodalModelManifest
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Test

class MultimodalAndDocumentLayoutTest {

    private val noOpLogger = object : RecallLogger {
        override fun d(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, throwable: Throwable?) = Unit
        override fun e(tag: String, message: String, throwable: Throwable?) = Unit
    }

    @Test
    fun `document layout analyzer classifies all supported layouts, reading order, and field provenance`() {
        val invoiceBlocks = listOf(
            OcrBlock(
                id = "b2",
                screenshotId = "inv_1",
                blockIndex = 0,
                text = "Rs. 1,485.00",
                bounds = NormalizedRect(0.65f, 0.72f, 0.92f, 0.78f),
                script = OcrScript.LATIN,
            ),
            OcrBlock(
                id = "b0",
                screenshotId = "inv_1",
                blockIndex = 1,
                text = "TAX INVOICE #INV-409",
                bounds = NormalizedRect(0.08f, 0.06f, 0.75f, 0.12f),
                script = OcrScript.LATIN,
            ),
            OcrBlock(
                id = "b1",
                screenshotId = "inv_1",
                blockIndex = 2,
                text = "Total Paid: Rs. 1,485.00\nGST No: 29ABCDE1234F1Z5",
                bounds = NormalizedRect(0.08f, 0.71f, 0.58f, 0.80f),
                script = OcrScript.LATIN,
            ),
        )
        val invoiceDoc = OcrDocument(
            screenshotId = "inv_1",
            rawText = invoiceBlocks.joinToString("\n") { it.text },
            normalizedText = invoiceBlocks.joinToString("\n") { it.text },
            detectedScripts = setOf(OcrScript.LATIN),
            blocks = invoiceBlocks,
            engineVersion = 1,
            processedAtMs = 1_000L,
        )

        val analyzed = DocumentLayoutAnalyzer.analyze(invoiceDoc, pageNumber = 2)
        assertThat(analyzed.document.layoutType).isEqualTo(DocumentLayoutType.RECEIPT_INVOICE)
        // Reading order restores top header (b0) before lower left band (b1) then lower right (b2).
        assertThat(analyzed.document.blocks.map { it.id }).containsExactly("b0", "b1", "b2").inOrder()
        assertThat(analyzed.document.blocks[0].regionRole).isEqualTo(BlockRegionRole.HEADER)
        assertThat(analyzed.document.blocks[0].pageNumber).isEqualTo(2)
        assertThat(analyzed.document.blocks[1].regionRole).isEqualTo(BlockRegionRole.TOTAL_SUMMARY)
        assertThat(analyzed.fieldPairs.map { it.label to it.value })
            .containsExactly("Total Paid" to "Rs. 1,485.00", "GST No" to "29ABCDE1234F1Z5")
        assertThat(analyzed.fieldPairs.first().provenance.blockId).isEqualTo("b1")
        assertThat(analyzed.fieldPairs.first().provenance.pageNumber).isEqualTo(2)

        assertThat(
            DocumentLayoutAnalyzer.classifyLayoutType(
                "IRCTC Booking PNR: 4829104756 Seat B2 Train No 12002",
                emptyList(),
            ),
        ).isEqualTo(DocumentLayoutType.TICKET_BOARDING_PASS)
        assertThat(
            DocumentLayoutAnalyzer.classifyLayoutType(
                "Semester Hall Ticket Roll No 21045 Examination Schedule",
                emptyList(),
            ),
        ).isEqualTo(DocumentLayoutType.EXAM_NOTICE)
        assertThat(
            DocumentLayoutAnalyzer.classifyLayoutType(
                "University Official Transcript CGPA 9.14 Assignment",
                emptyList(),
            ),
        ).isEqualTo(DocumentLayoutType.ACADEMIC_DOCUMENT)
        assertThat(
            DocumentLayoutAnalyzer.classifyLayoutType(
                "MRP 1999 In Stock Rating 4.6 Add to Cart Delivery by Friday",
                emptyList(),
            ),
        ).isEqualTo(DocumentLayoutType.PRODUCT_INFO)
        assertThat(
            DocumentLayoutAnalyzer.classifyLayoutType("Online | Hey see you at 10:30 am Type a message", emptyList()),
        ).isEqualTo(DocumentLayoutType.CONVERSATION)
        assertThat(
            DocumentLayoutAnalyzer.classifyLayoutType("Item | Qty | Price | Amount", emptyList()),
        ).isEqualTo(DocumentLayoutType.STRUCTURED_TABLE)
    }

    @Test
    fun `text chunker enforces unicode grapheme-safe slicing and page boundaries`() {
        val indicClustered = "परीक्षा शुल्क ₹1,500 जमा करें। 🎉👍🏽"
        val prefix = TextChunker.safePrefix(indicClustered, maxCodeUnits = 10)
        // Must not leave trailing lone high surrogate or split halfway through surrogate pair.
        assertThat(Character.isHighSurrogate(prefix.last())).isFalse()

        val emojiSeq = "Hello 👋🏽 World 🚀✅"
        val emojiCut = TextChunker.safePrefix(emojiSeq, maxCodeUnits = 7)
        assertThat(emojiCut.none { it.isHighSurrogate() && emojiCut.indexOf(it) == emojiCut.lastIndex }).isTrue()

        val multiPageDoc = OcrDocument(
            screenshotId = "pdf_1",
            rawText = "Page one financial summary\nPage two invoice rows",
            normalizedText = "Page one financial summary\nPage two invoice rows",
            detectedScripts = setOf(OcrScript.LATIN),
            blocks = listOf(
                OcrBlock(
                    id = "p1_b0",
                    screenshotId = "pdf_1",
                    blockIndex = 0,
                    text = "Page one financial summary",
                    bounds = NormalizedRect(0.1f, 0.1f, 0.9f, 0.2f),
                    script = OcrScript.LATIN,
                    pageNumber = 1,
                    readingOrder = 0,
                ),
                OcrBlock(
                    id = "p2_b0",
                    screenshotId = "pdf_1",
                    blockIndex = 1,
                    text = "Page two invoice rows",
                    bounds = NormalizedRect(0.1f, 0.1f, 0.9f, 0.2f),
                    script = OcrScript.LATIN,
                    pageNumber = 2,
                    readingOrder = 1,
                ),
            ),
            engineVersion = 1,
            processedAtMs = 1_000L,
        )
        val chunks = TextChunker.buildChunks(multiPageDoc, maxCharsPerChunk = 100, overlapChars = 20)
        val bodyChunks = chunks.filter { it.chunkIndex >= 0 }
        assertThat(bodyChunks.map { it.pageNumber }).containsExactly(1, 2).inOrder()
    }

    @Test
    fun `model registry blocks non-commercial weights and dual encoder fails gracefully when pack missing`() = runTest {
        val dir = Files.createTempDirectory("recall_vis_test").toFile()
        try {
            val nonCommercial = MultimodalModelManifest(
                modelId = "clip-nc",
                modelVersion = 1,
                dimension = 512,
                licenseSpdx = "CC-BY-NC-4.0",
                licenseStatus = ModelLicenseStatus.NON_COMMERCIAL_PROHIBITED,
                imageInputSizePx = 224,
                maxTextTokens = 77,
                quantization = "INT8",
                visionAssetFileName = "v.tflite",
                textAssetFileName = "t.tflite",
                sha256 = "",
            )
            val dummyFile = File(dir, "v.tflite").apply { writeText("fake") }
            val licenseErr = ModelLicenseRegistry.validateForLoading(nonCommercial, dummyFile)
            assertThat(licenseErr).isNotNull()
            assertThat(licenseErr?.message).contains("non-commercial")

            val encoder = LiteRtClipDualEncoder(dir, Dispatchers.Default, noOpLogger)
            assertThat(encoder.isModelInstalled()).isFalse()
            assertThat(encoder.activeProvenance()).isNull()
            val queryRes = encoder.embedTextQuery("mountains and a lake")
            assertThat(queryRes).isInstanceOf(AppResult.Failure::class.java)
            assertThat((queryRes as AppResult.Failure).error).isInstanceOf(AppError.ModelError::class.java)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `vision preprocessor normalizes rgb pixels to signed unit range and dominant color detects dark warning`() {
        val buf = VisionPreprocessor.rgbPixelsToNormalizedTensor(
            intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF0000.toInt(), 0xFF000000.toInt()),
            imageSize = 2,
        )
        assertThat(buf.getFloat()).isWithin(1e-5f).of(-1.0f) // pixel 0 R
        assertThat(buf.getFloat()).isWithin(1e-5f).of(-1.0f) // pixel 0 G
        assertThat(buf.getFloat()).isWithin(1e-5f).of(-1.0f) // pixel 0 B
        assertThat(buf.getFloat()).isWithin(1e-5f).of(1.0f) // pixel 1 R

        val w = 24
        val h = 24
        val darkWarningPixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (x in 6..17 && y in 8..15) 0xFFDC2626.toInt() else 0xFF0A0A0C.toInt()
        }
        val colors = DominantColorAnalyzer.analyzePixels(darkWarningPixels, w, h)
        assertThat(colors.dominantColors).containsAtLeast("Red", "Black")
    }
}
