package com.recall.app.core.retrieval

import com.recall.app.core.database.dao.SearchBlockRow
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.QaEvidence
import com.recall.app.core.model.SanitizedEvidenceBlock
import com.recall.app.core.model.SearchResultItem
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

internal data class ParsedMoneyEntity(
    val screenshotId: String,
    val blockId: String?,
    val rawValue: String,
    val numericValue: Double,
    val currencySymbol: String,
    val confidence: ConfidenceLevel,
    val anchorScore: Int,
    val snippet: String,
)

internal enum class SingleAmountResolution {
    FOUND,
    AMBIGUOUS,
    MISSING,
}

internal data class SingleAmountOutcome(
    val resolution: SingleAmountResolution,
    val primary: ParsedMoneyEntity? = null,
    val conflictingCandidates: List<ParsedMoneyEntity> = emptyList(),
)

internal data class TotalAmountOutcome(
    val formattedTotal: String,
    val confidence: ConfidenceLevel,
    val contributors: List<SearchResultItem>,
    val evidence: List<QaEvidence>,
    val breakdown: String,
)

/**
 * Deterministic monetary entity parser, disambiguator, and deduplicated multi-receipt aggregator
 * for Ask Recall (`Module 8`).
 */
internal class AskRecallAmountHelper {

    private val primaryAnchorWords =
        listOf("grand total", "total", "fare", "paid", "net payable", "amount paid", "bill")
    private val secondaryPenaltyWords = listOf("tax", "gst", "cgst", "sgst", "discount", "cashback", "balance")
    private val idEntityTypes = setOf(EntityType.TXN_ID.name, EntityType.PNR.name)

    fun resolveSingleAmount(
        results: List<SearchResultItem>,
        blocksByShot: Map<String, List<SearchBlockRow>>,
        entitiesByShot: Map<String, List<ExtractedEntityRow>>,
    ): SingleAmountOutcome {
        val top = results.firstOrNull()
        val topPick = top?.let {
            selectPrimaryAmountForScreenshot(
                screenshotId = it.screenshot.id,
                blocks = blocksByShot[it.screenshot.id].orEmpty(),
                entities = entitiesByShot[it.screenshot.id].orEmpty(),
                fallbackSnippet = it.snippet,
            )
        }
        val winner = topPick?.primary
        val rival = if (top != null && winner != null && !topPick.hasInternalTie) {
            findConflictingRival(results, top, winner, blocksByShot, entitiesByShot)
        } else {
            null
        }

        return when {
            topPick == null || winner == null -> SingleAmountOutcome(SingleAmountResolution.MISSING)
            topPick.hasInternalTie -> SingleAmountOutcome(
                resolution = SingleAmountResolution.AMBIGUOUS,
                conflictingCandidates = topPick.tiedCandidates,
            )
            rival != null -> SingleAmountOutcome(
                resolution = SingleAmountResolution.AMBIGUOUS,
                conflictingCandidates = listOf(winner, rival),
            )
            else -> SingleAmountOutcome(resolution = SingleAmountResolution.FOUND, primary = winner)
        }
    }

    fun resolveTotalAmount(
        results: List<SearchResultItem>,
        blocksByShot: Map<String, List<SearchBlockRow>>,
        entitiesByShot: Map<String, List<ExtractedEntityRow>>,
        hashesByShot: Map<String, String>,
    ): TotalAmountOutcome? {
        if (results.isEmpty()) return null
        val topScore = results.first().score
        val qualified = results.filter { it.score >= maxOf(MIN_SUM_SCORE, topScore * RELATIVE_SUM_CUTOFF) }

        val dedupedEntries = deduplicateReceipts(qualified, blocksByShot, entitiesByShot, hashesByShot)
        if (dedupedEntries.isEmpty()) return null

        val grouped = dedupedEntries.groupBy { it.second.currencySymbol }
        val formatted = grouped.entries.joinToString(" + ") { (symbol, items) ->
            val sumBd = items.fold(BigDecimal.ZERO) { acc, (_, money) ->
                acc.add(BigDecimal.valueOf(money.numericValue))
            }
            formatCurrency(symbol, sumBd.toDouble())
        }
        val minConf = if (dedupedEntries.any { it.second.confidence == ConfidenceLevel.LOW }) {
            ConfidenceLevel.MEDIUM
        } else {
            ConfidenceLevel.HIGH
        }
        val partsSummary = dedupedEntries.take(4).joinToString("; ") { it.second.rawValue }
        val breakdown = "Summed ${dedupedEntries.size} deduplicated receipt(s): $partsSummary"
        val evidence = dedupedEntries.map { (item, money) ->
            QaEvidence(
                screenshotId = item.screenshot.id,
                blockId = money.blockId,
                snippet = money.snippet,
                extractedValue = money.rawValue,
            )
        }

        return TotalAmountOutcome(
            formattedTotal = formatted,
            confidence = minConf,
            contributors = dedupedEntries.map { it.first },
            evidence = evidence,
            breakdown = breakdown,
        )
    }

