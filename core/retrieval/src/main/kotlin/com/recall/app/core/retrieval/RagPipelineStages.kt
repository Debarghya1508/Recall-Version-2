package com.recall.app.core.retrieval

import com.recall.app.core.model.CitationValidator
import com.recall.app.core.model.ConversationContextResolver
import com.recall.app.core.model.ConversationTurnContext
import com.recall.app.core.model.QueryDecomposer
import com.recall.app.core.model.RagQueryPlan
import com.recall.app.core.model.RagReasoningIntent
import com.recall.app.core.model.VerifiedClaim
import java.util.Locale

/**
 * Resolves anaphoric follow-up references ("it", "that ticket", "its deadline") against
 * prior in-session conversation turns while leaving self-contained queries unchanged.
 */
internal object DefaultConversationContextResolver : ConversationContextResolver {

    private val pronounCueRegex = Regex(
        """(?i)\b(?:it|its|that|this|those|these|them|same|there|former|latter)\b""" +
            """|(?:\b(?:the|that)\s+(?:ticket|receipt|bill|invoice|booking|flight|train|order|internship|doc)\b)""",
    )

    override fun resolve(question: String, history: List<ConversationTurnContext>): Pair<String, Boolean> {
        val trimmed = question.trim()
        val extraTokens = if (trimmed.isBlank() || history.isEmpty() || !pronounCueRegex.containsMatchIn(trimmed)) {
            emptyList()
        } else {
            resolveExtraAnchorTokens(trimmed, history)
        }
        return if (extraTokens.isEmpty()) {
            trimmed to false
        } else {
            "$trimmed (${extraTokens.joinToString(" ")})" to true
        }
    }

    private fun resolveExtraAnchorTokens(question: String, history: List<ConversationTurnContext>): List<String> {
        val anchorTurn = history.lastOrNull {
            it.topicEntities.isNotEmpty() || it.resolvedQuery.isNotBlank()
        } ?: return emptyList()
        val topicHint = anchorTurn.topicEntities.take(2).joinToString(" ").ifBlank {
            extractAnchorKeywords(anchorTurn.resolvedQuery)
        }
        if (topicHint.isBlank()) return emptyList()
        val existingLower = question.lowercase(Locale.ROOT)
        return topicHint.split(Regex("""\s+"""))
            .filter { token -> token.length >= 2 && token.lowercase(Locale.ROOT) !in existingLower }
    }

    private fun extractAnchorKeywords(priorQuery: String): String {
        val stopWords = setOf(
            "how", "much", "did", "was", "is", "are", "the", "my", "for", "on", "of",
            "when", "what", "who", "where", "which", "tell", "me", "find", "show", "pay", "spend",
        )
        return QaIntentClassifier.classify(priorQuery).searchQueryText
            .split(Regex("""[^\p{L}\p{M}\p{N}]+"""))
            .filter { it.length >= 3 && it.lowercase(Locale.ROOT) !in stopWords }
            .take(3)
            .joinToString(" ")
    }
}

/**
 * Plans bounded query decomposition (`<= 3` subqueries, `maxIterations = 2`, `candidateBudget = 12`,
 * `deadlineMs = 1500L`) and selects multi-document reasoning mode when warranted.
 */
internal object DefaultQueryDecomposer : QueryDecomposer {

    private val compareCues = listOf("compare ", " vs ", " versus ", "difference between ")
    private val latestCues = listOf("latest ", "most recent ", "newest ", "last updated", "current ")
    private val summaryCues = listOf("summarize ", "summary of ", "overview of ")

    override fun plan(originalQuestion: String, resolvedQuestion: String, coreferenceApplied: Boolean): RagQueryPlan {
        val classified = QaIntentClassifier.classify(resolvedQuestion)
        val lower = resolvedQuestion.lowercase(Locale.ROOT)
        val reasoningIntent = selectReasoningIntent(lower, classified)
        val targets = extractTargets(classified.searchQueryText, reasoningIntent)
        val subqueries = buildSubqueries(classified.searchQueryText, targets)

        return RagQueryPlan(
            originalQuestion = originalQuestion.trim(),
            resolvedQuestion = resolvedQuestion,
            coreferenceApplied = coreferenceApplied,
            subqueries = subqueries,
            reasoningIntent = reasoningIntent,
            qaIntent = classified.intent,
            preferLatestByDate = reasoningIntent == RagReasoningIntent.LATEST_VALUE,
            compareTargets = targets,
            maxIterations = RagQueryPlan.DEFAULT_MAX_ITERATIONS,
            candidateBudget = RagQueryPlan.DEFAULT_CANDIDATE_BUDGET,
            deadlineMs = RagQueryPlan.DEFAULT_DEADLINE_MS,
        )
    }

    private fun selectReasoningIntent(lower: String, classified: ClassifiedQuestion): RagReasoningIntent = when {
        compareCues.any { it in lower } -> RagReasoningIntent.MULTI_DOC_COMPARISON
        latestCues.any { it in lower } -> RagReasoningIntent.LATEST_VALUE
        summaryCues.any { it in lower } -> RagReasoningIntent.SUMMARIZATION
        classified.isListQuery -> RagReasoningIntent.CROSS_MEMORY_LIST
        else -> RagReasoningIntent.EXTRACTIVE
    }

    private fun extractTargets(strippedQuery: String, intent: RagReasoningIntent): List<String> {
        if (intent != RagReasoningIntent.MULTI_DOC_COMPARISON) return emptyList()
        val cleaned = strippedQuery
            .replace(Regex("""(?i)\b(?:compare|difference\s+between|costs?|prices?)\b"""), " ")
            .trim()
        return cleaned.split(Regex("""(?i)\s+(?:and|vs\.?|versus|with)\s+"""))
            .map { it.trim() }
            .filter { it.length >= 2 }
            .take(MAX_SUBQUERIES)
    }

    private fun buildSubqueries(strippedQuery: String, compareTargets: List<String>): List<String> {
        val seeds = LinkedHashSet<String>()
        if (compareTargets.size >= 2) {
            compareTargets.forEach { seeds += it }
        }
        val compoundParts = strippedQuery.split(Regex("""(?i)\s+(?:and|or)\s+"""))
            .map { it.trim() }
            .filter { it.length >= 3 }
        if (compoundParts.size in 2..MAX_SUBQUERIES) {
            seeds += compoundParts
        }
        if (strippedQuery.isNotBlank()) {
            seeds += strippedQuery
        }
        return seeds.take(MAX_SUBQUERIES).ifEmpty { listOf(strippedQuery) }
    }

    private const val MAX_SUBQUERIES = 3
}

/**
 * Verifies every factual claim cites authorized retrieved screenshot IDs so unsupported statements
 * are stripped cleanly before rendering.
 */
internal object DefaultCitationValidator : CitationValidator {
    override fun validate(claims: List<VerifiedClaim>, authorizedMemoryIds: Set<String>): List<VerifiedClaim> =
        claims.filter { claim ->
            claim.statement.isNotBlank() &&
                claim.supportingScreenshotIds.isNotEmpty() &&
                claim.supportingScreenshotIds.all { it in authorizedMemoryIds }
        }
}
