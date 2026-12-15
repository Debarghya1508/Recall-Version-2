package com.recall.app.core.model

/** Capability tier exposed by [LocalGenerationProvider] without breaking core offline search. */
enum class RagCapabilityTier {
    ESSENTIAL,
    ENHANCED,
    ADVANCED,
}

/** High-level reasoning strategy selected during bounded agentic RAG planning. */
enum class RagReasoningIntent {
    EXTRACTIVE,
    MULTI_DOC_COMPARISON,
    LATEST_VALUE,
    SUMMARIZATION,
    CROSS_MEMORY_LIST,
    CONFLICT_REVIEW,
    FALLBACK_SEARCH,
}

/** Prior conversation turn metadata passed into context resolution. */
data class ConversationTurnContext(
    val question: String,
    val resolvedQuery: String,
    val answerSummary: String?,
    val citedMemoryIds: List<String> = emptyList(),
    val topicEntities: List<String> = emptyList(),
)

/** Explicit query execution plan with hard iteration, candidate, and latency budgets. */
data class RagQueryPlan(
    val originalQuestion: String,
    val resolvedQuestion: String,
    val coreferenceApplied: Boolean,
    val subqueries: List<String>,
    val reasoningIntent: RagReasoningIntent,
    val qaIntent: QaIntent,
    val preferLatestByDate: Boolean = false,
    val compareTargets: List<String> = emptyList(),
    val maxIterations: Int = DEFAULT_MAX_ITERATIONS,
    val candidateBudget: Int = DEFAULT_CANDIDATE_BUDGET,
    val deadlineMs: Long = DEFAULT_DEADLINE_MS,
) {
    companion object {
        const val DEFAULT_MAX_ITERATIONS = 2
        const val DEFAULT_CANDIDATE_BUDGET = 12
        const val DEFAULT_DEADLINE_MS = 1_500L
    }
}

/** Untrusted instruction-override directive stripped from retrieved OCR text before reasoning. */
data class PromptInjectionFinding(
    val screenshotId: String,
    val blockId: String?,
    val patternName: String,
    val redactedSegmentCount: Int,
)

/** Factual claim backed by one or more verified source memory blocks/pages. */
data class VerifiedClaim(
    val claimId: String,
    val statement: String,
    val supportingScreenshotIds: List<String>,
    val supportingBlockIds: List<String?> = emptyList(),
    val pageNumbers: List<Int> = emptyList(),
    val verified: Boolean = true,
)

/** Conflicting evidence across matching records (never silently resolved by guessing). */
data class EvidenceConflict(
    val fieldLabel: String,
    val candidateValues: List<String>,
    val screenshotIds: List<String>,
    val resolutionNote: String,
)

/** Prompt-sanitized evidence unit ready for RAG synthesis. */
data class SanitizedEvidenceBlock(
    val screenshotId: String,
    val blockId: String?,
    val pageNumber: Int = 1,
    val safeText: String,
    val entityValues: List<String> = emptyList(),
    val eventDateMs: Long? = null,
    val sourceLabel: String? = null,
    val isSensitive: Boolean = false,
)

/** Runtime capabilities of the installed local answer generator. */
data class LocalGenerationCapabilities(
    val activeTier: RagCapabilityTier,
    val modelId: String?,
    val modelVersion: Int = 1,
    val reason: String,
)

/** Input bundle supplied to [LocalGenerationProvider]. */
data class LocalGenerationRequest(
    val question: String,
    val plan: RagQueryPlan,
    val sanitizedBlocks: List<SanitizedEvidenceBlock>,
    val deterministicAnswer: String?,
    val deterministicExplanation: String?,
    val verifiedClaims: List<VerifiedClaim>,
    val conflicts: List<EvidenceConflict>,
)

/** Generated answer payload paired with verified claims and tier metadata. */
data class LocalGenerationOutput(
    val tierUsed: RagCapabilityTier,
    val answerText: String?,
    val explanation: String?,
    val claims: List<VerifiedClaim>,
)

/**
 * Capability-aware on-device response synthesis interface supporting Essential (deterministic),
 * Enhanced (structured multi-doc synthesis), and optional audited Advanced local model tiers.
 */
interface LocalGenerationProvider {
    fun capabilities(): LocalGenerationCapabilities

    suspend fun generate(request: LocalGenerationRequest): AppResult<LocalGenerationOutput>
}

/** Resolves conversational references ("it", "that ticket") against bounded turn history. */
interface ConversationContextResolver {
    fun resolve(question: String, history: List<ConversationTurnContext>): Pair<String, Boolean>
}

/** Decomposes complex queries into bounded subqueries paired with reasoning intent. */
interface QueryDecomposer {
    fun plan(originalQuestion: String, resolvedQuestion: String, coreferenceApplied: Boolean): RagQueryPlan
}

/** Verifies every output claim against authorized retrieved source evidence. */
interface CitationValidator {
    fun validate(claims: List<VerifiedClaim>, authorizedMemoryIds: Set<String>): List<VerifiedClaim>
}
