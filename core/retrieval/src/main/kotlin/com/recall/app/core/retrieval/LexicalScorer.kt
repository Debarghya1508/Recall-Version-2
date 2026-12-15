package com.recall.app.core.retrieval

import com.recall.app.core.ai.IndianMultilingualNormalizer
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

    private const val K1 = 1.2
    private const val B = 0.75
    private const val SPARSE_DIRECT_DF_CUTOFF = 3
    private const val MAX_FUZZY_TOKEN_LEN = 64

    fun scoreAll(terms: List<String>, phraseQuery: String, documents: List<LexicalDocument>): Map<String, Double> {
        if (terms.isEmpty() || documents.isEmpty()) return emptyMap()

        val lowerTerms = Array(terms.size) { terms[it].lowercase(Locale.ROOT) }
        val tokenizedDocs = documents.map(::tokenizeDoc)
        val avgLen = tokenizedDocs.sumOf { it.effectiveLength } / tokenizedDocs.size.coerceAtLeast(1)
        val safeAvgLen = avgLen.coerceAtLeast(1.0)

        // Single-pass TF matrix avoids duplicate TF computation between DF calculation and BM25 scoring.
        val tfMatrix = Array(tokenizedDocs.size) { DoubleArray(lowerTerms.size) }
        val df = populateDirectTfMatrix(tokenizedDocs, lowerTerms, tfMatrix)
        applySparseFuzzyMatches(tokenizedDocs, lowerTerms, tfMatrix, df)

        return computeBm25Scores(
            tokenizedDocs = tokenizedDocs,
            lowerTerms = lowerTerms,
            tfMatrix = tfMatrix,
            df = df,
            avgLen = safeAvgLen,
            phraseQuery = phraseQuery,
        )
    }

    private fun tokenizeDoc(doc: LexicalDocument): TokenizedDoc = TokenizedDoc(
        id = doc.id,
        bodyCounts = countTerms(doc.bodyText),
        topCounts = countTerms(doc.topBlocksText),
        entityCounts = countTerms(doc.entityTokensText),
        labelCounts = countTerms(doc.collectionLabelsText),
        visualCounts = countTerms(doc.visualTokensText),
        normalizedBodyLower = doc.bodyText.lowercase(Locale.ROOT),
    )

    private fun populateDirectTfMatrix(
        docs: List<TokenizedDoc>,
        lowerTerms: Array<String>,
        tfMatrix: Array<DoubleArray>,
    ): IntArray {
        val df = IntArray(lowerTerms.size)
        for (d in docs.indices) {
            val doc = docs[d]
            val rowTf = tfMatrix[d]
            for (t in lowerTerms.indices) {
                val direct = doc.directTf(lowerTerms[t])
                rowTf[t] = direct
                if (direct > 0.0) df[t]++
            }
        }
        return df
    }

    private fun applySparseFuzzyMatches(
        docs: List<TokenizedDoc>,
        lowerTerms: Array<String>,
        tfMatrix: Array<DoubleArray>,
        df: IntArray,
    ) {
        var scratchPrev: IntArray? = null
        var scratchCurr: IntArray? = null
        for (t in lowerTerms.indices) {
            val term = lowerTerms[t]
            if (term.length !in 4..MAX_FUZZY_TOKEN_LEN || df[t] >= SPARSE_DIRECT_DF_CUTOFF) continue
            val prev = scratchPrev ?: IntArray(MAX_FUZZY_TOKEN_LEN + 1).also { scratchPrev = it }
            val curr = scratchCurr ?: IntArray(MAX_FUZZY_TOKEN_LEN + 1).also { scratchCurr = it }
            for (d in docs.indices) {
                if (tfMatrix[d][t] > 0.0) continue
                val fuzzy = docs[d].fuzzyTf(term, prev, curr)
                if (fuzzy > 0.0) {
                    tfMatrix[d][t] = fuzzy
                    df[t]++
                }
            }
        }
    }

    private fun computeBm25Scores(
        tokenizedDocs: List<TokenizedDoc>,
        lowerTerms: Array<String>,
        tfMatrix: Array<DoubleArray>,
        df: IntArray,
        avgLen: Double,
        phraseQuery: String,
    ): Map<String, Double> {
        val totalDocs = tokenizedDocs.size
        val idf = DoubleArray(lowerTerms.size) { t ->
            ln(1.0 + (totalDocs - df[t] + 0.5) / (df[t] + 0.5))
        }
        val normalizedPhrase = phraseQuery.trim().lowercase(Locale.ROOT)
        val hasMultiTermPhrase = lowerTerms.size >= 2 && normalizedPhrase.length >= 5

        val scores = HashMap<String, Double>(totalDocs)
        for (d in tokenizedDocs.indices) {
            val doc = tokenizedDocs[d]
            val rowTf = tfMatrix[d]
            val normLenRatio = doc.effectiveLength / avgLen
            var score = 0.0
            for (t in lowerTerms.indices) {
                val weightedTf = rowTf[t]
                if (weightedTf > 0.0) {
                    val denom = weightedTf + K1 * (1.0 - B + B * normLenRatio)
                    score += idf[t] * ((weightedTf * (K1 + 1.0)) / denom.coerceAtLeast(0.01))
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
        val norm = IndianMultilingualNormalizer.normalizeRegionalDigits(text)
        val counts = HashMap<String, Int>()
        val extracted = mutableListOf<String>()
        var tokenStart = -1
        for (i in norm.indices) {
            if (isWordTokenChar(norm[i])) {
                if (tokenStart < 0) tokenStart = i
            } else if (tokenStart >= 0) {
                val token = norm.substring(tokenStart, i).lowercase(Locale.ROOT)
                counts[token] = (counts[token] ?: 0) + 1
                extracted.add(token)
                tokenStart = -1
            }
        }
        if (tokenStart >= 0) {
            val token = norm.substring(tokenStart).lowercase(Locale.ROOT)
            counts[token] = (counts[token] ?: 0) + 1
            extracted.add(token)
        }
        val baseSet = extracted.toSet()
        IndianMultilingualNormalizer.expandSearchTokens(extracted.joinToString(" "), maxExtraTokens = 24)
            .forEach { expanded ->
                if (expanded !in baseSet) {
                    counts[expanded] = (counts[expanded] ?: 0) + 1
                }
            }
        return counts
    }

    private fun isWordTokenChar(ch: Char): Boolean {
        if (Character.isLetterOrDigit(ch)) return true
        val t = Character.getType(ch)
        return t == Character.NON_SPACING_MARK.toInt() ||
            t == Character.COMBINING_SPACING_MARK.toInt() ||
            t == Character.ENCLOSING_MARK.toInt()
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

        fun directTf(term: String): Double {
            val exactBody = (bodyCounts[term] ?: 0) * 1.0 + prefixMatches(bodyCounts, term) * 0.45
            val topTf = (topCounts[term] ?: 0) * 1.3
            val entityTf = (entityCounts[term] ?: 0) * 2.0
            val labelTf = (labelCounts[term] ?: 0) * 1.2
            val visualTf = (visualCounts[term] ?: 0) * 1.4 + prefixMatches(visualCounts, term) * 0.6
            return exactBody + topTf + entityTf + labelTf + visualTf
        }

        fun fuzzyTf(term: String, scratchPrev: IntArray, scratchCurr: IntArray): Double = (
            fuzzyMatches(bodyCounts, term, scratchPrev, scratchCurr) +
                fuzzyMatches(entityCounts, term, scratchPrev, scratchCurr)
            ) * 0.38

        private fun prefixMatches(counts: Map<String, Int>, term: String): Int {
            if (term.length < 4 || counts.containsKey(term)) return 0
            return counts.entries.sumOf { (k, v) -> if (k.startsWith(term)) v else 0 }
        }

        private fun fuzzyMatches(
            counts: Map<String, Int>,
            term: String,
            scratchPrev: IntArray,
            scratchCurr: IntArray,
        ): Int {
            if (counts.isEmpty()) return 0
            val maxDist = if (term.length >= 7) 2 else 1
            var hits = 0
            for ((token, count) in counts) {
                if (token.length in 4..MAX_FUZZY_TOKEN_LEN &&
                    abs(token.length - term.length) <= maxDist &&
                    token[0] == term[0]
                ) {
                    if (editDistanceBounded(term, token, maxDist, scratchPrev, scratchCurr) <= maxDist) {
                        hits += count
                    }
                }
            }
            return hits
        }
    }

    internal fun editDistanceBounded(
        a: String,
        b: String,
        maxDist: Int,
        prevBuf: IntArray = IntArray(b.length + 1),
        currBuf: IntArray = IntArray(b.length + 1),
    ): Int {
        if (a == b) return 0
        if (abs(a.length - b.length) > maxDist) return maxDist + 1
        var prev = prevBuf
        var curr = currBuf
        for (j in 0..b.length) prev[j] = j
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
