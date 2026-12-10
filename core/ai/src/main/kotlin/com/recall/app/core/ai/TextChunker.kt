package com.recall.app.core.ai

import com.recall.app.core.model.OcrDocument

/**
 * Splits dense OCR documents into block-aligned overlapping chunks so long screenshots
 * preserve semantic recall beyond a single 256-token model window.
 */
object TextChunker {

    data class TextChunk(val chunkIndex: Int, val blockId: String?, val text: String)

    fun buildChunks(
        document: OcrDocument,
        maxCharsPerChunk: Int = DEFAULT_MAX_CHARS_PER_CHUNK,
        overlapChars: Int = DEFAULT_OVERLAP_CHARS,
        maxChunks: Int = DEFAULT_MAX_CHUNKS,
    ): List<TextChunk> {
        val normalized = document.normalizedText.trim()
        if (normalized.isEmpty()) return emptyList()

        // Always keep chunkIndex = -1 as screenshot-level summary text (capped cleanly).
        val chunks = mutableListOf(
            TextChunk(
                chunkIndex = SCREENSHOT_SUMMARY_INDEX,
                blockId = null,
                text = normalized.take(maxCharsPerChunk),
            ),
        )

        if (normalized.length <= maxCharsPerChunk && document.blocks.size <= 1) {
            return chunks
        }

        val blocks = document.blocks.filter { it.text.isNotBlank() }
        if (blocks.isEmpty()) {
            appendSlidingWindowChunks(normalized, maxCharsPerChunk, overlapChars, maxChunks, chunks)
        } else {
            appendBlockChunks(blocks, maxCharsPerChunk, overlapChars, maxChunks, chunks)
        }
        return chunks
    }

    private fun appendBlockChunks(
        blocks: List<com.recall.app.core.model.OcrBlock>,
        maxCharsPerChunk: Int,
        overlapChars: Int,
        maxChunks: Int,
        out: MutableList<TextChunk>,
    ) {
        val currentText = StringBuilder()
        var currentAnchorBlockId: String? = null
        var chunkIdx = 0

        for (block in blocks) {
            val blockText = block.text.trim()
            val exceedsBudget = currentText.isNotEmpty() &&
                currentText.length + blockText.length + 1 > maxCharsPerChunk
            if (exceedsBudget) {
                out.add(TextChunk(chunkIdx++, currentAnchorBlockId, currentText.toString().trim()))
                if (chunkIdx >= maxChunks) return
                val carry = currentText.toString().takeLast(overlapChars)
                currentText.clear()
                if (carry.isNotBlank()) currentText.append(carry).append('\n')
                currentAnchorBlockId = block.id
            }
            if (currentAnchorBlockId == null) currentAnchorBlockId = block.id
            if (currentText.isNotEmpty()) currentText.append('\n')
            currentText.append(blockText)
        }

        if (chunkIdx < maxChunks && currentText.isNotBlank()) {
            out.add(TextChunk(chunkIdx, currentAnchorBlockId, currentText.toString().trim()))
        }
    }

    private fun appendSlidingWindowChunks(
        text: String,
        maxChars: Int,
        overlap: Int,
        maxChunks: Int,
        out: MutableList<TextChunk>,
    ) {
        val step = (maxChars - overlap).coerceAtLeast(1)
        var start = 0
        var idx = 0
        while (start < text.length && idx < maxChunks) {
            val end = (start + maxChars).coerceAtMost(text.length)
            out.add(TextChunk(idx++, null, text.substring(start, end)))
            if (end == text.length) break
            start += step
        }
    }

    const val SCREENSHOT_SUMMARY_INDEX = -1
    const val DEFAULT_MAX_CHARS_PER_CHUNK = 700
    const val DEFAULT_OVERLAP_CHARS = 120
    const val DEFAULT_MAX_CHUNKS = 8
}
