package com.recall.app.core.retrieval

import com.recall.app.core.ai.DominantColorAnalyzer
import com.recall.app.core.ai.PerceptualHashMath
import com.recall.app.core.database.dao.VisualSignatureRow
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MatchReason
import com.recall.app.core.model.MatchReasonType
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.model.SearchResultItem
import java.util.Locale

/**
 * Computes image-to-image visual similarity across indexed photos using
 * spatial 3x3 color layout, zero-mean perceptual hash distance, and ML Kit label/color overlap.
 */
object VisualSimilarityScorer {

    private const val MIN_VISUAL_SIMILARITY = 0.42

    fun rankSimilar(targetId: String, rows: List<VisualSignatureRow>, limit: Int = 12): List<SearchResultItem> {
        val target = rows.firstOrNull { it.id == targetId } ?: return emptyList()
        val targetTags = parseTokenSet(target.visualTags)
        val targetColors = parseTokenSet(target.dominantColors)

        return rows
            .asSequence()
            .filter { it.id != targetId }
            .mapNotNull { candidate ->
                val scored = scorePair(target, candidate, targetTags, targetColors) ?: return@mapNotNull null
                val summary = ScreenshotSummary(
                    id = candidate.id,
                    thumbnailPath = candidate.thumbnailPath,
                    sourceUri = candidate.sourceUri,
                    mediaStatus = MediaStatus.valueOf(candidate.mediaStatus),
                    indexingStatus = IndexingStatus.valueOf(candidate.indexingStatus),
                    capturedAtMs = candidate.capturedAtMs,
                    contentDateMs = candidate.contentDateMs,
                    isFavorite = candidate.isFavorite,
                    isSensitive = candidate.isSensitive,
                    isDemo = candidate.isDemo,
                    categories = emptyList(),
                    visualTags = parseDisplayList(candidate.visualTags),
                    dominantColors = parseDisplayList(candidate.dominantColors),
                    isVaulted = candidate.isVaulted,
                )
                SearchResultItem(
                    screenshot = summary,
                    score = scored.score,
                    snippet = buildString {
                        if (summary.visualTags.isNotEmpty()) append(summary.visualTags.joinToString(", "))
                        if (summary.dominantColors.isNotEmpty()) {
                            if (isNotEmpty()) append(" • ")
                            append(summary.dominantColors.joinToString(", "))
                        }
                    }.ifBlank { null },
                    reasons = scored.reasons,
                )
            }
            .sortedByDescending { it.score }
            .take(limit)
            .toList()
    }

    private data class ScoredVisualPair(val score: Double, val reasons: List<MatchReason>)

    private fun scorePair(
        target: VisualSignatureRow,
        candidate: VisualSignatureRow,
        targetTags: Set<String>,
        targetColors: Set<String>,
    ): ScoredVisualPair? {
        val colorSim = DominantColorAnalyzer.signatureSimilarity(target.colorSignature, candidate.colorSignature)
        val pSim = perceptualSim(target.phash, candidate.phash)
        val dSim = perceptualSim(target.dhash, candidate.dhash)
        val perceptual = if (pSim > 0.0 && dSim > 0.0) (pSim + dSim) * 0.5 else maxOf(pSim, dSim)

        val candTags = parseTokenSet(candidate.visualTags)
        val candColors = parseTokenSet(candidate.dominantColors)
        val tagJaccard = jaccard(targetTags, candTags)
        val colorTagJaccard = jaccard(targetColors, candColors)

        val composite = (0.45 * colorSim) + (0.30 * perceptual) + (0.15 * tagJaccard) + (0.10 * colorTagJaccard)
        if (composite < MIN_VISUAL_SIMILARITY) return null

        val reasons = buildList {
            if (tagJaccard > 0.25) add(MatchReason(MatchReasonType.VISUAL_OBJECT, "Similar objects"))
            if (colorSim >= 0.72 || colorTagJaccard > 0.3) {
                add(MatchReason(MatchReasonType.DOMINANT_COLOR, "Similar palette"))
            }
            if (perceptual >= 0.78) add(MatchReason(MatchReasonType.SEMANTIC_CONCEPT, "Similar layout"))
        }.ifEmpty { listOf(MatchReason(MatchReasonType.VISUAL_OBJECT, "Visual match")) }

        return ScoredVisualPair(composite, reasons)
    }

    private fun perceptualSim(a: Long?, b: Long?): Double {
        if (a == null || b == null) return 0.0
        val dist = PerceptualHashMath.hammingDistance(a, b)
        return (1.0 - dist / 64.0).coerceIn(0.0, 1.0)
    }

    /**
     * Scores whether two memories likely represent adjacent or related pages of the same document
     * using identical layout class, token overlap in header/title text, capture-time proximity,
     * and explicit page markers (e.g., `Page 1`, `2/4`).
     */
    fun scoreDocumentPageContinuity(
        layoutA: String,
        textA: String,
        capturedAtA: Long,
        layoutB: String,
        textB: String,
        capturedAtB: Long,
    ): Double {
        if (layoutA != layoutB || layoutA == "UNKNOWN") return 0.0
        val tokensA = headerSignatureTokens(textA)
        val tokensB = headerSignatureTokens(textB)
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0
        val titleJaccard = jaccard(tokensA, tokensB)
        val timeDeltaMs = kotlin.math.abs(capturedAtA - capturedAtB)
        val timeBonus = if (timeDeltaMs <= 15L * 60L * 1000L) 0.25 else 0.0
        val hasPageCue = PAGE_MARKER_REGEX.containsMatchIn(textA) || PAGE_MARKER_REGEX.containsMatchIn(textB)
        val pageBonus = if (hasPageCue) 0.15 else 0.0
        return (0.60 * titleJaccard + timeBonus + pageBonus).coerceIn(0.0, 1.0)
    }

    private fun headerSignatureTokens(text: String): Set<String> = text
        .lineSequence()
        .take(3)
        .flatMap { it.lowercase(Locale.ROOT).split(Regex("""[^\p{L}\p{N}]+""")).asSequence() }
        .filter { it.length >= 4 }
        .toSet()

    private val PAGE_MARKER_REGEX = Regex("""\bpage\s*\d+|\b\d+\s*/\s*\d+\b""", RegexOption.IGNORE_CASE)

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.intersect(b).size.toDouble()
        val union = a.union(b).size.toDouble().coerceAtLeast(1.0)
        return inter / union
    }

    private fun parseTokenSet(raw: String): Set<String> = raw.split(',')
        .mapNotNull { it.trim().lowercase(Locale.ROOT).takeIf(String::isNotEmpty) }
        .toSet()

    private fun parseDisplayList(raw: String): List<String> = raw.split(',')
        .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
}
