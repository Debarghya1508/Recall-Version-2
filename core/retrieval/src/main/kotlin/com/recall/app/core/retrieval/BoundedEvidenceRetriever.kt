package com.recall.app.core.retrieval

import com.recall.app.core.ai.PromptInjectionSanitizer
import com.recall.app.core.database.dao.SearchBlockRow
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.EvidenceConflict
import com.recall.app.core.model.QaEvidence
import com.recall.app.core.model.RagQueryPlan
import com.recall.app.core.model.SanitizedEvidenceBlock
import com.recall.app.core.model.SearchEmptyReason
import com.recall.app.core.model.SearchMediaFilter
import com.recall.app.core.model.SearchQuery
import com.recall.app.core.model.SearchRepository
import com.recall.app.core.model.SearchResultItem
import com.recall.app.core.model.VerifiedClaim
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

internal data class RetrievalExecutionResult(
    val results: List<SearchResultItem>,
    val emptyReason: SearchEmptyReason?,
    val iterationsRun: Int,
    val timedOut: Boolean,
)

internal data class HydratedSanitizedContext(
    val blocksByShot: Map<String, List<SearchBlockRow>>,
    val sanitizedBlocksByShot: Map<String, List<SanitizedEvidenceBlock>>,
    val entitiesByShot: Map<String, List<ExtractedEntityRow>>,
    val hashesByShot: Map<String, String>,
    val injectionsNeutralized: Int,
)

/**
 * Executes bounded multi-step retrieval across decomposed subqueries (`maxIterations <= 2`,
 * explicit candidate budget, coroutine cancellation, and deadline enforcement) and sanitizes
 * all retrieved OCR blocks before RAG synthesis.
 */