    private fun deduplicateReceipts(
        candidates: List<SearchResultItem>,
        blocksByShot: Map<String, List<SearchBlockRow>>,
        entitiesByShot: Map<String, List<ExtractedEntityRow>>,
        hashesByShot: Map<String, String>,
    ): List<Pair<SearchResultItem, ParsedMoneyEntity>> {
        val seenHashes = mutableSetOf<String>()
        val seenTxnKeys = mutableSetOf<String>()
        val seenFallbackKeys = mutableSetOf<String>()
        val accepted = mutableListOf<Pair<SearchResultItem, ParsedMoneyEntity>>()

        for (item in candidates) {
            val money = acceptUniqueReceipt(
                item = item,
                blocksByShot = blocksByShot,
                entitiesByShot = entitiesByShot,
                hashesByShot = hashesByShot,
                seenHashes = seenHashes,
                seenTxnKeys = seenTxnKeys,
                seenFallbackKeys = seenFallbackKeys,
            )
            if (money != null) {
                accepted.add(item to money)
            }
        }
        return accepted
    }

    private fun acceptUniqueReceipt(
        item: SearchResultItem,
        blocksByShot: Map<String, List<SearchBlockRow>>,
        entitiesByShot: Map<String, List<ExtractedEntityRow>>,
        hashesByShot: Map<String, String>,
        seenHashes: MutableSet<String>,
        seenTxnKeys: MutableSet<String>,
        seenFallbackKeys: MutableSet<String>,
    ): ParsedMoneyEntity? {
        val id = item.screenshot.id
        val hash = hashesByShot[id]
        val hashDup = hash != null && !seenHashes.add(hash)
        val entities = entitiesByShot[id].orEmpty()
        val primary = if (hashDup) {
            null
        } else {
            selectPrimaryAmountForScreenshot(
                screenshotId = id,
                blocks = blocksByShot[id].orEmpty(),
                entities = entities,
                fallbackSnippet = item.snippet,
            ).primary
        } ?: return null

        val txKeys = entities
            .filter { it.entityType in idEntityTypes }
            .map { "${it.entityType}:${it.normalizedValue}" }
        if (txKeys.any { it in seenTxnKeys }) return null

        val dayBucket = (item.screenshot.contentDateMs ?: item.screenshot.capturedAtMs) / DAY_MILLIS
        val shortSnippet = primary.snippet.take(40)
        val fallbackKey = "$dayBucket|${primary.currencySymbol}|${primary.numericValue.roundToLong()}|$shortSnippet"
        if (!seenFallbackKeys.add(fallbackKey)) return null

        seenTxnKeys.addAll(txKeys)
        return primary
    }

    private fun findConflictingRival(
        results: List<SearchResultItem>,
        top: SearchResultItem,
        topWinner: ParsedMoneyEntity,
        blocksByShot: Map<String, List<SearchBlockRow>>,
        entitiesByShot: Map<String, List<ExtractedEntityRow>>,
    ): ParsedMoneyEntity? {
        val second = results.getOrNull(1) ?: return null
        if (second.score < top.score * RIVAL_SCORE_RATIO) return null
        val rival = selectPrimaryAmountForScreenshot(
            screenshotId = second.screenshot.id,
            blocks = blocksByShot[second.screenshot.id].orEmpty(),
            entities = entitiesByShot[second.screenshot.id].orEmpty(),
            fallbackSnippet = second.snippet,
        ).primary ?: return null

        val differs = rival.currencySymbol != topWinner.currencySymbol ||
            abs(rival.numericValue - topWinner.numericValue) > AMOUNT_EPSILON
        return if (differs) rival else null
    }

