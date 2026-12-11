package com.recall.app.core.retrieval

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln

/**
 * Pure Kotlin field-weighted BM25 lexical scorer over OCR body, top blocks, entities,
 * collection labels, and visual tags/colors with bounded typo tolerance.
 */
object LexicalScorer {

    data class LexicalDocument(
        val id: String,
        val bodyText: String,
        val topBlocksText: String,
        val entityTokensText: String,
        val collectionLabelsText: String,
        val visualTokensText: String = "",
    )

    private val splitRegex = Regex("""[^\p{L}\p{N}]+""")
    private const val K1 = 1.2
    private const val B = 0.75

    fun scoreAll(terms: List<String>, phraseQuery: String, documents: List<LexicalDocument>): Map<String, Double> {
        if (terms.isEmpty() || documents.isEmpty()) return emptyMap()

        val tokenizedDocs = documents.map { doc ->
            TokenizedDoc(
                id = doc.id,
                bodyCounts = countTerms(doc.bodyText),
                topCounts = countTerms(doc.topBlocksText),
                entityCounts = countTerms(doc.entityTokensText),
                labelCounts = countTerms(doc.collectionLabelsText),
                visualCounts = countTerms(doc.visualTokensText),
                normalizedBodyLower = doc.bodyText.lowercase(Locale.ROOT),
            )
        }

        val avgLen = tokenizedDocs
            .map { it.effectiveLength }
            .average()
            .coerceAtLeast(1.0)
        val totalDocs = tokenizedDocs.size

        val idfByTerm = terms.associateWith { term ->
            val lower = term.lowercase(Locale.ROOT)
            val df = tokenizedDocs.count { doc -> doc.containsTerm(lower) }
            ln(1.0 + (totalDocs - df + 0.5) / (df + 0.5))
        }

        val normalizedPhrase = phraseQuery.trim().lowercase(Locale.ROOT)
        val hasMultiTermPhrase = terms.size >= 2 && normalizedPhrase.length >= 5

        val scores = HashMap<String, Double>(tokenizedDocs.size)
        for (doc in tokenizedDocs) {
            var score = 0.0
            for (term in terms) {
                val lower = term.lowercase(Locale.ROOT)
                val weightedTf = doc.weightedTf(lower)
                if (weightedTf > 0.0) {
                    val idf = idfByTerm[term] ?: 0.0
                    val denom = weightedTf + K1 * (1.0 - B + B * (doc.effectiveLength / avgLen))
                    score += idf * ((weightedTf * (K1 + 1.0)) / denom.coerceAtLeast(0.01))
                }
            }
            if (score > 0.0 && hasMultiTermPhrase && doc.normalizedBodyLower.contains(normalizedPhrase)) {
                score *= 1.20
            }
            if (score > 0.0) {
                scores[doc.id] = score
            }
        }
        return scores
    }

    private fun countTerms(text: String): Map<String, Int> {
        if (text.isBlank()) return emptyMap()
        val counts = HashMap<String, Int>()
        text.lowercase(Locale.ROOT)
            .split(splitRegex)
            .filter { it.isNotBlank() }
            .forEach { token -> counts[token] = (counts[token] ?: 0) + 1 }
        return counts
    }

    private class TokenizedDoc(
        val id: String,
        val bodyCounts: Map<String, Int>,
        val topCounts: Map<String, Int>,
        val entityCounts: Map<String, Int>,
        val labelCounts: Map<String, Int>,
        val visualCounts: Map<String, Int>,
        val normalizedBodyLower: String,
    ) {
        val effectiveLength: Double = (
            bodyCounts.values.sum() +
                topCounts.values.sum() * 1.3 +
                entityCounts.values.sum() * 2.0 +
                labelCounts.values.sum() * 1.2 +
                visualCounts.values.sum() * 1.4
            ).coerceAtLeast(1.0)

        fun containsTerm(term: String): Boolean = weightedTf(term) > 0.0

        fun weightedTf(term: String): Double {
            val exactBody = (bodyCounts[term] ?: 0) * 1.0 + prefixMatches(bodyCounts, term) * 0.45
            val topTf = (topCounts[term] ?: 0) * 1.3
            val entityTf = (entityCounts[term] ?: 0) * 2.0
            val labelTf = (labelCounts[term] ?: 0) * 1.2
            val visualTf = (visualCounts[term] ?: 0) * 1.4 + prefixMatches(visualCounts, term) * 0.6
            val direct = exactBody + topTf + entityTf + labelTf + visualTf
            if (direct > 0.0) return direct
            return (fuzzyMatches(bodyCounts, term) + fuzzyMatches(entityCounts, term)) * 0.38
        }

        private fun prefixMatches(counts: Map<String, Int>, term: String): Int {
            if (term.length < 4 || counts.containsKey(term)) return 0
            return counts.entries.sumOf { (k, v) -> if (k.startsWith(term)) v else 0 }
        }

        private fun fuzzyMatches(counts: Map<String, Int>, term: String): Int {
            if (term.length < 4 || counts.isEmpty()) return 0
            val maxDist = if (term.length >= 7) 2 else 1
            var hits = 0
            for ((token, count) in counts) {
                if (token.length >= 4 && abs(token.length - term.length) <= maxDist && token[0] == term[0]) {
                    if (editDistanceBounded(term, token, maxDist) <= maxDist) {
                        hits += count
                    }
                }
            }
            return hits
        }
    }

    internal fun editDistanceBounded(a: String, b: String, maxDist: Int): Int {
        if (a == b) return 0
        if (abs(a.length - b.length) > maxDist) return maxDist + 1
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            var rowMin = curr[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
                if (curr[j] < rowMin) rowMin = curr[j]
            }
            if (rowMin > maxDist) return maxDist + 1
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
