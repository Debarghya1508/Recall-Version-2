package com.recall.app.core.ai

import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrScript
import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min

/**
 * Normalizes OCR text for indexing and search while preserving raw text for display.
 */
object OcrTextNormalizer {
    private val multiSpaceRegex = Regex("""[ \t\u00A0]+""")
    private val multiNewlineRegex = Regex("""\n{3,}""")

    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        return nfkc
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .lines()
            .joinToString("\n") { line ->
                line.replace(multiSpaceRegex, " ").trim()
            }
            .replace(multiNewlineRegex, "\n\n")
            .trim()
    }

    fun containsDevanagari(text: String): Boolean = text.any { ch -> ch in '\u0900'..'\u097F' }

    fun containsBengali(text: String): Boolean = text.any { ch -> ch in '\u0980'..'\u09FF' }

    fun countWords(text: String): Int {
        if (text.isBlank()) return 0
        return text.trim().split(Regex("""\s+""")).count { it.isNotBlank() }
    }
}

/**
 * Merges blocks from Latin and Devanagari ML Kit recognizers by deduplicating high-IoU boxes.
 */
object OcrBlockMerger {

    fun merge(
        latinBlocks: List<OcrBlock>,
        devanagariBlocks: List<OcrBlock>,
        iouThreshold: Float = 0.55f,
    ): List<OcrBlock> {
        if (devanagariBlocks.isEmpty()) return sortReadingOrder(latinBlocks)
        if (latinBlocks.isEmpty()) return sortReadingOrder(devanagariBlocks)

        val result = mutableListOf<OcrBlock>()
        val usedDevIndices = mutableSetOf<Int>()

        for (latin in latinBlocks) {
            val bestIdx = findBestOverlappingIndex(latin.bounds, devanagariBlocks, usedDevIndices, iouThreshold)
            if (bestIdx >= 0) {
                usedDevIndices.add(bestIdx)
                val dev = devanagariBlocks[bestIdx]
                val chosen = if (OcrTextNormalizer.containsDevanagari(dev.text)) {
                    dev.copy(script = OcrScript.DEVANAGARI)
                } else {
                    latin
                }
                result.add(chosen)
            } else {
                result.add(latin)
            }
        }

        devanagariBlocks.forEachIndexed { idx, dev ->
            if (idx !in usedDevIndices && dev.text.isNotBlank()) {
                result.add(dev)
            }
        }

        return sortReadingOrder(result).mapIndexed { idx, block ->
            block.copy(blockIndex = idx)
        }
    }

    private fun findBestOverlappingIndex(
        target: NormalizedRect,
        candidates: List<OcrBlock>,
        usedIndices: Set<Int>,
        iouThreshold: Float,
    ): Int {
        var bestIdx = -1
        var bestIoU = iouThreshold
        candidates.forEachIndexed { idx, candidate ->
            if (idx !in usedIndices) {
                val iou = computeIoU(target, candidate.bounds)
                if (iou >= bestIoU) {
                    bestIoU = iou
                    bestIdx = idx
                }
            }
        }
        return bestIdx
    }

    fun computeIoU(a: NormalizedRect, b: NormalizedRect): Float {
        val interLeft = max(a.left, b.left)
        val interTop = max(a.top, b.top)
        val interRight = min(a.right, b.right)
        val interBottom = min(a.bottom, b.bottom)
        if (interRight <= interLeft || interBottom <= interTop) return 0f

        val interArea = (interRight - interLeft) * (interBottom - interTop)
        val areaA = (a.right - a.left) * (a.bottom - a.top)
        val areaB = (b.right - b.left) * (b.bottom - b.top)
        val union = areaA + areaB - interArea
        return if (union <= 0f) 0f else interArea / union
    }

    fun clampNormalizedRect(
        leftPx: Int,
        topPx: Int,
        rightPx: Int,
        bottomPx: Int,
        imageWidth: Int,
        imageHeight: Int,
    ): NormalizedRect {
        if (imageWidth <= 0 || imageHeight <= 0) {
            return NormalizedRect(0f, 0f, 1f, 1f)
        }
        val l = (leftPx.toFloat() / imageWidth).coerceIn(0f, 1f)
        val t = (topPx.toFloat() / imageHeight).coerceIn(0f, 1f)
        val r = (rightPx.toFloat() / imageWidth).coerceIn(l, 1f)
        val b = (bottomPx.toFloat() / imageHeight).coerceIn(t, 1f)
        return NormalizedRect(left = l, top = t, right = r, bottom = b)
    }

    private fun sortReadingOrder(blocks: List<OcrBlock>): List<OcrBlock> = blocks.sortedWith(
        compareBy<OcrBlock> { (it.bounds.top * 20).toInt() }.thenBy { it.bounds.left },
    )
}