    private fun selectPrimaryAmountForScreenshot(
        screenshotId: String,
        blocks: List<SearchBlockRow>,
        entities: List<ExtractedEntityRow>,
        fallbackSnippet: String?,
    ): PerScreenshotPick {
        val blocksById = blocks.associateBy { it.id }
        val amountEntities = entities.filter { it.entityType == EntityType.AMOUNT.name }
        val parsed = amountEntities.mapNotNull { row ->
            val money = parseMoney(row.rawValue) ?: parseMoney(row.normalizedValue) ?: return@mapNotNull null
            val blockText = row.blockId?.let { blocksById[it]?.text } ?: fallbackSnippet ?: row.rawValue
            val anchorScore = scoreAnchor(blockText)
            ParsedMoneyEntity(
                screenshotId = screenshotId,
                blockId = row.blockId,
                rawValue = formatCurrency(money.first, money.second),
                numericValue = money.second,
                currencySymbol = money.first,
                confidence = runCatching { ConfidenceLevel.valueOf(row.confidence) }
                    .getOrDefault(ConfidenceLevel.MEDIUM),
                anchorScore = anchorScore,
                snippet = blockText,
            )
        }

        if (parsed.isEmpty()) return PerScreenshotPick(null, false, emptyList())
        val sorted = parsed.sortedWith(
            compareByDescending<ParsedMoneyEntity> {
                it.anchorScore
            }.thenByDescending { it.numericValue },
        )
        val best = sorted.first()
        val distinctAtTopScore = sorted
            .filter { it.anchorScore == best.anchorScore }
            .distinctBy { "${it.currencySymbol}:${it.numericValue.roundToLong()}" }

        val hasInternalTie = distinctAtTopScore.size > 1 && best.anchorScore <= 0
        return PerScreenshotPick(
            primary = best,
            hasInternalTie = hasInternalTie,
            tiedCandidates = distinctAtTopScore,
        )
    }

    internal fun extractPrimaryAmount(
        screenshotId: String,
        blocks: List<SanitizedEvidenceBlock>,
        entities: List<ExtractedEntityRow>,
        fallbackSnippet: String?,
    ): ParsedMoneyEntity? {
        val searchBlocks = blocks.mapIndexed { idx, block ->
            SearchBlockRow(
                id = block.blockId ?: "sanitized_${screenshotId}_$idx",
                screenshotId = screenshotId,
                blockIndex = idx,
                text = block.safeText,
            )
        }
        return selectPrimaryAmountForScreenshot(screenshotId, searchBlocks, entities, fallbackSnippet).primary
    }

    private fun scoreAnchor(blockText: String): Int {
        val lower = blockText.lowercase(Locale.ROOT)
        var score = 0
        if (primaryAnchorWords.any { it in lower }) score += 3
        if (secondaryPenaltyWords.any { it in lower }) score -= 2
        return score
    }

    internal fun parseMoney(text: String): Pair<String, Double>? {
        val normalized = text.trim()
        val symbol = when {
            "$" in normalized || "usd" in normalized.lowercase(Locale.ROOT) -> "$"
            "€" in normalized || "eur" in normalized.lowercase(Locale.ROOT) -> "€"
            "£" in normalized || "gbp" in normalized.lowercase(Locale.ROOT) -> "£"
            else -> "₹"
        }
        val numStr = Regex("""\d[\d,]*(?:\.\d{1,2})?""").find(normalized)?.value?.replace(",", "") ?: return null
        val number = numStr.toDoubleOrNull() ?: return null
        return if (number > 0.0) symbol to number else null
    }

    internal fun formatCurrency(symbol: String, amount: Double): String {
        val locale = if (symbol == "₹") Locale.Builder().setLanguage("en").setRegion("IN").build() else Locale.US
        val formatter = NumberFormat.getNumberInstance(locale)
        val isWhole = abs(amount - amount.roundToLong().toDouble()) < AMOUNT_EPSILON
        formatter.maximumFractionDigits = if (isWhole) 0 else 2
        formatter.minimumFractionDigits = if (isWhole) 0 else 2
        val formatted = formatter.format(if (isWhole) amount.roundToLong() else amount)
        return "$symbol$formatted"
    }

    private data class PerScreenshotPick(
        val primary: ParsedMoneyEntity?,
        val hasInternalTie: Boolean,
        val tiedCandidates: List<ParsedMoneyEntity>,
    )

    private companion object {
        const val MIN_SUM_SCORE = 0.25
        const val RELATIVE_SUM_CUTOFF = 0.40
        const val RIVAL_SCORE_RATIO = 0.88
        const val AMOUNT_EPSILON = 0.01
        const val DAY_MILLIS = 86_400_000L
    }
}
