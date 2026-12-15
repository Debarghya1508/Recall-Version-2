package com.recall.app.core.retrieval

import com.recall.app.core.ai.TieredLocalGenerationProvider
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
import com.recall.app.core.model.ConversationTurnContext
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.EvidenceConflict
import com.recall.app.core.model.LocalGenerationProvider
import com.recall.app.core.model.LocalGenerationRequest
import com.recall.app.core.model.QaEvidence
import com.recall.app.core.model.QaIntent
import com.recall.app.core.model.QaResponse
import com.recall.app.core.model.RagCapabilityTier
import com.recall.app.core.model.RagQueryPlan
import com.recall.app.core.model.SearchEmptyReason
import com.recall.app.core.model.SearchRepository
import com.recall.app.core.model.SearchResultItem
import com.recall.app.core.model.VerifiedClaim
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Bounded, injection-hardened, evidence-grounded offline RAG engine (`Module 8` / Phase 19).
 * Combines coreference resolution, bounded iterative retrieval, prompt sanitization,
 * deterministic numeric/date/ID extraction, citation verification, and tiered local synthesis.
 */
@Singleton
class AskRecallEngineImpl @Inject constructor(
    private val searchRepository: SearchRepository,
    private val searchDao: SearchDao,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
    private val localGenerationProvider: LocalGenerationProvider,
) : AskRecallEngine {

    constructor(
        searchRepository: SearchRepository,
        searchDao: SearchDao,
        logger: RecallLogger,
        ioDispatcher: CoroutineDispatcher,
        defaultDispatcher: CoroutineDispatcher,
    ) : this(
        searchRepository = searchRepository,
        searchDao = searchDao,
        logger = logger,
        ioDispatcher = ioDispatcher,
        defaultDispatcher = defaultDispatcher,
        localGenerationProvider = TieredLocalGenerationProvider(logger = logger, optionalModelDir = null),
    )

    private val amountHelper = AskRecallAmountHelper()
    private val retriever = BoundedEvidenceRetriever(searchRepository, searchDao)
    private val multiDocSynthesizer = RagMultiDocSynthesizer(amountHelper)

    override suspend fun answer(question: String, includeSensitive: Boolean): AppResult<QaResponse> =
        answerConversational(question, emptyList(), includeSensitive)

    override suspend fun answerConversational(
        question: String,
        history: List<ConversationTurnContext>,
        includeSensitive: Boolean,
    ): AppResult<QaResponse> {
        val trimmed = question.trim()
        if (trimmed.isBlank()) {
            return AppResult.Failure(AppError.Validation("Enter a question to ask Recall"))
        }

        val (resolvedQuestion, coreferenceApplied) = DefaultConversationContextResolver.resolve(trimmed, history)
        val plan = DefaultQueryDecomposer.plan(trimmed, resolvedQuestion, coreferenceApplied)
        val classified = QaIntentClassifier.classify(resolvedQuestion)

        val retrieval = when (val res = retriever.retrieve(plan, classified, includeSensitive)) {
            is AppResult.Failure -> return res
            is AppResult.Success -> res.value
        }
        val results = retrieval.results
        if (results.isEmpty()) {
            val response = buildEmptyQaResponse(plan.qaIntent, retrieval.emptyReason).copy(
                capabilityTier = localGenerationProvider.capabilities().activeTier,
                resolvedQuestion = if (coreferenceApplied) resolvedQuestion else null,
                reasoningSteps = buildTrace(plan, retrieval, injectionsNeutralized = 0),
            )
            return AppResult.Success(response)
        }

        val hydrated = withContext(ioDispatcher) {
            retriever.hydrateAndSanitize(results, plan.candidateBudget)
        }
        val finalized = withContext(defaultDispatcher) {
            executeReasoningPipeline(trimmed, plan, classified, retrieval, hydrated)
        }
        return AppResult.Success(finalized)
    }

    private suspend fun executeReasoningPipeline(
        originalQuestion: String,
        plan: RagQueryPlan,
        classified: ClassifiedQuestion,
        retrieval: RetrievalExecutionResult,
        ctx: HydratedSanitizedContext,
    ): QaResponse {
        val results = retrieval.results
        val trace = buildTrace(plan, retrieval, ctx.injectionsNeutralized)
        val multiDoc = multiDocSynthesizer.synthesize(plan, results, ctx.sanitizedBlocksByShot, ctx.entitiesByShot)
        val base = if (multiDoc != null) {
            QaResponse(
                answerText = multiDoc.draftAnswer,
                confidence = multiDoc.confidence,
                citations = multiDoc.citations,
                fallbackOnly = multiDoc.fallbackOnly,
                intent = classified.intent,
                explanation = multiDoc.explanation,
                evidenceList = multiDoc.evidenceList,
                verifiedClaims = multiDoc.claims,
                conflicts = multiDoc.conflicts,
                abstained = multiDoc.fallbackOnly,
            )
        } else {
            resolveDeterministicAnswer(classified, results, ctx)
        }

        return verifyAndGenerate(originalQuestion, plan, results, ctx, base, trace)
    }

    private suspend fun verifyAndGenerate(
        question: String,
        plan: RagQueryPlan,
        results: List<SearchResultItem>,
        ctx: HydratedSanitizedContext,
        base: QaResponse,
        trace: List<String>,
    ): QaResponse {
        val authorizedIds = results.map { it.screenshot.id }.toSet()
        val rawClaims = base.verifiedClaims.ifEmpty {
            BoundedEvidenceRetriever.defaultClaimsForEvidence(base.answerText, base.evidenceList)
        }
        val verifiedClaims = DefaultCitationValidator.validate(rawClaims, authorizedIds)

        if (!base.fallbackOnly && verifiedClaims.isEmpty()) {
            return buildFallback(
                intent = base.intent,
                results = results,
                ctx = ctx,
                explanation = "Verification abstained because claims lacked authorized source citations.",
                conflicts = base.conflicts,
            ).copy(
                capabilityTier = localGenerationProvider.capabilities().activeTier,
                reasoningSteps = trace + "Citation check abstained",
                resolvedQuestion = if (plan.coreferenceApplied) plan.resolvedQuestion else null,
                promptInjectionsNeutralized = ctx.injectionsNeutralized,
            )
        }

        val generation = runGenerationProvider(question, plan, ctx, base, verifiedClaims)
        return base.copy(
            answerText = generation.answerText,
            explanation = generation.explanation,
            capabilityTier = generation.tierUsed,
            verifiedClaims = generation.claims,
            abstained = base.fallbackOnly,
            reasoningSteps = trace + "Verified ${generation.claims.size} grounded claim(s)",
            resolvedQuestion = if (plan.coreferenceApplied) plan.resolvedQuestion else null,
            promptInjectionsNeutralized = ctx.injectionsNeutralized,
        )
    }

    private suspend fun runGenerationProvider(
        question: String,
        plan: RagQueryPlan,
        ctx: HydratedSanitizedContext,
        base: QaResponse,
        verifiedClaims: List<VerifiedClaim>,
    ): GeneratedSummary {
        if (base.fallbackOnly) {
            return GeneratedSummary(
                tierUsed = localGenerationProvider.capabilities().activeTier,
                answerText = base.answerText,
                explanation = base.explanation,
                claims = verifiedClaims,
            )
        }
        val sanitizedBlocks = ctx.sanitizedBlocksByShot.values.flatten().take(MAX_CONTEXT_BLOCKS)
        val result = localGenerationProvider.generate(
            LocalGenerationRequest(
                question = question,
                plan = plan,
                sanitizedBlocks = sanitizedBlocks,
                deterministicAnswer = base.answerText,
                deterministicExplanation = base.explanation,
                verifiedClaims = verifiedClaims,
                conflicts = base.conflicts,
            ),
        )
        return when (result) {
            is AppResult.Success -> GeneratedSummary(
                tierUsed = result.value.tierUsed,
                answerText = result.value.answerText ?: base.answerText,
                explanation = result.value.explanation ?: base.explanation,
                claims = result.value.claims.ifEmpty { verifiedClaims },
            )
            is AppResult.Failure -> GeneratedSummary(
                tierUsed = RagCapabilityTier.ESSENTIAL,
                answerText = base.answerText,
                explanation = base.explanation,
                claims = verifiedClaims,
            )
        }
    }

    private fun resolveDeterministicAnswer(
        classified: ClassifiedQuestion,
        results: List<SearchResultItem>,
        ctx: HydratedSanitizedContext,
    ): QaResponse = runCatching {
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

    private fun handleSingleAmount(
        classified: ClassifiedQuestion,
        results: List<SearchResultItem>,
        ctx: HydratedSanitizedContext,
    ): QaResponse {
        val outcome = amountHelper.resolveSingleAmount(results, ctx.blocksByShot, ctx.entitiesByShot)
        val primary = outcome.primary
        if (outcome.resolution == SingleAmountResolution.FOUND && primary != null) {
            val top = results.first()
            return QaResponse(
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
                        pageNumber = pageForBlock(primary.screenshotId, primary.blockId, ctx),
                    ),
                ),
            )
        }
        val conflicts = if (outcome.resolution == SingleAmountResolution.AMBIGUOUS) {
            BoundedEvidenceRetriever.conflictsFromCandidates(
                fieldLabel = "Monetary amount",
                values = outcome.conflictingCandidates.map { it.rawValue },
                screenshotIds = outcome.conflictingCandidates.map { it.screenshotId },
                note = "Multiple distinct candidate amounts found; verify the source screenshots.",
            )
        } else {
            emptyList()
        }
        val note = if (conflicts.isNotEmpty()) {
            "Found conflicting candidate amounts across matching receipts — verify below."
        } else {
            "Couldn't confirm an exact monetary amount — here are the closest screenshots."
        }
        return buildFallback(classified.intent, results, ctx, note, conflicts)
    }

    private fun handleTotalAmount(
        classified: ClassifiedQuestion,
        results: List<SearchResultItem>,
        ctx: HydratedSanitizedContext,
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
        ctx: HydratedSanitizedContext,
    ): QaResponse {
        val top = results.first()
        val chosen = pickDateEntity(ctx.entitiesByShot[top.screenshot.id].orEmpty())
            ?: return buildFallback(
                intent = classified.intent,
                results = results,
                ctx = ctx,
                explanation = "No explicit deadline entity confirmed — check relevant screenshots below.",
            )
        val rivalCandidates = results.drop(1).take(2).mapNotNull { item ->
            pickDateEntity(ctx.entitiesByShot[item.screenshot.id].orEmpty())?.let { item.screenshot.id to it }
        }
        val conflicts = BoundedEvidenceRetriever.conflictsFromCandidates(
            fieldLabel = "Deadline / date",
            values = listOf(chosen.rawValue) + rivalCandidates.map { it.second.rawValue },
            screenshotIds = listOf(top.screenshot.id) + rivalCandidates.map { it.first },
            note = "Other matching records list additional dates; selected top-ranked document.",
        )
        val snippet = findBlockSnippet(top.screenshot.id, chosen.blockId, ctx.blocksByShot) ?: chosen.rawValue
        val label = if (chosen.entityType == EntityType.DEADLINE.name) "deadline" else "date"
        return QaResponse(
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
                    pageNumber = pageForBlock(top.screenshot.id, chosen.blockId, ctx),
                ),
            ),
            conflicts = conflicts,
        )
    }

    private fun handleIdentifierLookup(
        classified: ClassifiedQuestion,
        results: List<SearchResultItem>,
        ctx: HydratedSanitizedContext,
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
                    pageNumber = pageForBlock(item.screenshot.id, match.blockId, ctx),
                ),
            ),
        )
    }

    private fun collectMatchingEntities(
        results: List<SearchResultItem>,
        ctx: HydratedSanitizedContext,
        allowedTypes: Set<String>,
        maxShots: Int,
    ): List<Pair<SearchResultItem, ExtractedEntityRow>> {
        val seenValues = HashSet<String>()
        val matches = mutableListOf<Pair<SearchResultItem, ExtractedEntityRow>>()
        for (item in results.take(maxShots)) {
            val match = ctx.entitiesByShot[item.screenshot.id].orEmpty().firstOrNull { it.entityType in allowedTypes }
            if (match != null && seenValues.add(match.normalizedValue)) {
                matches.add(item to match)
            }
        }
        return matches
    }

    private fun buildIdentifierListResponse(
        intent: QaIntent,
        hits: List<Pair<SearchResultItem, ExtractedEntityRow>>,
        ctx: HydratedSanitizedContext,
    ): QaResponse {
        val lines = hits.map { (_, entity) -> "• ${formatEntityAnswer(entity)}" }
        val evidence = hits.map { (item, entity) ->
            val snippet = findBlockSnippet(item.screenshot.id, entity.blockId, ctx.blocksByShot) ?: entity.rawValue
            QaEvidence(
                screenshotId = item.screenshot.id,
                blockId = entity.blockId,
                snippet = snippet,
                extractedValue = formatEntityAnswer(entity),
                pageNumber = pageForBlock(item.screenshot.id, entity.blockId, ctx),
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
        val ssid = Regex("""(?:S|SSID):([^;\n]+)""", RegexOption.IGNORE_CASE)
            .find(raw)?.groupValues?.getOrNull(1)?.trim()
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
        ctx: HydratedSanitizedContext,
    ): QaResponse {
        val allowedTypes = classified.subtypeHint?.let { setOf(it.name) } ?: defaultContactTypes
        for (item in results.take(3)) {
            val match = ctx.entitiesByShot[item.screenshot.id].orEmpty().firstOrNull { it.entityType in allowedTypes }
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
                            pageNumber = pageForBlock(item.screenshot.id, match.blockId, ctx),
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

    private fun handleCountQuery(results: List<SearchResultItem>, ctx: HydratedSanitizedContext): QaResponse {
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
                pageNumber = pageForBlock(item.screenshot.id, firstBlock?.id, ctx),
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
        ctx: HydratedSanitizedContext,
        explanation: String,
        conflicts: List<EvidenceConflict> = emptyList(),
    ): QaResponse {
        val topCitations = results.take(MAX_FALLBACK_CITATIONS)
        val evidence = topCitations.map { item ->
            val firstBlock = ctx.blocksByShot[item.screenshot.id].orEmpty().firstOrNull()
            QaEvidence(
                screenshotId = item.screenshot.id,
                blockId = firstBlock?.id,
                snippet = item.snippet ?: firstBlock?.text.orEmpty(),
                extractedValue = null,
                pageNumber = pageForBlock(item.screenshot.id, firstBlock?.id, ctx),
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
            conflicts = conflicts,
            abstained = true,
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
            abstained = true,
        )
    }

    private fun pickDateEntity(entities: List<ExtractedEntityRow>): ExtractedEntityRow? =
        entities.firstOrNull { it.entityType == EntityType.DEADLINE.name }
            ?: entities.firstOrNull { it.entityType == EntityType.DATE_TIME.name }

    private fun pageForBlock(screenshotId: String, blockId: String?, ctx: HydratedSanitizedContext): Int =
        ctx.sanitizedBlocksByShot[screenshotId].orEmpty()
            .firstOrNull { it.blockId == blockId }?.pageNumber ?: 1

    private fun findBlockSnippet(
        screenshotId: String,
        blockId: String?,
        blocksByShot: Map<String, List<SearchBlockRow>>,
    ): String? = if (blockId ==
        null
    ) {
        null
    } else {
        blocksByShot[screenshotId].orEmpty().firstOrNull { it.id == blockId }?.text
    }

    private fun buildTrace(
        plan: RagQueryPlan,
        retrieval: RetrievalExecutionResult,
        injectionsNeutralized: Int,
    ): List<String> = buildList {
        if (plan.coreferenceApplied) add("Resolved follow-up reference")
        add("Mode: ${plan.reasoningIntent.name.lowercase().replace('_', ' ')}")
        add("Retrieved ${retrieval.results.size} candidate(s) in ${retrieval.iterationsRun} step(s)")
        if (retrieval.timedOut) add("Applied deadline budget safely")
        if (injectionsNeutralized > 0) add("Stripped $injectionsNeutralized untrusted directive(s)")
    }

    private fun parseConfidence(raw: String): ConfidenceLevel = runCatching {
        ConfidenceLevel.valueOf(raw)
    }.getOrDefault(ConfidenceLevel.MEDIUM)

    private data class GeneratedSummary(
        val tierUsed: RagCapabilityTier,
        val answerText: String?,
        val explanation: String?,
        val claims: List<VerifiedClaim>,
    )

    private companion object {
        const val TAG = "AskRecallEngine"
        const val MAX_FALLBACK_CITATIONS = 5
        const val MAX_CONTEXT_BLOCKS = 18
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
