package com.recall.app.core.retrieval

import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.EvidenceConflict
import com.recall.app.core.model.QaEvidence
import com.recall.app.core.model.RagQueryPlan
import com.recall.app.core.model.RagReasoningIntent
import com.recall.app.core.model.SanitizedEvidenceBlock
import com.recall.app.core.model.SearchResultItem
import com.recall.app.core.model.VerifiedClaim
import java.math.BigDecimal
import java.text.DateFormat
import java.util.Date
import java.util.Locale

internal data class MultiDocSynthesisBundle(
    val draftAnswer: String?,
    val explanation: String?,
    val confidence: ConfidenceLevel,
    val claims: List<VerifiedClaim>,
    val conflicts: List<EvidenceConflict>,
    val evidenceList: List<QaEvidence>,
    val citations: List<SearchResultItem>,
    val fallbackOnly: Boolean,
)

/**
 * Performs deterministic multi-document comparison, date-aware latest-value selection,
 * and evidence-grounded summarization without inventing values or using float money math.
 */
internal class RagMultiDocSynthesizer(private val amountHelper: AskRecallAmountHelper) {

    fun synthesize(
        plan: RagQueryPlan,
        results: List<SearchResultItem>,
        sanitizedBlocksByShot: Map<String, List<SanitizedEvidenceBlock>>,
        entitiesByShot: Map<String, List<ExtractedEntityRow>>,
    ): MultiDocSynthesisBundle? = when (plan.reasoningIntent) {
        RagReasoningIntent.LATEST_VALUE -> synthesizeLatestValue(plan, results, sanitizedBlocksByShot, entitiesByShot)
        RagReasoningIntent.MULTI_DOC_COMPARISON -> synthesizeComparison(results, sanitizedBlocksByShot, entitiesByShot)
        RagReasoningIntent.SUMMARIZATION -> synthesizeSummary(results, sanitizedBlocksByShot, entitiesByShot)
        else -> null
    }

    private fun synthesizeLatestValue(
        plan: RagQueryPlan,
        results: List<SearchResultItem>,
        sanitizedBlocksByShot: Map<String, List<SanitizedEvidenceBlock>>,
        entitiesByShot: Map<String, List<ExtractedEntityRow>>,
    ): MultiDocSynthesisBundle? {
        if (results.isEmpty()) return null
        val sortedByDate = results.sortedByDescending { effectiveTimestampMs(it, sanitizedBlocksByShot) }
        val newest = sortedByDate.first()
        val latestFact = extractPrimaryFact(newest, plan, sanitizedBlocksByShot, entitiesByShot) ?: return null

        val olderWithFacts = sortedByDate.drop(1).mapNotNull { older ->
            extractPrimaryFact(older, plan, sanitizedBlocksByShot, entitiesByShot)?.let { older to it }
        }
        val dateLabel = formatShortDate(effectiveTimestampMs(newest, sanitizedBlocksByShot))
        val claim = VerifiedClaim(
            claimId = "claim_latest_${newest.screenshot.id}",
            statement = "${latestFact.displayValue} ($dateLabel)",
            supportingScreenshotIds = listOf(newest.screenshot.id),
            supportingBlockIds = listOf(latestFact.blockId),
            pageNumbers = listOf(latestFact.pageNumber),
        )
        val conflicts = if (olderWithFacts.isNotEmpty()) {
            val allValues = listOf(latestFact.displayValue) + olderWithFacts.take(2).map { it.second.displayValue }
            val ids = listOf(newest.screenshot.id) + olderWithFacts.take(2).map { it.first.screenshot.id }
            listOf(
                EvidenceConflict(
                    fieldLabel = "Latest-value supersession",
                    candidateValues = allValues.distinct(),
                    screenshotIds = ids,
                    resolutionNote = "Selected newest dated record ($dateLabel); " +
                        "${olderWithFacts.size} older record(s) superseded.",
                ),
            )
        } else {
            emptyList()
        }

        val citations = listOf(newest) + olderWithFacts.take(2).map { it.first }
        val evidenceList = citations.mapIndexedNotNull { idx, item ->
            val fact = if (idx == 0) latestFact else olderWithFacts.getOrNull(idx - 1)?.second
            fact?.let {
                QaEvidence(
                    screenshotId = item.screenshot.id,
                    blockId = it.blockId,
                    snippet = it.safeSnippet,
                    extractedValue = it.displayValue,
                    pageNumber = it.pageNumber,
                    claimId = claim.claimId,
                )
            }
        }

        return MultiDocSynthesisBundle(
            draftAnswer = latestFact.displayValue,
            explanation = conflicts.firstOrNull()?.resolutionNote
                ?: "Latest dated record confirmed from $dateLabel.",
            confidence = ConfidenceLevel.HIGH,
            claims = listOf(claim),
            conflicts = conflicts,
            evidenceList = evidenceList,
            citations = citations,
            fallbackOnly = false,
        )
    }

