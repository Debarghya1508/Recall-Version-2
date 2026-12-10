package com.recall.app.core.retrieval

import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.MatchReason
import com.recall.app.core.model.MatchReasonType
import com.recall.app.core.model.SmartCategory
import java.time.Month
import java.util.Locale
import kotlin.math.abs

/**
 * Verifies exact identifiers, monetary amounts, temporal bounds, and category matches
 * against persisted entities and OCR text, producing explainability signals.
 */
object ConstraintMatcher {

    data class ConstraintEvaluation(
        val matchedExactIds: List<String> = emptyList(),
        val matchedAmountValue: Double? = null,
        val matchedContentDate: Boolean = false,
        val matchedCaptureDate: Boolean = false,
        val matchedCategories: Set<SmartCategory> = emptySet(),
        val entityStrengthScore: Double = 0.0,
        val passesRequiredExactConstraints: Boolean = true,
    )

    private val moneyPattern = Regex(
        """(?:(₹|rs\.?|inr|\$|usd|eur|€)\s*(\d[\d,]*(?:\.\d{1,2})?)|""" +
            """\b(\d[\d,]*(?:\.\d{1,2})?)\s*(?:rupees|rs\.?|inr|usd|dollars)\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val plainNumberRegex = Regex("""\b(\d[\d,]*(?:\.\d{1,2})?)\b""")

    fun evaluate(
        facets: ParsedQueryFacets,
        normalizedText: String,
        capturedAtMs: Long,
        contentDateMs: Long?,
        entities: List<ExtractedEntityRow>,
        categoryIds: Set<String>,
        preferContentDate: Boolean?,
    ): ConstraintEvaluation {
        val matchedIds = matchIdentifiers(facets.exactIdentifiers, normalizedText, entities)
        val matchedAmount = matchAmount(facets.amountConstraint, normalizedText, entities)
        val (contentDateHit, captureDateHit) = matchTemporal(
            facets.temporalConstraint,
            normalizedText,
            capturedAtMs,
            contentDateMs,
        )
        val matchedCats = facets.categoryHints.filter { it.collectionId in categoryIds }.toSet()

        val requiresId = facets.exactIdentifiers.isNotEmpty()
        val requiresAmount = facets.amountConstraint != null
        val passesId = !requiresId || matchedIds.isNotEmpty()
        val passesAmount = !requiresAmount || matchedAmount != null

        var strength = 0.0
        if (matchedIds.isNotEmpty()) strength += 3.0 * matchedIds.size
        if (matchedAmount != null) strength += 2.5
        if (contentDateHit || captureDateHit) {
            strength += if (preferContentDate != false && contentDateHit) 1.5 else 1.1
        }
        if (matchedCats.isNotEmpty()) strength += 0.6

        return ConstraintEvaluation(
            matchedExactIds = matchedIds,
            matchedAmountValue = matchedAmount,
            matchedContentDate = contentDateHit,
            matchedCaptureDate = captureDateHit,
            matchedCategories = matchedCats,
            entityStrengthScore = strength,
            passesRequiredExactConstraints = passesId && passesAmount,
        )
    }

    fun buildReasons(
        eval: ConstraintEvaluation,
        hasLexicalMatch: Boolean,
        semanticScore: Float?,
        preferContentDate: Boolean?,
    ): List<MatchReason> {
        val reasons = ArrayList<MatchReason>(4)
        eval.matchedExactIds.firstOrNull()?.let { id ->
            reasons.add(MatchReason(MatchReasonType.EXACT_ID, "Exact ID: $id"))
        }
        eval.matchedAmountValue?.let { amt ->
            val display = if (amt ==
                amt.toLong().toDouble()
            ) {
                amt.toLong().toString()
            } else {
                String.format(Locale.ROOT, "%.2f", amt)
            }
            reasons.add(MatchReason(MatchReasonType.EXACT_AMOUNT, "Amount: $display"))
        }
        if (eval.matchedContentDate && (preferContentDate != false || !eval.matchedCaptureDate)) {
            reasons.add(MatchReason(MatchReasonType.CONTENT_DATE, "Content date match"))
        } else if (eval.matchedCaptureDate) {
            reasons.add(MatchReason(MatchReasonType.CAPTURE_DATE, "Capture date match"))
        }
        if (hasLexicalMatch) {
            reasons.add(MatchReason(MatchReasonType.LEXICAL_SNIPPET, "Text match"))
        }
        if (semanticScore != null && semanticScore >= 0.30f) {
            reasons.add(MatchReason(MatchReasonType.SEMANTIC_CONCEPT, "Semantic match"))
        }
        eval.matchedCategories.firstOrNull()?.let { cat ->
            reasons.add(MatchReason(MatchReasonType.CATEGORY_MATCH, cat.displayName))
        }
        return reasons.take(4)
    }

    private fun matchIdentifiers(
        queryIds: List<String>,
        normalizedText: String,
        entities: List<ExtractedEntityRow>,
    ): List<String> {
        if (queryIds.isEmpty()) return emptyList()
        val textLower = normalizedText.lowercase(Locale.ROOT)
        val entityNorms = entities.map { it.normalizedValue.lowercase(Locale.ROOT) }.toSet()
        return queryIds.filter { id ->
            val lower = id.lowercase(Locale.ROOT)
            lower in entityNorms || containsToken(textLower, lower)
        }
    }

    private fun containsToken(haystackLower: String, needleLower: String): Boolean {
        val idx = haystackLower.indexOf(needleLower)
        if (idx < 0) return false
        val beforeOk = idx == 0 || !haystackLower[idx - 1].isLetterOrDigit()
        val afterIdx = idx + needleLower.length
        val afterOk = afterIdx == haystackLower.length || !haystackLower[afterIdx].isLetterOrDigit()
        return beforeOk && afterOk
    }

    private fun matchAmount(
        constraint: AmountConstraint?,
        normalizedText: String,
        entities: List<ExtractedEntityRow>,
    ): Double? {
        if (constraint == null) return null
        val candidates = collectCandidateAmounts(constraint, normalizedText, entities)
        return candidates.firstOrNull { value -> matchesAmountConstraint(value, constraint) }
    }

    private fun collectCandidateAmounts(
        constraint: AmountConstraint,
        normalizedText: String,
        entities: List<ExtractedEntityRow>,
    ): List<Double> {
        val candidates = ArrayList<Double>()
        entities
            .filter { it.entityType == EntityType.AMOUNT.name }
            .mapNotNullTo(candidates) { it.numericValue }

        moneyPattern.findAll(normalizedText).forEach { match ->
            val rawNum = match.groupValues[2].ifBlank { match.groupValues[3] }
            rawNum.replace(",", "").toDoubleOrNull()?.let(candidates::add)
        }

        if (candidates.isEmpty() && constraint.exact != null) {
            plainNumberRegex.findAll(normalizedText).forEach { match ->
                val v = match.groupValues[1].replace(",", "").toDoubleOrNull()
                if (v != null && v < 10_000_000.0) candidates.add(v)
            }
        }
        return candidates
    }

    private fun matchesAmountConstraint(value: Double, constraint: AmountConstraint): Boolean {
        val exactOk = constraint.exact?.let { target ->
            abs(value - target) <= maxOf(1.0, target * 0.02)
        } ?: true
        val minOk = constraint.min?.let { value >= it } ?: true
        val maxOk = constraint.max?.let { value <= it } ?: true
        return exactOk && minOk && maxOk
    }

    private fun matchTemporal(
        constraint: TemporalConstraint?,
        normalizedText: String,
        capturedAtMs: Long,
        contentDateMs: Long?,
    ): Pair<Boolean, Boolean> {
        if (constraint == null) return false to false

        var contentHit = contentDateMs != null &&
            contentDateMs in constraint.startEpochMs..constraint.endEpochMs
        val captureHit = capturedAtMs in constraint.startEpochMs..constraint.endEpochMs

        // Fallback text-date check when OCR mentions explicit month/day before Phase 7 populates contentDateMs.
        if (!contentHit && constraint.monthNumber != null) {
            val month = Month.of(constraint.monthNumber)
            val lower = normalizedText.lowercase(Locale.ROOT)
            val fullName = month.name.lowercase(Locale.ROOT)
            val shortName = fullName.take(3)
            val hasMonthWord = Regex("""\b(?:$fullName|$shortName)\b""").containsMatchIn(lower)
            val hasYear = constraint.year == null || lower.contains(constraint.year.toString())
            val hasDay = constraint.dayOfMonth == null ||
                Regex("""\b0?${constraint.dayOfMonth}\b""").containsMatchIn(lower)
            if (hasMonthWord && hasYear && hasDay) {
                contentHit = true
            }
        }

        return when (constraint.target) {
            DateTarget.CONTENT_DATE -> contentHit to false
            DateTarget.CAPTURE_DATE -> false to captureHit
            DateTarget.BOTH -> contentHit to captureHit
        }
    }
}
