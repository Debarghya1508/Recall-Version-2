package com.recall.app.core.retrieval

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.ai.DominantColorAnalyzer
import com.recall.app.core.database.dao.SpendEntityRow
import com.recall.app.core.database.dao.VisualSignatureRow
import org.junit.Test

class EnhancedRetrievalTest {

    @Test
    fun `lexical scorer supports visual tokens and typo tolerant fuzzy matching`() {
        val shirtDoc = LexicalScorer.LexicalDocument(
            id = "shirt",
            bodyText = "",
            topBlocksText = "",
            entityTokensText = "",
            collectionLabelsText = "Shopping",
            visualTokensText = "Shirt Clothing Blue White",
        )
        val ticketDoc = LexicalScorer.LexicalDocument(
            id = "ticket",
            bodyText = "IndiGo Flight Booking Mumbai Bengaluru PNR AB12CD",
            topBlocksText = "IndiGo Flight Booking",
            entityTokensText = "AB12CD",
            collectionLabelsText = "Travel",
        )

        val visualScores = LexicalScorer.scoreAll(
            terms = listOf("blue", "shirt"),
            phraseQuery = "blue shirt",
            documents = listOf(shirtDoc, ticketDoc),
        )
        assertThat(visualScores["shirt"]).isGreaterThan(0.0)
        assertThat(visualScores["ticket"]).isNull()

        // Misspelled "indgo" -> matches "IndiGo" cleanly via bounded edit distance <= 1
        val fuzzyScores = LexicalScorer.scoreAll(
            terms = listOf("indgo"),
            phraseQuery = "indgo",
            documents = listOf(shirtDoc, ticketDoc),
        )
        assertThat(fuzzyScores["ticket"]).isGreaterThan(0.0)
    }

    @Test
    fun `visual similarity scorer ranks similar palette and object tags above unrelated photo`() {
        val bluePixels = IntArray(24 * 24) { 0xFF1E40AF.toInt() }
        val cyanBluePixels = IntArray(24 * 24) { 0xFF2563EB.toInt() }
        val greenPixels = IntArray(24 * 24) { 0xFF15803D.toInt() }

        val sigBlue = DominantColorAnalyzer.analyzePixels(bluePixels, 24, 24).colorSignature
        val sigBlue2 = DominantColorAnalyzer.analyzePixels(cyanBluePixels, 24, 24).colorSignature
        val sigGreen = DominantColorAnalyzer.analyzePixels(greenPixels, 24, 24).colorSignature

        val rows = listOf(
            visualRow("target", "Shirt, Clothing", "Blue", sigBlue, dhash = 100L, phash = 200L),
            visualRow("match", "Shirt, Denim", "Blue", sigBlue2, dhash = 102L, phash = 202L),
            visualRow("other", "Plant, Leaf", "Green", sigGreen, dhash = -1L, phash = -1L),
        )

        val ranked = VisualSimilarityScorer.rankSimilar("target", rows, limit = 5)
        assertThat(ranked).isNotEmpty()
        assertThat(ranked.first().screenshot.id).isEqualTo("match")
    }

    @Test
    fun `spend analytics deduplicates receipt subtotals and duplicate captures across currencies`() {
        val baseMs = 1_765_400_000_000L
        val rows = listOf(
            // Invoice 1: subtotal 500 + total 590 -> keeps primary 590
            SpendEntityRow("s1", "Rs 500", "500.00", 500.0, "INR", baseMs, baseMs, baseMs, "Payments & Finance"),
            SpendEntityRow("s1", "Rs 590", "590.00", 590.0, "INR", baseMs, baseMs, baseMs, "Payments & Finance"),
            // Near-duplicate capture of same day/amount -> deduplicated
            SpendEntityRow("s2", "Rs 590", "590.00", 590.0, "INR", baseMs, baseMs, baseMs, "Payments & Finance"),
            // Distinct flight booking
            SpendEntityRow("s3", "Rs 5400", "5400.00", 5400.0, "INR", baseMs + 86_400_000L, baseMs, null, "Travel"),
            // Distinct USD software receipt
            SpendEntityRow("s4", "$20", "20.00", 20.0, "USD", baseMs + 172_800_000L, baseMs, null, "Documents"),
        )

        val summary = SpendAnalyticsEngine.compute(rows, windowDays = 90)
        assertThat(summary.receiptCount).isEqualTo(3)
        val inr = summary.totalsByCurrency.first { it.currency == "INR" }
        assertThat(inr.totalAmount).isWithin(0.01).of(5990.0)
        assertThat(inr.transactionCount).isEqualTo(2)
        val usd = summary.totalsByCurrency.first { it.currency == "USD" }
        assertThat(usd.totalAmount).isWithin(0.01).of(20.0)
    }

    private fun visualRow(id: String, tags: String, colors: String, sig: ByteArray, dhash: Long, phash: Long) =
        VisualSignatureRow(
            id = id,
            thumbnailPath = null,
            sourceUri = null,
            mediaStatus = "AVAILABLE",
            indexingStatus = "INDEXED",
            capturedAtMs = 1000L,
            contentDateMs = null,
            isFavorite = false,
            isSensitive = false,
            isDemo = false,
            visualTags = tags,
            dominantColors = colors,
            colorSignature = sig,
            dhash = dhash,
            phash = phash,
            isVaulted = false,
        )
}
