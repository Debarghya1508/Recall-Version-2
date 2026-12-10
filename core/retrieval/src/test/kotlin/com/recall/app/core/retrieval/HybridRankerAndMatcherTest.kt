package com.recall.app.core.retrieval

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.model.MatchReasonType
import com.recall.app.core.model.SmartCategory
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Test

class HybridRankerAndMatcherTest {

    private val refNowMs = ZonedDateTime.of(2026, 12, 11, 10, 0, 0, 0, ZoneOffset.UTC)
        .toInstant()
        .toEpochMilli()

    @Test
    fun `exact monetary constraint ranks 500 rupee receipt #1 and suppresses 5000 receipt`() {
        val facets = QueryParser.parse("UPI payment of 500 rupees", refNowMs, ZoneOffset.UTC)

        val text500 = "Paid ₹500 to Zomato via UPI rahul@okaxis"
        val text5000 = "Paid ₹5,000 to Apple Store via UPI rahul@okaxis"

        val eval500 = ConstraintMatcher.evaluate(
            facets = facets,
            normalizedText = text500,
            capturedAtMs = refNowMs,
            contentDateMs = null,
            entities = emptyList(),
            categoryIds = setOf(SmartCategory.PAYMENTS_FINANCE.collectionId),
            preferContentDate = true,
        )
        val eval5000 = ConstraintMatcher.evaluate(
            facets = facets,
            normalizedText = text5000,
            capturedAtMs = refNowMs,
            contentDateMs = null,
            entities = emptyList(),
            categoryIds = setOf(SmartCategory.PAYMENTS_FINANCE.collectionId),
            preferContentDate = true,
        )

        assertThat(eval500.passesRequiredExactConstraints).isTrue()
        assertThat(eval500.matchedAmountValue).isEqualTo(500.0)
        assertThat(eval5000.passesRequiredExactConstraints).isFalse()

        val ranked = HybridRanker.rank(
            candidates = listOf(
                HybridRanker.CandidateInput(
                    "wrong_5000",
                    lexicalScore = 1.5,
                    semanticScore = 0.72f,
                    bestSemanticBlockId = null,
                    evaluation = eval5000,
                ),
                HybridRanker.CandidateInput(
                    "exact_500",
                    lexicalScore = 2.1,
                    semanticScore = 0.71f,
                    bestSemanticBlockId = null,
                    evaluation = eval500,
                ),
            ),
            hasTextTerms = true,
            preferContentDate = true,
            limit = 10,
        )

        assertThat(ranked.first().id).isEqualTo("exact_500")
        val reasons = ConstraintMatcher.buildReasons(
            eval = ranked.first().evaluation,
            hasLexicalMatch = ranked.first().hasLexicalMatch,
            semanticScore = ranked.first().semanticScore,
            preferContentDate = true,
        )
        assertThat(reasons.map { it.type }).contains(MatchReasonType.EXACT_AMOUNT)
    }

    @Test
    fun `exact PNR query ranks matching ticket first even against higher semantic decoy`() {
        val facets = QueryParser.parse("Train ticket PNR 4829104512", refNowMs, ZoneOffset.UTC)

        val evalExact = ConstraintMatcher.evaluate(
            facets = facets,
            normalizedText = "IRCTC e-Ticket PNR: 4829104512 New Delhi to Mumbai",
            capturedAtMs = refNowMs,
            contentDateMs = null,
            entities = emptyList(),
            categoryIds = setOf(SmartCategory.TRAVEL.collectionId),
            preferContentDate = true,
        )
        val evalDecoy = ConstraintMatcher.evaluate(
            facets = facets,
            normalizedText = "IRCTC e-Ticket PNR: 9999999999 Jaipur to Agra",
            capturedAtMs = refNowMs,
            contentDateMs = null,
            entities = emptyList(),
            categoryIds = setOf(SmartCategory.TRAVEL.collectionId),
            preferContentDate = true,
        )

        val ranked = HybridRanker.rank(
            candidates = listOf(
                HybridRanker.CandidateInput(
                    "decoy",
                    lexicalScore = 1.1,
                    semanticScore = 0.88f,
                    bestSemanticBlockId = null,
                    evaluation = evalDecoy,
                ),
                HybridRanker.CandidateInput(
                    "pnr_match",
                    lexicalScore = 2.4,
                    semanticScore = 0.65f,
                    bestSemanticBlockId = null,
                    evaluation = evalExact,
                ),
            ),
            hasTextTerms = true,
            preferContentDate = true,
            limit = 10,
        )

        assertThat(ranked.first().id).isEqualTo("pnr_match")
        assertThat(ranked.first().evaluation.matchedExactIds).contains("4829104512")
    }

    @Test
    fun `irrelevant query returns empty list when lexical, semantic, and entity signals are absent`() {
        val facets = QueryParser.parse("that blue shirt I saved", refNowMs, ZoneOffset.UTC)
        val eval = ConstraintMatcher.evaluate(
            facets = facets,
            normalizedText = "Paid ₹500 electricity bill BESCOM",
            capturedAtMs = refNowMs,
            contentDateMs = null,
            entities = emptyList(),
            categoryIds = setOf(SmartCategory.PAYMENTS_FINANCE.collectionId),
            preferContentDate = true,
        )

        val ranked = HybridRanker.rank(
            candidates = listOf(
                HybridRanker.CandidateInput(
                    "bill",
                    lexicalScore = 0.0,
                    semanticScore = 0.11f,
                    bestSemanticBlockId = null,
                    evaluation = eval,
                ),
            ),
            hasTextTerms = true,
            preferContentDate = true,
            limit = 10,
        )

        assertThat(ranked).isEmpty()
    }
}
