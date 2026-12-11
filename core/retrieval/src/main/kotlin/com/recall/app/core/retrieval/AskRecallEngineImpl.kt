package com.recall.app.core.retrieval

import com.recall.app.core.common.DefaultDispatcher
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.dao.SearchBlockRow
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.AskRecallEngine
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.QaEvidence
import com.recall.app.core.model.QaIntent
import com.recall.app.core.model.QaResponse
import com.recall.app.core.model.SearchEmptyReason
import com.recall.app.core.model.SearchQuery
import com.recall.app.core.model.SearchRepository
import com.recall.app.core.model.SearchResultItem
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Deterministic, purely offline extractive QA engine (`Module 8`).
 * Routes questions by intent, runs hybrid retrieval, verifies entity provenance,
 * and falls back honestly whenever confidence is insufficient.
 */
@Singleton
class AskRecallEngineImpl @Inject constructor(
    private val searchRepository: SearchRepository,
    private val searchDao: SearchDao,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
) : AskRecallEngine {

    private val amountHelper = AskRecallAmountHelper()

    override suspend fun answer(question: String, includeSensitive: Boolean): AppResult<QaResponse> {
        val trimmed = question.trim()
        if (trimmed.isBlank()) {
            return AppResult.Failure(AppError.Validation("Enter a question to ask Recall"))
        }

        val classified = QaIntentClassifier.classify(trimmed)
        val searchResult = searchRepository.search(
            SearchQuery(
                rawText = classified.searchQueryText,
                includeSensitive = includeSensitive,
                mediaFilter = classified.mediaFilterHint,
                limit = MAX_EVIDENCE_RESULTS,
            ),
        )

        return when (searchResult) {
            is AppResult.Failure -> searchResult
            is AppResult.Success -> {
                val results = searchResult.value.results
                if (results.isEmpty()) {
                    AppResult.Success(buildEmptyQaResponse(classified.intent, searchResult.value.emptyReason))
                } else {
                    val context = hydrateEvidence(results)
                    val response = withContext(defaultDispatcher) {
                        resolveAnswer(classified, results, context)
                    }
                    AppResult.Success(response)
                }
            }
        }
    }

    private suspend fun hydrateEvidence(results: List<SearchResultItem>): HydratedQaContext =
        withContext(ioDispatcher) {
            val ids = results.take(MAX_EVIDENCE_RESULTS).map { it.screenshot.id }
            val blocksByShot = searchDao.loadAllBlocksForScreenshots(ids).groupBy { it.screenshotId }
            val entitiesByShot = searchDao.loadEntitiesForScreenshots(ids).groupBy { it.screenshotId }
            val hashesByShot = searchDao.findSha256ForScreenshots(ids).associateBy({ it.id }, { it.sha256 })
            HydratedQaContext(blocksByShot, entitiesByShot, hashesByShot)
        }

    private fun resolveAnswer(
        classified: ClassifiedQuestion,
        results: List<SearchResultItem>,
        ctx: HydratedQaContext,
    ): QaResponse {
        val outcome = runCatching {
            when (classified.intent) {
                QaIntent.AMOUNT_TOTAL -> handleTotalAmount(classified, results, ctx)
                QaIntent.AMOUNT_SINGLE -> handleSingleAmount(classified, results, ctx)
                QaIntent.DATE_DEADLINE -> handleDateDeadline(classified, results, ctx)
                QaIntent.IDENTIFIER_LOOKUP -> handleIdentifierLookup(classified, results, ctx)
                QaIntent.CONTACT_LOOKUP -> handleContactLookup(classified, results, ctx)
                QaIntent.COUNT_QUERY -> handleCountQuery(results, ctx)
                QaIntent.FALLBACK_SEARCH -> buildFallback(
                    intent = QaIntent.FALLBACK_SEARCH,
                    results = results,
                    ctx = ctx,
                    explanation = "Here are the most relevant indexed screenshots matching your question.",
                )
            }
        }.getOrElse { error ->
            logger.e(TAG, "Ask Recall QA resolution failed", error)
            buildFallback(
                intent = classified.intent,
                results = results,
                ctx = ctx,
                explanation = "Couldn't extract a single verified answer — check the cited screenshots below.",
            )
        }
        return outcome
    }

    private fun handleSingleAmount(
        classified: ClassifiedQuestion,
        results: List<SearchResultItem>,
        ctx: HydratedQaContext,
    ): QaResponse {
        val outcome = amountHelper.resolveSingleAmount(results, ctx.blocksByShot, ctx.entitiesByShot)
        val primary = outcome.primary
        return if (outcome.resolution == SingleAmountResolution.FOUND && primary != null) {
            val top = results.first()
            QaResponse(
                answerText = primary.rawValue,
                confidence = primary.confidence,
                citations = listOf(top),
                fallbackOnly = false,
                intent = classified.intent,
                explanation = "Extracted ${primary.rawValue} from highlighted text block.",
                evidenceList = listOf(
                    QaEvidence(
                        screenshotId = primary.screenshotId,
                        blockId = primary.blockId,
                        snippet = primary.snippet,
                        extractedValue = primary.rawValue,
                    ),
                ),
            )
        } else {
            val note = if (outcome.resolution == SingleAmountResolution.AMBIGUOUS) {
                "Found conflicting candidate amounts across matching receipts — verify below."
            } else {
                "Couldn't confirm an exact monetary amount — here are the closest screenshots."
            }
            buildFallback(classified.intent, results, ctx, note)
        }
    }

    private fun handleTotalAmount(
        classified: ClassifiedQuestion,
        results: List<SearchResultItem>,
        ctx: HydratedQaContext,
    ): QaResponse {
        val total = amountHelper.resolveTotalAmount(
            results = results,
            blocksByShot = ctx.blocksByShot,
            entitiesByShot = ctx.entitiesByShot,
            hashesByShot = ctx.hashesByShot,
        )
        return total?.let {
            QaResponse(
                answerText = it.formattedTotal,
                confidence = it.confidence,
                citations = it.contributors,
                fallbackOnly = false,
                intent = classified.intent,
                explanation = it.breakdown,
                evidenceList = it.evidence,
            )
        } ?: buildFallback(
            intent = classified.intent,
            results = results,
            ctx = ctx,
            explanation = "Couldn't confirm itemized amounts across matching screenshots — review matches below.",
        )
    }

    private fun handleDateDeadline(
        classified: ClassifiedQuestion,
        results: List<SearchResultItem>,
        ctx: HydratedQaContext,
    ): QaResponse {
        val top = results.first()
        val entities = ctx.entitiesByShot[top.screenshot.id].orEmpty()
        val chosen = entities.firstOrNull { it.entityType == EntityType.DEADLINE.name }
            ?: entities.firstOrNull { it.entityType == EntityType.DATE_TIME.name }

        return if (chosen != null) {
            val snippet = findBlockSnippet(top.screenshot.id, chosen.blockId, ctx.blocksByShot) ?: chosen.rawValue
            val label = if (chosen.entityType == EntityType.DEADLINE.name) "deadline" else "date"
            QaResponse(
                answerText = chosen.rawValue,
                confidence = parseConfidence(chosen.confidence),
                citations = listOf(top),
                fallbackOnly = false,
                intent = classified.intent,
                explanation = "Extracted $label from top matching screenshot.",
                evidenceList = listOf(
                    QaEvidence(
                        screenshotId = top.screenshot.id,
                        blockId = chosen.blockId,
                        snippet = snippet,
                        extractedValue = chosen.rawValue,
                    ),
                ),
            )
        } else {
            buildFallback(
                intent = classified.intent,
                results = results,
                ctx = ctx,
                explanation = "No explicit deadline entity confirmed — check relevant screenshots below.",
            )
        }
    }

    private fun handleIdentifierLookup(
        classified: ClassifiedQuestion,
        results: List<SearchResultItem>,
        ctx: HydratedQaContext,
    ): QaResponse {
        val allowedTypes = classified.subtypeHint?.let { hint ->
            if (hint == EntityType.WIFI_CONFIG) setOf(hint.name, EntityType.QR_CODE.name) else setOf(hint.name)
        } ?: defaultIdTypes
        val hits = collectMatchingEntities(results, ctx, allowedTypes, maxShots = if (classified.isListQuery) 5 else 3)
        if (hits.isEmpty()) {
            return buildFallback(
                intent = classified.intent,
                results = results,
                ctx = ctx,
                explanation = "Couldn't confirm an exact identifier — inspect matching screenshots below.",
            )
        }
        if (classified.isListQuery && hits.size >= 2) {
            return buildIdentifierListResponse(classified.intent, hits, ctx)
        }
        val (item, match) = hits.first()
        val formatted = formatEntityAnswer(match)
        val snippet = findBlockSnippet(item.screenshot.id, match.blockId, ctx.blocksByShot) ?: match.rawValue
        return QaResponse(
            answerText = formatted,
            confidence = parseConfidence(match.confidence),
            citations = listOf(item),
            fallbackOnly = false,
            intent = classified.intent,
            explanation = "Matched ${match.entityType} identifier from cited screenshot.",
            evidenceList = listOf(
                QaEvidence(
                    screenshotId = item.screenshot.id,
                    blockId = match.blockId,
                    snippet = snippet,
                    extractedValue = formatted,
                ),
            ),
        )
    }

    private fun collectMatchingEntities(
        results: List<SearchResultItem>,
        ctx: HydratedQaContext,
        allowedTypes: Set<String>,
        maxShots: Int,
    ): List<Pair<SearchResultItem, ExtractedEntityRow>> {
        val seenValues = HashSet<String>()
        val matches = mutableListOf<Pair<SearchResultItem, ExtractedEntityRow>>()
        for (item in results.take(maxShots)) {
            val match = ctx.entitiesByShot[item.screenshot.id].orEmpty()
                .firstOrNull { it.entityType in allowedTypes }
            if (match != null && seenValues.add(match.normalizedValue)) {
                matches.add(item to match)
            }
        }
        return matches
    }

    private fun buildIdentifierListResponse(
        intent: QaIntent,
        hits: List<Pair<SearchResultItem, ExtractedEntityRow>>,
        ctx: HydratedQaContext,
    ): QaResponse {
        val lines = hits.map { (_, entity) -> "• ${formatEntityAnswer(entity)}" }
        val evidence = hits.map { (item, entity) ->
            val snippet = findBlockSnippet(item.screenshot.id, entity.blockId, ctx.blocksByShot) ?: entity.rawValue
            QaEvidence(
                screenshotId = item.screenshot.id,
                blockId = entity.blockId,
                snippet = snippet,
                extractedValue = formatEntityAnswer(entity),
            )
        }
        return QaResponse(
            answerText = lines.joinToString("\n"),
            confidence = ConfidenceLevel.HIGH,
            citations = hits.map { it.first },
            fallbackOnly = false,
            intent = intent,
            explanation = "Extracted ${hits.size} distinct identifier entries from matching screenshots.",
            evidenceList = evidence,
        )
    }

    private fun formatEntityAnswer(entity: ExtractedEntityRow): String {
        if (entity.entityType != EntityType.WIFI_CONFIG.name) return entity.rawValue
        val raw = entity.rawValue
        val ssid = Regex(
            """(?:S|SSID):([^;\n]+)""",
            RegexOption.IGNORE_CASE,
        ).find(raw)?.groupValues?.getOrNull(1)?.trim()
        val pass = Regex("""(?:P|PASS|PASSWORD):([^;\n]+)""", RegexOption.IGNORE_CASE)
            .find(raw)?.groupValues?.getOrNull(1)?.trim()
        return if (!ssid.isNullOrBlank()) {
            if (!pass.isNullOrBlank()) "Wi-Fi: $ssid • Password: $pass" else "Wi-Fi: $ssid"
        } else {
            raw
        }
    }

    private fun handleContactLookup(
        classified: ClassifiedQuestion,
        results: List<SearchResultItem>,
        ctx: HydratedQaContext,
    ): QaResponse {
        val allowedTypes = classified.subtypeHint?.let { setOf(it.name) } ?: defaultContactTypes
        for (item in results.take(3)) {
            val match = ctx.entitiesByShot[item.screenshot.id].orEmpty()
                .firstOrNull { it.entityType in allowedTypes }
            if (match != null) {
                val snippet = findBlockSnippet(item.screenshot.id, match.blockId, ctx.blocksByShot) ?: match.rawValue
                return QaResponse(
                    answerText = match.rawValue,
                    confidence = parseConfidence(match.confidence),
                    citations = listOf(item),
                    fallbackOnly = false,
                    intent = classified.intent,
                    explanation = "Extracted ${match.entityType.lowercase()} from top matching screenshot.",
                    evidenceList = listOf(
                        QaEvidence(
                            screenshotId = item.screenshot.id,
                            blockId = match.blockId,
                            snippet = snippet,
                            extractedValue = match.rawValue,
                        ),
                    ),
                )
            }
        }
        return buildFallback(
            intent = classified.intent,
            results = results,
            ctx = ctx,
            explanation = "Couldn't extract a matching contact field — inspect screenshots below.",
        )
    }

    private fun handleCountQuery(results: List<SearchResultItem>, ctx: HydratedQaContext): QaResponse {
        val topScore = results.first().score
        val cutoff = maxOf(MIN_COUNT_SCORE, topScore * RELATIVE_COUNT_CUTOFF)
        val seenHashes = mutableSetOf<String>()
        val counted = results.filter { item ->
            if (item.score < cutoff) return@filter false
            val hash = ctx.hashesByShot[item.screenshot.id]
            hash == null || seenHashes.add(hash)
        }
        if (counted.isEmpty()) {
            return buildFallback(
                intent = QaIntent.COUNT_QUERY,
                results = results,
                ctx = ctx,
                explanation = "Too few high-confidence matches to provide an exact count.",
            )
        }
        val noun = if (counted.size == 1) "screenshot" else "screenshots"
        val evidence = counted.map { item ->
            val firstBlock = ctx.blocksByShot[item.screenshot.id].orEmpty().firstOrNull()
            QaEvidence(
                screenshotId = item.screenshot.id,
                blockId = firstBlock?.id,
                snippet = item.snippet ?: firstBlock?.text.orEmpty(),
                extractedValue = null,
            )
        }
        return QaResponse(
            answerText = "${counted.size} matching $noun",
            confidence = ConfidenceLevel.HIGH,
            citations = counted,
            fallbackOnly = false,
            intent = QaIntent.COUNT_QUERY,
            explanation = "Counted ${counted.size} unique matching $noun above confidence threshold.",
            evidenceList = evidence,
        )
    }

    private fun buildFallback(
        intent: QaIntent,
        results: List<SearchResultItem>,
        ctx: HydratedQaContext,
        explanation: String,
    ): QaResponse {
        val topCitations = results.take(MAX_FALLBACK_CITATIONS)
        val evidence = topCitations.map { item ->
            val firstBlock = ctx.blocksByShot[item.screenshot.id].orEmpty().firstOrNull()
            QaEvidence(
                screenshotId = item.screenshot.id,
                blockId = firstBlock?.id,
                snippet = item.snippet ?: firstBlock?.text.orEmpty(),
                extractedValue = null,
            )
        }
        return QaResponse(
            answerText = null,
            confidence = ConfidenceLevel.LOW,
            citations = topCitations,
            fallbackOnly = true,
            intent = intent,
            explanation = explanation,
            evidenceList = evidence,
        )
    }

    private fun buildEmptyQaResponse(intent: QaIntent, emptyReason: SearchEmptyReason?): QaResponse {
        val message = when (emptyReason) {
            SearchEmptyReason.NO_INDEXED_ITEMS -> "No indexed screenshots yet. Import or load demo screenshots first."
            SearchEmptyReason.SENSITIVE_EXCLUDED ->
                "Only sensitive screenshots are indexed right now and sensitive items are excluded from Ask Recall."
            else -> "Couldn't confirm an answer from your indexed screenshots."
        }
        return QaResponse(
            answerText = null,
            confidence = ConfidenceLevel.LOW,
            citations = emptyList(),
            fallbackOnly = true,
            intent = intent,
            explanation = message,
            evidenceList = emptyList(),
        )
    }

    private fun findBlockSnippet(
        screenshotId: String,
        blockId: String?,
        blocksByShot: Map<String, List<SearchBlockRow>>,
    ): String? {
        if (blockId == null) return null
        return blocksByShot[screenshotId].orEmpty().firstOrNull { it.id == blockId }?.text
    }

    private fun parseConfidence(raw: String): ConfidenceLevel = runCatching {
        ConfidenceLevel.valueOf(raw)
    }.getOrDefault(ConfidenceLevel.MEDIUM)

    private data class HydratedQaContext(
        val blocksByShot: Map<String, List<SearchBlockRow>>,
        val entitiesByShot: Map<String, List<ExtractedEntityRow>>,
        val hashesByShot: Map<String, String>,
    )

    private companion object {
        const val TAG = "AskRecallEngine"
        const val MAX_EVIDENCE_RESULTS = 10
        const val MAX_FALLBACK_CITATIONS = 5
        const val MIN_COUNT_SCORE = 0.25
        const val RELATIVE_COUNT_CUTOFF = 0.45
        val defaultIdTypes = setOf(
            EntityType.PNR.name,
            EntityType.TXN_ID.name,
            EntityType.UPI_ID.name,
            EntityType.TRACKING_ID.name,
            EntityType.WIFI_CONFIG.name,
            EntityType.QR_CODE.name,
            EntityType.BARCODE.name,
        )
        val defaultContactTypes = setOf(
            EntityType.PHONE.name,
            EntityType.EMAIL.name,
            EntityType.URL.name,
        )
    }
}
