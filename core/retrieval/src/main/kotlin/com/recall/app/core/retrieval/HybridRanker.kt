package com.recall.app.core.retrieval

/**
 * Combines exact entity/constraint, lexical BM25, and dense cosine candidates
 * via Reciprocal Rank Fusion (RRF) with constraint guardrails and boosts.
 */
object HybridRanker {

    data class CandidateInput(
        val id: String,
        val lexicalScore: Double,
        val semanticScore: Float?,
        val bestSemanticBlockId: String?,
        val evaluation: ConstraintMatcher.ConstraintEvaluation,
        val visualSemanticScore: Float? = null,
    )

    data class RankedCandidate(
        val id: String,
        val finalScore: Double,
        val hasLexicalMatch: Boolean,
        val semanticScore: Float?,
        val bestSemanticBlockId: String?,
        val evaluation: ConstraintMatcher.ConstraintEvaluation,
        val visualSemanticScore: Float? = null,
    )

    const val RRF_K = 60.0
    const val WEIGHT_ENTITY = 1.6
    const val WEIGHT_LEXICAL = 1.2
    const val WEIGHT_SEMANTIC = 1.0
    const val WEIGHT_VISUAL_SEMANTIC = 0.90
    const val EXACT_MISMATCH_PENALTY = 0.25
    const val MIN_SEMANTIC_SCORE = 0.25f
    const val MIN_VISUAL_SEMANTIC_SCORE = 0.22f
    const val MIN_FINAL_SCORE = 0.010

    fun rank(
        candidates: List<CandidateInput>,
        hasTextTerms: Boolean,
        preferContentDate: Boolean?,
        limit: Int,
    ): List<RankedCandidate> {
        if (candidates.isEmpty()) return emptyList()

        val entityRanks = buildRankMap(
            candidates.filter { it.evaluation.entityStrengthScore > 0.0 }
                .sortedByDescending { it.evaluation.entityStrengthScore }
                .map { it.id },
        )
        val lexicalRanks = buildRankMap(
            candidates.filter { it.lexicalScore > 0.0 }
                .sortedByDescending { it.lexicalScore }
                .map { it.id },
        )
        val semanticRanks = buildRankMap(
            candidates.filter { (it.semanticScore ?: 0f) >= MIN_SEMANTIC_SCORE }
                .sortedByDescending { it.semanticScore ?: 0f }
                .map { it.id },
        )
        val visualRanks = buildRankMap(
            candidates.filter { (it.visualSemanticScore ?: 0f) >= MIN_VISUAL_SEMANTIC_SCORE }
                .sortedByDescending { it.visualSemanticScore ?: 0f }
                .map { it.id },
        )

        val ranked = candidates.mapNotNull { candidate ->
            scoreCandidate(
                candidate = candidate,
                entityRanks = entityRanks,
                lexicalRanks = lexicalRanks,
                semanticRanks = semanticRanks,
                visualRanks = visualRanks,
                hasTextTerms = hasTextTerms,
                preferContentDate = preferContentDate,
            )
        }

        return ranked
            .sortedByDescending { it.finalScore }
            .take(limit)
    }

    private fun scoreCandidate(
        candidate: CandidateInput,
        entityRanks: Map<String, Int>,
        lexicalRanks: Map<String, Int>,
        semanticRanks: Map<String, Int>,
        visualRanks: Map<String, Int>,
        hasTextTerms: Boolean,
        preferContentDate: Boolean?,
    ): RankedCandidate? {
        var score = 0.0
        entityRanks[candidate.id]?.let { rank -> score += WEIGHT_ENTITY / (RRF_K + rank) }
        lexicalRanks[candidate.id]?.let { rank -> score += WEIGHT_LEXICAL / (RRF_K + rank) }
        semanticRanks[candidate.id]?.let { rank -> score += WEIGHT_SEMANTIC / (RRF_K + rank) }
        visualRanks[candidate.id]?.let { rank -> score += WEIGHT_VISUAL_SEMANTIC / (RRF_K + rank) }
        if (score <= 0.0) return null

        if (!candidate.evaluation.passesRequiredExactConstraints) {
            score *= EXACT_MISMATCH_PENALTY
        }
        if (hasTextTerms && isBroadTextlessHit(candidate)) {
            score *= 0.45
        }
        score += computeSignalBoost(candidate.evaluation, preferContentDate)

        if (score < MIN_FINAL_SCORE) return null
        return RankedCandidate(
            id = candidate.id,
            finalScore = score,
            hasLexicalMatch = candidate.lexicalScore > 0.0,
            semanticScore = candidate.semanticScore,
            bestSemanticBlockId = candidate.bestSemanticBlockId,
            evaluation = candidate.evaluation,
            visualSemanticScore = candidate.visualSemanticScore,
        )
    }

    private fun isBroadTextlessHit(candidate: CandidateInput): Boolean {
        val noStrongSignals = candidate.lexicalScore == 0.0 &&
            (candidate.semanticScore ?: 0f) < MIN_SEMANTIC_SCORE &&
            (candidate.visualSemanticScore ?: 0f) < MIN_VISUAL_SEMANTIC_SCORE
        val noExactHits = candidate.evaluation.matchedExactIds.isEmpty() &&
            candidate.evaluation.matchedAmountValue == null
        return noStrongSignals && noExactHits
    }

    private fun buildRankMap(orderedIds: List<String>): Map<String, Int> {
        val map = HashMap<String, Int>(orderedIds.size)
        orderedIds.forEachIndexed { idx, id -> map[id] = idx + 1 }
        return map
    }

    private fun computeSignalBoost(eval: ConstraintMatcher.ConstraintEvaluation, preferContentDate: Boolean?): Double {
        var boost = 0.0
        if (preferContentDate != false && eval.matchedContentDate) {
            boost += 0.008
        } else if (preferContentDate == false && eval.matchedCaptureDate) {
            boost += 0.008
        } else if (eval.matchedContentDate || eval.matchedCaptureDate) {
            boost += 0.004
        }
        if (eval.matchedCategories.isNotEmpty()) {
            boost += 0.005
        }
        return boost
    }
}