    private fun synthesizeComparison(
        results: List<SearchResultItem>,
        sanitizedBlocksByShot: Map<String, List<SanitizedEvidenceBlock>>,
        entitiesByShot: Map<String, List<ExtractedEntityRow>>,
    ): MultiDocSynthesisBundle? {
        val paired = results.take(MAX_COMPARE_DOCS).mapNotNull { item ->
            val id = item.screenshot.id
            val amountPick = amountHelper.extractPrimaryAmount(
                screenshotId = id,
                blocks = sanitizedBlocksByShot[id].orEmpty(),
                entities = entitiesByShot[id].orEmpty(),
                fallbackSnippet = item.snippet,
            )
            val safeText = if (item.screenshot.isSensitive) {
                "Sensitive memory"
            } else {
                sanitizedBlocksByShot[id].orEmpty().firstOrNull { it.safeText.isNotBlank() }?.safeText
                    ?: item.snippet.orEmpty()
            }
            val headline = safeText.lineSequence().firstOrNull()?.trim()?.take(48).orEmpty().ifBlank { "Memory $id" }
            CompareEntry(item, headline, amountPick, safeText)
        }.filter { it.amount != null || it.safeSnippet.isNotBlank() }

        if (paired.size < 2) return null
        val claims = paired.mapIndexed { idx, entry ->
            val valueStr = entry.amount?.rawValue ?: entry.headline
            VerifiedClaim(
                claimId = "claim_cmp_$idx",
                statement = "${entry.headline}: $valueStr",
                supportingScreenshotIds = listOf(entry.item.screenshot.id),
                supportingBlockIds = listOf(
                    entry.amount?.blockId ?: sanitizedBlocksByShot[entry.item.screenshot.id]?.firstOrNull()?.blockId,
                ),
                pageNumbers = listOf(sanitizedBlocksByShot[entry.item.screenshot.id]?.firstOrNull()?.pageNumber ?: 1),
            )
        }.toMutableList()

        val priced = paired.mapNotNull { entry -> entry.amount?.let { entry to it } }
        val diffLine = buildDeterministicDifferenceLine(priced, claims)
        val lines = claims.map { "• ${it.statement}" }
        val answer = if (diffLine != null) (lines + diffLine).joinToString("\n") else lines.joinToString("\n")

        val evidenceList = paired.mapIndexed { idx, entry ->
            val firstBlock = sanitizedBlocksByShot[entry.item.screenshot.id].orEmpty().firstOrNull()
            QaEvidence(
                screenshotId = entry.item.screenshot.id,
                blockId = entry.amount?.blockId ?: firstBlock?.blockId,
                snippet = if (entry.item.screenshot.isSensitive) "" else entry.amount?.snippet ?: entry.safeSnippet,
                extractedValue = entry.amount?.rawValue,
                pageNumber = firstBlock?.pageNumber ?: 1,
                claimId = claims[idx].claimId,
            )
        }

        return MultiDocSynthesisBundle(
            draftAnswer = answer,
            explanation = "Compared ${paired.size} matching memories using verified records.",
            confidence = ConfidenceLevel.HIGH,
            claims = claims,
            conflicts = emptyList(),
            evidenceList = evidenceList,
            citations = paired.map { it.item },
            fallbackOnly = false,
        )
    }