internal class BoundedEvidenceRetriever(
    private val searchRepository: SearchRepository,
    private val searchDao: SearchDao,
) {

    suspend fun retrieve(
        plan: RagQueryPlan,
        classified: ClassifiedQuestion,
        includeSensitive: Boolean,
    ): AppResult<RetrievalExecutionResult> {
        var lastEmptyReason: SearchEmptyReason? = null
        var firstFailure: AppResult.Failure? = null
        val mergedById = LinkedHashMap<String, SearchResultItem>()
        var iterationsRun = 0

        val completedWithinBudget = withTimeoutOrNull(plan.deadlineMs) {
            iterationsRun = 1
            for (subquery in plan.subqueries.take(MAX_SUBQUERIES)) {
                currentCoroutineContext().ensureActive()
                val res = searchRepository.search(
                    SearchQuery(
                        rawText = subquery,
                        includeSensitive = includeSensitive,
                        mediaFilter = classified.mediaFilterHint,
                        limit = plan.candidateBudget,
                    ),
                )
                when (res) {
                    is AppResult.Failure -> if (firstFailure == null) firstFailure = res
                    is AppResult.Success -> {
                        if (lastEmptyReason == null) lastEmptyReason = res.value.emptyReason
                        mergeResults(mergedById, res.value.results, plan.candidateBudget)
                    }
                }
            }

            if (mergedById.size < REFORMULATE_THRESHOLD && plan.maxIterations >= 2) {
                currentCoroutineContext().ensureActive()
                val relaxed = buildRelaxedQuery(plan.resolvedQuestion)
                if (relaxed.isNotBlank() && relaxed != classified.searchQueryText) {
                    iterationsRun = 2
                    val retry = searchRepository.search(
                        SearchQuery(
                            rawText = relaxed,
                            includeSensitive = includeSensitive,
                            mediaFilter = SearchMediaFilter.ALL,
                            limit = plan.candidateBudget,
                        ),
                    )
                    if (retry is AppResult.Success) {
                        mergeResults(mergedById, retry.value.results, plan.candidateBudget)
                    }
                }
            }
            true
        }

        if (firstFailure != null && mergedById.isEmpty()) {
            return firstFailure!!
        }
        val sorted = mergedById.values
            .sortedByDescending { it.score }
            .take(plan.candidateBudget)
        return AppResult.Success(
            RetrievalExecutionResult(
                results = sorted,
                emptyReason = if (sorted.isEmpty()) lastEmptyReason else null,
                iterationsRun = iterationsRun,
                timedOut = completedWithinBudget == null,
            ),
        )
    }

    suspend fun hydrateAndSanitize(results: List<SearchResultItem>, budget: Int): HydratedSanitizedContext {
        val ids = results.take(budget).map { it.screenshot.id }
        val sensitivityById = results.associate { it.screenshot.id to it.screenshot.isSensitive }
        val rawBlocks = searchDao.loadAllBlocksForScreenshots(ids)
        val entities = searchDao.loadEntitiesForScreenshots(ids).groupBy { it.screenshotId }
        val hashes = searchDao.findSha256ForScreenshots(ids).associateBy({ it.id }, { it.sha256 })

        var totalNeutralized = 0
        val safeSearchRows = mutableListOf<SearchBlockRow>()
        val sanitizedModels = mutableListOf<SanitizedEvidenceBlock>()

        for (row in rawBlocks) {
            val result = PromptInjectionSanitizer.sanitize(row.screenshotId, row.id, row.text)
            totalNeutralized += result.findings.sumOf { it.redactedSegmentCount }
            safeSearchRows += row.copy(text = result.safeText)
            sanitizedModels += SanitizedEvidenceBlock(
                screenshotId = row.screenshotId,
                blockId = row.id,
                pageNumber = parsePageHint(row.text),
                safeText = result.safeText,
                isSensitive = sensitivityById[row.screenshotId] == true,
            )
        }

        return HydratedSanitizedContext(
            blocksByShot = safeSearchRows.groupBy { it.screenshotId },
            sanitizedBlocksByShot = sanitizedModels.groupBy { it.screenshotId },
            entitiesByShot = entities,
            hashesByShot = hashes,
            injectionsNeutralized = totalNeutralized,
        )
    }

    private fun mergeResults(
        mergedById: LinkedHashMap<String, SearchResultItem>,
        incoming: List<SearchResultItem>,
        budget: Int,
    ) {
        for (item in incoming) {
            val existing = mergedById[item.screenshot.id]
            if (existing == null) {
                if (mergedById.size < budget * 2) {
                    mergedById[item.screenshot.id] = item
                }
            } else if (item.score > existing.score) {
                mergedById[item.screenshot.id] = item
            }
        }
    }

    private fun buildRelaxedQuery(question: String): String {
        val stopWords = setOf(
            "what", "when", "where", "which", "who", "how", "much", "many", "did", "was", "is",
            "are", "my", "the", "for", "with", "from", "compare", "latest", "recent", "summarize",
            "summary", "and", "or", "total", "spent", "paid", "cost", "price", "about", "find",
        )
        return question.lowercase(Locale.ROOT)
            .split(Regex("""[^\p{L}\p{M}\p{N}]+"""))
            .filter { it.length >= 3 && it !in stopWords }
            .distinct()
            .take(5)
            .joinToString(" ")
    }

    private fun parsePageHint(text: String): Int {
        val match = Regex("""(?i)\bpage\s+(\d{1,3})\b""").find(text) ?: return 1
        return match.groupValues.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(1) ?: 1
    }

    companion object {
        private const val MAX_SUBQUERIES = 3
        private const val REFORMULATE_THRESHOLD = 2

        fun defaultClaimsForEvidence(answerText: String?, evidenceList: List<QaEvidence>): List<VerifiedClaim> {
            if (answerText.isNullOrBlank() || evidenceList.isEmpty()) return emptyList()
            return listOf(
                VerifiedClaim(
                    claimId = "claim_primary_0",
                    statement = answerText,
                    supportingScreenshotIds = evidenceList.map { it.screenshotId }.distinct(),
                    supportingBlockIds = evidenceList.map { it.blockId },
                    pageNumbers = evidenceList.map { it.pageNumber },
                ),
            )
        }

        fun conflictsFromCandidates(
            fieldLabel: String,
            values: List<String>,
            screenshotIds: List<String>,
            note: String,
        ): List<EvidenceConflict> {
            val distinctVals = values.distinct()
            if (distinctVals.size < 2) return emptyList()
            return listOf(
                EvidenceConflict(
                    fieldLabel = fieldLabel,
                    candidateValues = distinctVals,
                    screenshotIds = screenshotIds.distinct(),
                    resolutionNote = note,
                ),
            )
        }
    }
}
