package com.recall.app.core.retrieval

import java.util.Locale

/**
 * Extracts concise highlighted text snippets around matched terms or top OCR blocks.
 */
object SnippetExtractor {

    private const val MAX_SNIPPET_CHARS = 140

    fun extract(
        normalizedText: String,
        preferredBlockText: String?,
        facets: ParsedQueryFacets,
        visualFallbackSummary: String? = null,
    ): String? {
        val candidateSource = normalizedText.trim()
        if (candidateSource.isEmpty()) {
            val block = preferredBlockText?.trim()?.take(MAX_SNIPPET_CHARS)?.ifEmpty { null }
            return block ?: visualFallbackSummary?.trim()?.take(MAX_SNIPPET_CHARS)?.ifEmpty { null }
        }

        val lower = candidateSource.lowercase(Locale.ROOT)
        val anchorTerms = facets.exactIdentifiers.map { it.lowercase(Locale.ROOT) } +
            facets.lexicalTerms.map { it.lowercase(Locale.ROOT) }

        val matchIndex = anchorTerms
            .asSequence()
            .filter { it.length >= 2 }
            .map { lower.indexOf(it) }
            .filter { it >= 0 }
            .minOrNull()

        if (matchIndex != null) {
            return sliceWindow(candidateSource, matchIndex)
        }

        val blockText = preferredBlockText?.trim()
        if (!blockText.isNullOrEmpty()) {
            return ellipsizeEnd(blockText, MAX_SNIPPET_CHARS)
        }
        return ellipsizeEnd(candidateSource, MAX_SNIPPET_CHARS)
    }

    private fun sliceWindow(text: String, centerIndex: Int): String {
        val half = MAX_SNIPPET_CHARS / 2
        val rawStart = (centerIndex - half).coerceAtLeast(0)
        val start = if (rawStart > 0) {
            val spaceIdx = text.indexOf(' ', rawStart)
            if (spaceIdx in rawStart..(centerIndex)) spaceIdx + 1 else rawStart
        } else {
            0
        }
        val rawEnd = (start + MAX_SNIPPET_CHARS).coerceAtMost(text.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (rawEnd < text.length) "…" else ""
        return prefix + text.substring(start, rawEnd).trim() + suffix
    }

    private fun ellipsizeEnd(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        return text.take(maxChars - 1).trimEnd() + "…"
    }
}
