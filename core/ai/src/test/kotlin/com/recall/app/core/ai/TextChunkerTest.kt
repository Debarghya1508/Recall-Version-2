package com.recall.app.core.ai

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import org.junit.Test

class TextChunkerTest {

    @Test
    fun `empty normalized text yields no chunks`() {
        val doc = OcrDocument(
            screenshotId = "s1",
            rawText = "   ",
            normalizedText = "   ",
            detectedScripts = emptySet(),
            blocks = emptyList(),
            engineVersion = 1,
            processedAtMs = 1L,
        )
        assertThat(TextChunker.buildChunks(doc)).isEmpty()
    }

    @Test
    fun `short single-block document returns summary chunk only`() {
        val doc = OcrDocument(
            screenshotId = "s1",
            rawText = "Paid 500 INR",
            normalizedText = "Paid 500 INR",
            detectedScripts = setOf(OcrScript.LATIN),
            blocks = listOf(makeBlock("b0", 0, "Paid 500 INR")),
            engineVersion = 1,
            processedAtMs = 1L,
        )

        val chunks = TextChunker.buildChunks(doc, maxCharsPerChunk = 200)
        assertThat(chunks).hasSize(1)
        assertThat(chunks.first().chunkIndex).isEqualTo(TextChunker.SCREENSHOT_SUMMARY_INDEX)
        assertThat(chunks.first().blockId).isNull()
        assertThat(chunks.first().text).isEqualTo("Paid 500 INR")
    }

    @Test
    fun `dense multi-block document produces block-anchored overlapping chunks within cap`() {
        val blocks = (0 until 20).map { idx ->
            makeBlock("b$idx", idx, "Block_$idx " + "token ".repeat(25))
        }
        val doc = OcrDocument(
            screenshotId = "s2",
            rawText = blocks.joinToString("\n") { it.text },
            normalizedText = blocks.joinToString("\n") { it.text },
            detectedScripts = setOf(OcrScript.LATIN),
            blocks = blocks,
            engineVersion = 1,
            processedAtMs = 1L,
        )

        val chunks = TextChunker.buildChunks(
            document = doc,
            maxCharsPerChunk = 300,
            overlapChars = 60,
            maxChunks = 5,
        )

        // 1 summary chunk (-1) + up to 5 block chunks
        assertThat(chunks.first().chunkIndex).isEqualTo(TextChunker.SCREENSHOT_SUMMARY_INDEX)
        val blockChunks = chunks.drop(1)
        assertThat(blockChunks).hasSize(5)
        assertThat(blockChunks.map { it.chunkIndex }).containsExactly(0, 1, 2, 3, 4).inOrder()
        assertThat(blockChunks.all { it.blockId != null }).isTrue()
    }

    private fun makeBlock(id: String, index: Int, text: String) = OcrBlock(
        id = id,
        screenshotId = "s",
        blockIndex = index,
        text = text,
        bounds = NormalizedRect(0f, 0f, 1f, 0.2f),
        script = OcrScript.LATIN,
    )
}
