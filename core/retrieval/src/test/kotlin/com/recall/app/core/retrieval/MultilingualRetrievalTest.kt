package com.recall.app.core.retrieval

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MultilingualRetrievalTest {

    @Test
    fun `english query retrieves bengali and devanagari documents via BM25 cross-script bridge`() {
        val docs = listOf(
            LexicalScorer.LexicalDocument(
                id = "bn_exam",
                bodyText = "ভর্তি পরীক্ষা রসিদ ৫০০ টাকা ১৫ ডিসেম্বর ২০২৬",
                topBlocksText = "পরীক্ষা ফি",
                entityTokensText = "INR:500 2026-12-15",
                collectionLabelsText = "Education",
            ),
            LexicalScorer.LexicalDocument(
                id = "hi_rail",
                bodyText = "भारतीय रेल टिकट पीएनआर 4829104512 ₹१,४८५",
                topBlocksText = "रेल टिकट",
                entityTokensText = "4829104512 INR:1485",
                collectionLabelsText = "Travel",
            ),
            LexicalScorer.LexicalDocument(
                id = "en_code",
                bodyText = "Python binary search tree implementation",
                topBlocksText = "Algorithms",
                entityTokensText = "",
                collectionLabelsText = "Programming & Code",
            ),
        )

        val examFacets = QueryParser.parse("exam receipt 500", nowEpochMs = 1_765_000_000_000L)
        val examScores = LexicalScorer.scoreAll(examFacets.lexicalTerms, examFacets.rawQuery, docs)
        assertThat(examScores["bn_exam"]).isGreaterThan(examScores["en_code"] ?: 0.0)

        val romanFacets = QueryParser.parse("pariksha", nowEpochMs = 1_765_000_000_000L)
        val romanScores = LexicalScorer.scoreAll(romanFacets.lexicalTerms, romanFacets.rawQuery, docs)
        assertThat(romanScores["bn_exam"] ?: 0.0).isGreaterThan(0.0)

        val railFacets = QueryParser.parse("train ticket", nowEpochMs = 1_765_000_000_000L)
        val railScores = LexicalScorer.scoreAll(railFacets.lexicalTerms, railFacets.rawQuery, docs)
        assertThat(railScores["hi_rail"] ?: 0.0).isGreaterThan(railScores["bn_exam"] ?: 0.0)
    }

    @Test
    fun `query parser supports lakh, crore, and regional numeral monetary constraints`() {
        val aboveLakh = QueryParser.parse("tuition above 1.5 lakh", nowEpochMs = 1_765_000_000_000L)
        assertThat(aboveLakh.amountConstraint?.min).isEqualTo(150_000.0)

        val regional = QueryParser.parse("₹५०० receipt", nowEpochMs = 1_765_000_000_000L)
        assertThat(regional.amountConstraint?.exact).isEqualTo(500.0)
        assertThat(regional.amountConstraint?.currency).isEqualTo("INR")

        val bangla = QueryParser.parse("৫০০ টাকা রসিদ", nowEpochMs = 1_765_000_000_000L)
        assertThat(bangla.amountConstraint?.exact).isEqualTo(500.0)
        assertThat(bangla.amountConstraint?.currency).isEqualTo("INR")
    }
}