    private fun buildDeterministicDifferenceLine(
        priced: List<Pair<CompareEntry, ParsedMoneyEntity>>,
        claims: MutableList<VerifiedClaim>,
    ): String? {
        if (priced.size != 2) return null
        val (firstEntry, firstMoney) = priced[0]
        val (secondEntry, secondMoney) = priced[1]
        if (firstMoney.currencySymbol != secondMoney.currencySymbol) return null
        val diff = BigDecimal.valueOf(firstMoney.numericValue)
            .subtract(BigDecimal.valueOf(secondMoney.numericValue))
            .abs()
        val formattedDiff = amountHelper.formatCurrency(firstMoney.currencySymbol, diff.toDouble())
        val diffStatement = "Difference: $formattedDiff"
        claims += VerifiedClaim(
            claimId = "claim_cmp_diff",
            statement = diffStatement,
            supportingScreenshotIds = listOf(firstEntry.item.screenshot.id, secondEntry.item.screenshot.id),
            supportingBlockIds = listOf(firstMoney.blockId, secondMoney.blockId),
            pageNumbers = listOf(1, 1),
        )
        return diffStatement
    }

    private fun synthesizeSummary(
        results: List<SearchResultItem>,
        sanitizedBlocksByShot: Map<String, List<SanitizedEvidenceBlock>>,
        entitiesByShot: Map<String, List<ExtractedEntityRow>>,
    ): MultiDocSynthesisBundle? {
        if (results.isEmpty()) return null
        val docs = results.take(MAX_SUMMARY_DOCS)
        val entries = docs.mapIndexed { idx, item ->
            buildSummaryEntry(idx, item, sanitizedBlocksByShot, entitiesByShot)
        }
        if (entries.isEmpty()) return null
        val claims = entries.map { it.first }
        val evidence = entries.map { it.second }
        val bullets = claims.joinToString("\n") { "• ${it.statement}" }
        return MultiDocSynthesisBundle(
            draftAnswer = bullets,
            explanation = "Evidence-backed summary across ${docs.size} matching memory/memories.",
            confidence = ConfidenceLevel.MEDIUM,
            claims = claims,
            conflicts = emptyList(),
            evidenceList = evidence,
            citations = docs,
            fallbackOnly = false,
        )
    }

    private fun buildSummaryEntry(
        idx: Int,
        item: SearchResultItem,
        sanitizedBlocksByShot: Map<String, List<SanitizedEvidenceBlock>>,
        entitiesByShot: Map<String, List<ExtractedEntityRow>>,
    ): Pair<VerifiedClaim, QaEvidence> {
        val id = item.screenshot.id
        val firstBlock = sanitizedBlocksByShot[id].orEmpty().firstOrNull { it.safeText.isNotBlank() }
        val dateStr = formatShortDate(item.screenshot.contentDateMs ?: item.screenshot.capturedAtMs)
        val money = amountHelper.extractPrimaryAmount(
            screenshotId = id,
            blocks = sanitizedBlocksByShot[id].orEmpty(),
            entities = entitiesByShot[id].orEmpty(),
            fallbackSnippet = item.snippet,
        )
        val lead = summaryLeadText(item, firstBlock, dateStr)
        val statement = if (money != null && !item.screenshot.isSensitive) {
            "$lead — ${money.rawValue} ($dateStr)"
        } else {
            "$lead ($dateStr)"
        }
        val claimId = "claim_sum_$idx"
        val blockId = money?.blockId ?: firstBlock?.blockId
        val pageNumber = firstBlock?.pageNumber ?: 1
        return VerifiedClaim(
            claimId = claimId,
            statement = statement,
            supportingScreenshotIds = listOf(id),
            supportingBlockIds = listOf(blockId),
            pageNumbers = listOf(pageNumber),
        ) to QaEvidence(
            screenshotId = id,
            blockId = blockId,
            snippet = if (item.screenshot.isSensitive) "" else firstBlock?.safeText ?: item.snippet.orEmpty(),
            extractedValue = money?.rawValue,
            pageNumber = pageNumber,
            claimId = claimId,
        )
    }

    private fun summaryLeadText(item: SearchResultItem, firstBlock: SanitizedEvidenceBlock?, dateStr: String): String {
        if (item.screenshot.isSensitive) return "Sensitive record ($dateStr)"
        val headline = firstBlock?.safeText?.lineSequence()?.firstOrNull()?.trim()?.take(72)
        return headline ?: item.snippet?.take(72) ?: "Memory ${item.screenshot.id}"
    }

