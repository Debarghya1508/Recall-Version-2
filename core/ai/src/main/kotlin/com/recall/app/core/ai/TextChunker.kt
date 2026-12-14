package com.recall.app.core.ai

import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrDocument
import java.text.BreakIterator
import java.util.Locale

/**
 * Splits dense OCR documents and multi-page records into reading-order-aligned, overlapping chunks
 * using Unicode grapheme-cluster-safe boundaries (never bisecting emojis, surrogate pairs, or
 * Indic combining vowel/virama clusters) while preserving page-aware provenance.
 */
object TextChunker {

    data class TextChunk(val chunkIndex: Int, val blockId: String?, val text: String, val pageNumber: Int = 1)

    fun buildChunks(
        document: OcrDocument,
        maxCharsPerChunk: Int = DEFAULT_MAX_CHARS_PER_CHUNK,
        overlapChars: Int = DEFAULT_OVERLAP_CHARS,
        maxChunks: Int = DEFAULT_MAX_CHUNKS,
    ): List<TextChunk> {
        val normalized = document.normalizedText.trim()
        if (normalized.isEmpty()) return emptyList()

        val firstPage = document.blocks.minOfOrNull { it.pageNumber } ?: 1
        // Always keep chunkIndex = -1 as screenshot/document-level summary text.
        val chunks = mutableListOf(
            TextChunk(
                chunkIndex = SCREENSHOT_SUMMARY_INDEX,
                blockId = null,
                text = safePrefix(normalized, maxCharsPerChunk),
                pageNumber = firstPage,
            ),
        )

        val validBlocks = document.blocks
            .filter { it.text.isNotBlank() }
            .sortedWith(compareBy<OcrBlock> { it.pageNumber }.thenBy { it.readingOrder }.thenBy { it.blockIndex })
        if (normalized.length <= maxCharsPerChunk && validBlocks.size <= 1) {
            return chunks
        }

        if (validBlocks.isEmpty()) {
            appendSlidingWindowChunks(normalized, firstPage, maxCharsPerChunk, overlapChars, maxChunks, chunks)
        } else {
            appendPageAndBlockChunks(validBlocks, maxCharsPerChunk, overlapChars, maxChunks, chunks)
        }
        return chunks
    }

    /**
     * Truncates [text] to at most [maxCodeUnits] UTF-16 code units without splitting surrogate
     * pairs or combining grapheme clusters.
     */
    fun safePrefix(text: String, maxCodeUnits: Int): String {
        if (maxCodeUnits <= 0 || text.isEmpty()) return ""
        if (text.length <= maxCodeUnits) return text

        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text)
        var boundary = iterator.preceding((maxCodeUnits + 1).coerceAtMost(text.length))
        if (boundary == BreakIterator.DONE || boundary <= 0) {
            boundary = maxCodeUnits.coerceAtMost(text.length)
            while (boundary > 0 && Character.isLowSurrogate(text[boundary])) {
                boundary--
            }
        }
        return text.substring(0, boundary)
    }

    /**
     * Takes the trailing overlap segment of up to [maxCodeUnits] UTF-16 code units aligned to
     * valid grapheme-cluster boundaries.
     */
    fun safeOverlapSuffix(text: String, maxCodeUnits: Int): String {
        if (maxCodeUnits <= 0 || text.isEmpty()) return ""
        if (text.length <= maxCodeUnits) return text

        val targetStart = text.length - maxCodeUnits
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text)
        var boundary = iterator.following((targetStart - 1).coerceAtLeast(0))
        if (boundary == BreakIterator.DONE || boundary >= text.length) {
            boundary = targetStart
            while (boundary < text.length && Character.isLowSurrogate(text[boundary])) {
                boundary++
            }
        }
        return text.substring(boundary).trimStart()
    }

    private fun appendPageAndBlockChunks(
        blocks: List<OcrBlock>,
        maxCharsPerChunk: Int,
        overlapChars: Int,
        maxChunks: Int,
        out: MutableList<TextChunk>,
    ) {
        val currentText = StringBuilder()
        var currentAnchorBlockId: String? = null
        var currentPage = blocks.first().pageNumber
        var chunkIdx = 0

        for (block in blocks) {
            val blockText = block.text.trim()
            val pageChanged = block.pageNumber != currentPage && currentText.isNotEmpty()
            val exceedsBudget = currentText.isNotEmpty() &&
                currentText.length + blockText.length + 1 > maxCharsPerChunk

            if (pageChanged || exceedsBudget) {
                out.add(TextChunk(chunkIdx++, currentAnchorBlockId, currentText.toString().trim(), currentPage))
                if (chunkIdx >= maxChunks) return
                val carry = if (pageChanged) "" else safeOverlapSuffix(currentText.toString(), overlapChars)
                currentText.clear()
                if (carry.isNotBlank()) currentText.append(carry).append('\n')
                currentAnchorBlockId = block.id
                currentPage = block.pageNumber
            }
            if (currentAnchorBlockId == null) {
                currentAnchorBlockId = block.id
                currentPage = block.pageNumber
            }
            if (currentText.isNotEmpty()) currentText.append('\n')
            currentText.append(blockText)
        }

        if (chunkIdx < maxChunks && currentText.isNotBlank()) {
            out.add(TextChunk(chunkIdx, currentAnchorBlockId, currentText.toString().trim(), currentPage))
        }
    }

    private fun appendSlidingWindowChunks(
        text: String,
        pageNumber: Int,
        maxChars: Int,
        overlap: Int,
        maxChunks: Int,
        out: MutableList<TextChunk>,
    ) {
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text)
        var start = 0
        var idx = 0
        var hasMore = text.isNotEmpty()
        while (hasMore && start < text.length && idx < maxChunks) {
            val slice = safePrefix(text.substring(start), maxChars)
            val end = start + slice.length
            if (slice.isEmpty() || end >= text.length) {
                if (slice.isNotEmpty()) out.add(TextChunk(idx++, null, slice, pageNumber))
                hasMore = false
            } else {
                out.add(TextChunk(idx++, null, slice, pageNumber))
                val overlapSlice = safeOverlapSuffix(slice, overlap)
                val nextStart = (end - overlapSlice.length).coerceAtLeast(start + 1)
                start = if (iterator.isBoundary(nextStart)) nextStart else end
            }
        }
    }

    const val SCREENSHOT_SUMMARY_INDEX = -1
    const val DEFAULT_MAX_CHARS_PER_CHUNK = 700
    const val DEFAULT_OVERLAP_CHARS = 120
    const val DEFAULT_MAX_CHUNKS = 12
}
