package com.recall.app.core.retrieval

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LexicalScorerTest {

    @Test
    fun `entity tokens and top blocks outweigh plain body occurrences`() {
        val docs = listOf(
            LexicalScorer.LexicalDocument(
                id = "body_only",
                bodyText = "general notes referencing binary trees later",
                topBlocksText = "lecture summary",
                entityTokensText = "",
                collectionLabelsText = "Education",
            ),
            LexicalScorer.LexicalDocument(
                id = "top_and_phrase",
                bodyText = "Python binary search algorithm implementation",
                topBlocksText = "Python binary search",
                entityTokensText = "",
                collectionLabelsText = "Programming & Code",
            ),
        )

        val scores = LexicalScorer.scoreAll(
            terms = listOf("python", "binary", "search"),
            phraseQuery = "python binary search",
            documents = docs,
        )

        assertThat(scores["top_and_phrase"] ?: 0.0).isGreaterThan(scores["body_only"] ?: 0.0)
    }

    @Test
    fun `exact identifier match ranks entity-backed document ahead of noisy text`() {
        val docs = listOf(
            LexicalScorer.LexicalDocument(
                id = "noise",
                bodyText = "train ticket booking summary without number",
                topBlocksText = "train ticket",
                entityTokensText = "",
                collectionLabelsText = "Travel",
            ),
            LexicalScorer.LexicalDocument(
                id = "exact_pnr",
                bodyText = "IRCTC reservation confirmation train ticket 4829104512",
                topBlocksText = "PNR 4829104512",
                entityTokensText = "4829104512",
                collectionLabelsText = "Travel",
            ),
        )

        val scores = LexicalScorer.scoreAll(
            terms = listOf("train", "ticket", "4829104512"),
            phraseQuery = "train ticket 4829104512",
            documents = docs,
        )

        assertThat(scores["exact_pnr"] ?: 0.0).isGreaterThan(scores["noise"] ?: 0.0)
    }
}