    private fun extractPrimaryFact(
        item: SearchResultItem,
        plan: RagQueryPlan,
        sanitizedBlocksByShot: Map<String, List<SanitizedEvidenceBlock>>,
        entitiesByShot: Map<String, List<ExtractedEntityRow>>,
    ): ExtractedLatestFact? {
        val id = item.screenshot.id
        val blocks = sanitizedBlocksByShot[id].orEmpty()
        val entities = entitiesByShot[id].orEmpty()
        return extractAmountFact(item, plan, blocks, entities)
            ?: extractKeyEntityFact(item, blocks, entities)
            ?: extractFallbackTextFact(item, blocks)
    }

    private fun extractAmountFact(
        item: SearchResultItem,
        plan: RagQueryPlan,
        blocks: List<SanitizedEvidenceBlock>,
        entities: List<ExtractedEntityRow>,
    ): ExtractedLatestFact? {
        val isAmountIntent = plan.qaIntent == com.recall.app.core.model.QaIntent.AMOUNT_SINGLE ||
            plan.qaIntent == com.recall.app.core.model.QaIntent.AMOUNT_TOTAL
        if (!isAmountIntent) return null
        val money = amountHelper.extractPrimaryAmount(item.screenshot.id, blocks, entities, item.snippet) ?: return null
        val pageNumber = blocks.firstOrNull { it.blockId == money.blockId }?.pageNumber ?: 1
        return ExtractedLatestFact(
            displayValue = money.rawValue,
            blockId = money.blockId,
            pageNumber = pageNumber,
            safeSnippet = if (item.screenshot.isSensitive) "" else money.snippet,
        )
    }

    private fun extractKeyEntityFact(
        item: SearchResultItem,
        blocks: List<SanitizedEvidenceBlock>,
        entities: List<ExtractedEntityRow>,
    ): ExtractedLatestFact? {
        if (item.screenshot.isSensitive) return null
        val entity = entities.firstOrNull { it.entityType in LATEST_FACT_ENTITY_TYPES } ?: return null
        val block = blocks.firstOrNull { it.blockId == entity.blockId } ?: blocks.firstOrNull()
        return ExtractedLatestFact(
            displayValue = entity.rawValue,
            blockId = entity.blockId,
            pageNumber = block?.pageNumber ?: 1,
            safeSnippet = block?.safeText ?: entity.rawValue,
        )
    }

    private fun extractFallbackTextFact(
        item: SearchResultItem,
        blocks: List<SanitizedEvidenceBlock>,
    ): ExtractedLatestFact? {
        val firstBlock = blocks.firstOrNull()
        val line = if (item.screenshot.isSensitive) {
            "Sensitive record"
        } else {
            firstBlock?.safeText?.lineSequence()?.firstOrNull()?.trim()?.take(80) ?: item.snippet?.take(80)
        } ?: return null
        return ExtractedLatestFact(
            displayValue = line,
            blockId = firstBlock?.blockId,
            pageNumber = firstBlock?.pageNumber ?: 1,
            safeSnippet = if (item.screenshot.isSensitive) "" else firstBlock?.safeText ?: line,
        )
    }

    private fun effectiveTimestampMs(
        item: SearchResultItem,
        sanitizedBlocksByShot: Map<String, List<SanitizedEvidenceBlock>>,
    ): Long = item.screenshot.contentDateMs
        ?: sanitizedBlocksByShot[item.screenshot.id].orEmpty().mapNotNull { it.eventDateMs }.maxOrNull()
        ?: item.screenshot.capturedAtMs

    private fun formatShortDate(epochMs: Long): String =
        DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.US).format(Date(epochMs))

    private data class CompareEntry(
        val item: SearchResultItem,
        val headline: String,
        val amount: ParsedMoneyEntity?,
        val safeSnippet: String,
    )

    private data class ExtractedLatestFact(
        val displayValue: String,
        val blockId: String?,
        val pageNumber: Int,
        val safeSnippet: String,
    )

    private companion object {
        const val MAX_COMPARE_DOCS = 4
        const val MAX_SUMMARY_DOCS = 5
        val LATEST_FACT_ENTITY_TYPES = setOf(
            EntityType.DEADLINE.name,
            EntityType.DATE_TIME.name,
            EntityType.PNR.name,
            EntityType.TXN_ID.name,
            EntityType.AMOUNT.name,
        )
    }
}
