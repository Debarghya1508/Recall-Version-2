package com.recall.app.core.ai

import com.recall.app.core.model.BlockRegionRole
import com.recall.app.core.model.DocumentFieldPair
import com.recall.app.core.model.DocumentLayoutType
import com.recall.app.core.model.MemoryArtifactProvenance
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrDocument
import java.util.Locale
import kotlin.math.abs

/**
 * Deterministic layout-aware document analyzer restoring reading order, classifying document types
 * (receipts, tickets, academic docs, exam notices, product listings, conversations, tables),
 * tagging block roles, and extracting provenance-bound key-value fields without fabrication.
 */
object DocumentLayoutAnalyzer {

    private const val HORIZONTAL_BAND_TOLERANCE = 0.028f
    private const val HEADER_CUTOFF_Y = 0.16f
    private const val FOOTER_START_Y = 0.88f

    data class LayoutAnalysisResult(val document: OcrDocument, val fieldPairs: List<DocumentFieldPair>)

    fun analyze(document: OcrDocument, pageNumber: Int = 1): LayoutAnalysisResult {
        if (document.blocks.isEmpty()) {
            val layoutType = classifyLayoutType(document.normalizedText, emptyList())
            return LayoutAnalysisResult(document = document.copy(layoutType = layoutType), fieldPairs = emptyList())
        }

        val orderedBlocks = restoreReadingOrder(document.blocks)
        val layoutType = classifyLayoutType(document.normalizedText, orderedBlocks)
        val taggedBlocks = orderedBlocks.mapIndexed { idx, block ->
            val role = inferRegionRole(block, layoutType)
            block.copy(
                pageNumber = pageNumber,
                readingOrder = idx,
                regionRole = role,
            )
        }
        val fields = extractProvenanceFields(document.screenshotId, taggedBlocks)

        return LayoutAnalysisResult(
            document = document.copy(
                blocks = taggedBlocks,
                layoutType = layoutType,
            ),
            fieldPairs = fields,
        )
    }

    internal fun restoreReadingOrder(blocks: List<OcrBlock>): List<OcrBlock> {
        if (blocks.size <= 1) return blocks
        val sortedByY = blocks.sortedBy { it.bounds.top }
        val bands = mutableListOf<MutableList<OcrBlock>>()
        for (block in sortedByY) {
            val lastBand = bands.lastOrNull()
            if (lastBand != null && abs(block.bounds.top - lastBand.first().bounds.top) <= HORIZONTAL_BAND_TOLERANCE) {
                lastBand.add(block)
            } else {
                bands.add(mutableListOf(block))
            }
        }
        return bands.flatMap { band -> band.sortedBy { it.bounds.left } }
    }

    internal fun classifyLayoutType(normalizedText: String, blocks: List<OcrBlock>): DocumentLayoutType =
        LayoutClassifierRules.classify(normalizedText, blocks)

    private fun inferRegionRole(block: OcrBlock, layoutType: DocumentLayoutType): BlockRegionRole {
        val lower = block.text.lowercase(Locale.ROOT)
        return when {
            TOTAL_REGEX.containsMatchIn(lower) -> BlockRegionRole.TOTAL_SUMMARY
            layoutType == DocumentLayoutType.CONVERSATION && LayoutClassifierRules.isChatBubbleGeometry(block) ->
                BlockRegionRole.CHAT_BUBBLE
            layoutType == DocumentLayoutType.STRUCTURED_TABLE || block.text.contains('|') ->
                BlockRegionRole.TABLE_ROW
            KEY_VALUE_REGEX.matches(block.text.trim()) -> BlockRegionRole.KEY_VALUE
            block.bounds.bottom <= HEADER_CUTOFF_Y -> BlockRegionRole.HEADER
            block.bounds.top >= FOOTER_START_Y -> BlockRegionRole.FOOTER
            else -> BlockRegionRole.BODY
        }
    }

    private fun extractProvenanceFields(memoryId: String, blocks: List<OcrBlock>): List<DocumentFieldPair> {
        val out = mutableListOf<DocumentFieldPair>()
        for (block in blocks) {
            block.text.lineSequence().forEach { line ->
                val match = KEY_VALUE_REGEX.matchEntire(line.trim()) ?: return@forEach
                val label = match.groupValues[1].trim()
                val value = match.groupValues[2].trim()
                if (label.length in 2..36 && value.isNotBlank() && !UNREADABLE_PLACEHOLDER_REGEX.matches(value)) {
                    out += DocumentFieldPair(
                        label = label,
                        value = value,
                        provenance = MemoryArtifactProvenance(
                            memoryId = memoryId,
                            blockId = block.id,
                            pageNumber = block.pageNumber,
                            bounds = block.bounds,
                        ),
                    )
                }
            }
        }
        return out
    }

    private val TOTAL_REGEX = Regex("""\b(grand\s+total|total\s+paid|total\s+amount|net\s+payable|amount\s+paid)\b""")
    private val KEY_VALUE_REGEX = Regex("""^([A-Za-z][A-Za-z0-9\s/().-]{1,34})\s*[:\-]\s*(.+)$""")
    private val UNREADABLE_PLACEHOLDER_REGEX = Regex("""^[?\-._*#\s]+$""")
}

private object LayoutClassifierRules {
    private const val HORIZONTAL_BAND_TOLERANCE = 0.028f
    private const val HEADER_CUTOFF_Y = 0.16f
    private const val FOOTER_START_Y = 0.88f
    private val CHAT_TIME_REGEX = Regex("""\b\d{1,2}:\d{2}\s*(?:am|pm)?\b""")

    fun classify(normalizedText: String, blocks: List<OcrBlock>): DocumentLayoutType {
        val lower = normalizedText.lowercase(Locale.ROOT)
        return when {
            isTicketOrBoarding(lower) -> DocumentLayoutType.TICKET_BOARDING_PASS
            isReceiptOrInvoice(lower) -> DocumentLayoutType.RECEIPT_INVOICE
            isExamNotice(lower) -> DocumentLayoutType.EXAM_NOTICE
            isAcademicDocument(lower) -> DocumentLayoutType.ACADEMIC_DOCUMENT
            isProductInfo(lower) -> DocumentLayoutType.PRODUCT_INFO
            isConversationLayout(lower, blocks) -> DocumentLayoutType.CONVERSATION
            isStructuredTable(blocks, lower) -> DocumentLayoutType.STRUCTURED_TABLE
            else -> DocumentLayoutType.UNKNOWN
        }
    }

    fun isChatBubbleGeometry(block: OcrBlock): Boolean {
        val leftAligned = block.bounds.left < 0.22f && block.bounds.right < 0.82f
        val rightAligned = block.bounds.left > 0.25f && block.bounds.right > 0.82f
        return (leftAligned || rightAligned) && block.bounds.top in HEADER_CUTOFF_Y..FOOTER_START_Y
    }

    private fun isTicketOrBoarding(lower: String): Boolean =
        listOf("pnr", "boarding pass", "flight", "irctc", "train no", "seat ", "gate ", "departure").count {
            it in lower
        } >= 2

    private fun isReceiptOrInvoice(lower: String): Boolean =
        listOf("invoice", "receipt", "subtotal", "gst", "total", "upi", "utr", "paid", "bill no").count {
            it in lower
        } >= 2

    private fun isExamNotice(lower: String): Boolean =
        listOf("exam", "examination", "admit card", "hall ticket", "roll no", "syllabus", "semester").count {
            it in lower
        } >= 2

    private fun isAcademicDocument(lower: String): Boolean =
        listOf("university", "transcript", "cgpa", "grade", "abstract", "theorem", "assignment", "lecture").count {
            it in lower
        } >= 2

    private fun isProductInfo(lower: String): Boolean =
        listOf("add to cart", "buy now", "mrp", "rating", "reviews", "in stock", "delivery by", "specs").count {
            it in lower
        } >= 2

    private fun isConversationLayout(lower: String, blocks: List<OcrBlock>): Boolean {
        val leftBlocks = blocks.count { it.bounds.left < 0.22f && it.bounds.right < 0.80f }
        val rightBlocks = blocks.count { it.bounds.left > 0.28f && it.bounds.right > 0.82f }
        val timeStamps = CHAT_TIME_REGEX.findAll(lower).count()
        return (leftBlocks >= 1 && rightBlocks >= 1 && timeStamps >= 1) ||
            listOf("type a message", "online", "last seen", "delivered").any { it in lower }
    }

    private fun isStructuredTable(blocks: List<OcrBlock>, lower: String): Boolean {
        val pipedLines = lower.count { it == '|' }
        if (pipedLines >= 3) return true
        if (blocks.size < 4) return false
        val sameBandBlocks = blocks
            .groupBy { (it.bounds.top / HORIZONTAL_BAND_TOLERANCE).toInt() }
            .values
            .count { it.size >= 2 }
        return sameBandBlocks >= 2
    }
}
