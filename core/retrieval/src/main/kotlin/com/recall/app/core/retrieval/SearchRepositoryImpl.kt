package com.recall.app.core.retrieval

import com.recall.app.core.ai.TextEmbedder
import com.recall.app.core.ai.VisionEmbeddingProvider
import com.recall.app.core.ai.VisionPreprocessor
import com.recall.app.core.common.DefaultDispatcher
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.database.dao.SearchBlockRow
import com.recall.app.core.database.dao.SearchCandidateRow
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.dao.VaultAndBatchDao
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.AskRecallEngine
import com.recall.app.core.model.DuplicateRepository
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MatchReason
import com.recall.app.core.model.MatchReasonType
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.MemoryGraphRepository
import com.recall.app.core.model.SearchEmptyReason
import com.recall.app.core.model.SearchMediaFilter
import com.recall.app.core.model.SearchQuery
import com.recall.app.core.model.SearchRepository
import com.recall.app.core.model.SearchResponse
import com.recall.app.core.model.SearchResultItem
import com.recall.app.core.model.SearchSortOrder
import com.recall.app.core.model.SmartCategory
import com.recall.app.core.model.SpendAnalyticsSummary
import com.recall.app.core.model.VectorIndexUpdater
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Offline hybrid search engine orchestrating @Fts4 lexical search, Int8 cosine vector retrieval,
 * exact entity/date/amount matching, Reciprocal Rank Fusion, and explainable snippets.
 */
@Singleton
class SearchRepositoryImpl @Inject constructor(
    private val searchDao: SearchDao,
    private val vectorIndex: InMemoryVectorIndex,
    private val textEmbedder: TextEmbedder,
    private val timeProvider: TimeProvider,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
    private val vaultAndBatchDao: VaultAndBatchDao?,
    private val visionEmbeddingProvider: VisionEmbeddingProvider? = null,
    private val vectorIndexEngine: VectorIndexEngine? = null,
) : SearchRepository {

    constructor(
        searchDao: SearchDao,
        vectorIndex: InMemoryVectorIndex,
        textEmbedder: TextEmbedder,
        timeProvider: TimeProvider,
        logger: RecallLogger,
        ioDispatcher: CoroutineDispatcher,
        defaultDispatcher: CoroutineDispatcher,
    ) : this(
        searchDao = searchDao,
        vectorIndex = vectorIndex,
        textEmbedder = textEmbedder,
        timeProvider = timeProvider,
        logger = logger,
        ioDispatcher = ioDispatcher,
        defaultDispatcher = defaultDispatcher,
        vaultAndBatchDao = null,
        visionEmbeddingProvider = null,
        vectorIndexEngine = null,
    )

    override suspend fun findVisuallySimilar(
        screenshotId: String,
        includeSensitive: Boolean,
        limit: Int,
    ): AppResult<List<SearchResultItem>> = withContext(ioDispatcher) {
        val dao = vaultAndBatchDao ?: return@withContext AppResult.Success(emptyList())
        runCatching {
            val signatures = dao.findVisualSignatures(includeSensitive)
            val ranked = withContext(defaultDispatcher) {
                VisualSimilarityScorer.rankSimilar(screenshotId, signatures, limit)
            }
            AppResult.Success(ranked)
        }.getOrElse { error ->
            logger.e(TAG, "Visual similarity search failed", error)
            AppResult.Failure(AppError.Unexpected("Visual similarity lookup failed"))
        }
    }

    override suspend fun computeSpendAnalytics(
        includeSensitive: Boolean,
        daysBack: Int,
    ): AppResult<SpendAnalyticsSummary> = withContext(ioDispatcher) {
        val dao = vaultAndBatchDao ?: return@withContext super.computeSpendAnalytics(includeSensitive, daysBack)
        runCatching {
            val nowMs = timeProvider.nowEpochMs()
            val sinceMs = (nowMs - daysBack.toLong() * 86_400_000L).coerceAtLeast(0L)
            val rows = dao.findAmountEntitiesForSpend(includeSensitive, sinceMs)
            val summary = withContext(defaultDispatcher) {
                SpendAnalyticsEngine.compute(rows, daysBack)
            }
            AppResult.Success(summary)
        }.getOrElse { error ->
            logger.e(TAG, "Spend analytics failed", error)
            AppResult.Failure(AppError.Unexpected("Unable to compute spend analytics"))
        }
    }

    override suspend fun warmupVectorIndex(): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            val count = vectorIndex.warmup(
                modelId = textEmbedder.modelId,
                modelVersion = textEmbedder.modelVersion,
                expectedDim = textEmbedder.dimension,
            )
            logger.d(TAG, "Vector index warmed up with $count chunks")
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "Failed warming vector index", error)
            AppResult.Failure(AppError.StorageIo("Unable to load semantic index"))
        }
    }

    override suspend fun search(query: SearchQuery): AppResult<SearchResponse> = withContext(ioDispatcher) {
        runCatching {
            val emptyCheck = checkAvailability(query.includeSensitive)
            if (emptyCheck != null) {
                return@withContext AppResult.Success(SearchResponse(emptyList(), emptyCheck))
            }

            ensureVectorIndexSynced()
            val facets = QueryParser.parse(query.rawText, timeProvider.nowEpochMs())
            val semanticHits = runSemanticBranch(query.rawText)
            val visualHits = runVisualSemanticBranch(query.rawText)
            val candidateIds = collectCandidateIds(facets, semanticHits, visualHits, query)

            if (candidateIds.isEmpty()) {
                return@withContext AppResult.Success(
                    SearchResponse(emptyList(), SearchEmptyReason.LOW_CONFIDENCE),
                )
            }

            val response = withContext(defaultDispatcher) {
                scoreAndBuildResponse(candidateIds, facets, semanticHits, visualHits, query)
            }
            AppResult.Success(response)
        }.getOrElse { error ->
            logger.e(TAG, "Hybrid search failed", error)
            AppResult.Failure(AppError.Unexpected("Search failed unexpectedly"))
        }
    }

    private suspend fun checkAvailability(includeSensitive: Boolean): SearchEmptyReason? {
        val totalIndexed = searchDao.countTotalIndexed()
        if (totalIndexed == 0) return SearchEmptyReason.NO_INDEXED_ITEMS
        if (!includeSensitive && searchDao.countVisibleIndexed(includeSensitive = false) == 0) {
            return SearchEmptyReason.SENSITIVE_EXCLUDED
        }
        return null
    }

    private suspend fun ensureVectorIndexSynced() {
        val expectedSpace = "${textEmbedder.modelId}_v${textEmbedder.modelVersion}_d${textEmbedder.dimension}_l2_unit"
        if (!vectorIndex.isWarmedUp() || vectorIndex.activeSpaceKey() != expectedSpace) {
            vectorIndex.warmup(
                modelId = textEmbedder.modelId,
                modelVersion = textEmbedder.modelVersion,
                expectedDim = textEmbedder.dimension,
            )
            return
        }
        val dbEmbedCount = searchDao.countIndexedEmbeddings()
        if (vectorIndex.entryCount() != dbEmbedCount) {
            vectorIndex.warmup(
                modelId = textEmbedder.modelId,
                modelVersion = textEmbedder.modelVersion,
                expectedDim = textEmbedder.dimension,
            )
        }
    }

    private suspend fun runSemanticBranch(rawText: String): Map<String, InMemoryVectorIndex.VectorHit> {
        if (rawText.isBlank()) return emptyMap()
        return when (val emb = textEmbedder.embed(rawText)) {
            is AppResult.Success -> {
                val normalized = VectorBlobCodec.l2Normalize(emb.value)
                vectorIndex.searchTopK(
                    queryNormalized = normalized,
                    topK = MAX_BRANCH_CANDIDATES,
                    minScore = HybridRanker.MIN_SEMANTIC_SCORE,
                ).associateBy { it.screenshotId }
            }
            is AppResult.Failure -> {
                logger.w(TAG, "Query embedding unavailable; continuing with lexical/entity search")
                emptyMap()
            }
        }
    }

    private suspend fun runVisualSemanticBranch(rawText: String): Map<String, InMemoryVectorIndex.VectorHit> {
        val provider = visionEmbeddingProvider
        val engine = vectorIndexEngine
        val space = if (rawText.isBlank()) null else provider?.activeProvenance()
        var hits: Map<String, InMemoryVectorIndex.VectorHit> = emptyMap()
        if (provider != null && engine != null && space != null) {
            engine.loadOrCreate(space) { emptyList() }
            if (engine.activeCount(space) > 0) {
                val emb = provider.embedTextQuery(rawText)
                if (emb is AppResult.Success) {
                    val normalized = VisionPreprocessor.l2Normalize(emb.value)
                    hits = engine.searchTopK(
                        space = space,
                        queryNormalized = normalized,
                        topK = MAX_BRANCH_CANDIDATES,
                        minScore = HybridRanker.MIN_VISUAL_SEMANTIC_SCORE,
                    ).associateBy { it.screenshotId }
                }
            }
        }
        return hits
    }

    private suspend fun collectCandidateIds(
        facets: ParsedQueryFacets,
        semanticHits: Map<String, InMemoryVectorIndex.VectorHit>,
        visualHits: Map<String, InMemoryVectorIndex.VectorHit>,
        query: SearchQuery,
    ): Set<String> {
        val pool = LinkedHashSet<String>()

        if (facets.ftsMatchQuery.isNotBlank()) {
            val ftsIds = runCatching {
                searchDao.searchFtsIds(
                    ftsQuery = facets.ftsMatchQuery,
                    includeSensitive = query.includeSensitive,
                    limit = MAX_BRANCH_CANDIDATES,
                )
            }.getOrDefault(emptyList())
            pool.addAll(ftsIds)
        }

        pool.addAll(semanticHits.keys)
        pool.addAll(visualHits.keys)

        facets.exactIdentifiers.forEach { id ->
            val entityMatches = searchDao.findExactEntities(
                normalizedValue = id.lowercase(),
                includeSensitive = query.includeSensitive,
            )
            entityMatches.forEach { pool.add(it.screenshotId) }
        }

        facets.temporalConstraint?.let { tc ->
            val dateIds = searchDao.findIdsByDateWindow(
                startMs = tc.startEpochMs,
                endMs = tc.endEpochMs,
                includeSensitive = query.includeSensitive,
                limit = MAX_BRANCH_CANDIDATES,
            )
            pool.addAll(dateIds)
            // When month/day is mentioned without numeric timestamp in older rows, also inspect recent pool.
            if (tc.monthNumber != null && pool.size < MAX_BRANCH_CANDIDATES) {
                pool.addAll(searchDao.findRecentIndexedIds(query.includeSensitive, MAX_BRANCH_CANDIDATES))
            }
        }

        // Typo & visual-attribute recovery pool when direct lexical/vector hits are sparse.
        if (pool.size < 12 && (facets.isVisualAppearanceHint || facets.lexicalTerms.any { it.length >= 4 })) {
            pool.addAll(searchDao.findRecentIndexedIds(query.includeSensitive, MAX_FUZZY_POOL))
        }

        val constrainedIds = applyStructuredFilters(pool, facets, query)
        if (constrainedIds != null) return constrainedIds

        if (facets.normalizedQuery.isBlank() && pool.isEmpty()) {
            pool.addAll(searchDao.findRecentIndexedIds(query.includeSensitive, query.limit))
        }

        return pool.take(MAX_CANDIDATE_POOL).toSet()
    }

    private suspend fun applyStructuredFilters(
        pool: Set<String>,
        facets: ParsedQueryFacets,
        query: SearchQuery,
    ): Set<String>? {
        val hasCategory = query.categoryFilter.isNotEmpty()
        val hasMediaFilter = query.mediaFilter != SearchMediaFilter.ALL
        val hasDateRange = query.dateFromMs != null || query.dateToMs != null
        if (!hasCategory && !hasMediaFilter && !hasDateRange) return null

        var allowed: Set<String>? = null
        if (hasCategory) {
            allowed = searchDao.findIdsByCollectionIds(
                collectionIds = query.categoryFilter.toList(),
                includeSensitive = query.includeSensitive,
                limit = MAX_CANDIDATE_POOL,
            ).toSet()
        }
        val mediaAllowed = resolveMediaFilterIds(query)
        if (mediaAllowed != null) {
            allowed = allowed?.intersect(mediaAllowed) ?: mediaAllowed
        }
        if (hasDateRange) {
            val from = query.dateFromMs ?: 0L
            val to = query.dateToMs ?: Long.MAX_VALUE
            val dateAllowed = vaultAndBatchDao?.findFilteredIds(
                includeSensitive = query.includeSensitive,
                favoritesOnly = false,
                fromMs = from,
                toMs = to,
                limit = MAX_CANDIDATE_POOL,
            )?.toSet() ?: searchDao.findIdsByDateWindow(from, to, query.includeSensitive, MAX_CANDIDATE_POOL).toSet()
            allowed = allowed?.intersect(dateAllowed) ?: dateAllowed
        }
        val finalAllowed = allowed.orEmpty()
        return if (facets.normalizedQuery.isBlank()) finalAllowed else pool.intersect(finalAllowed)
    }

    private suspend fun resolveMediaFilterIds(query: SearchQuery): Set<String>? {
        val dao = vaultAndBatchDao ?: return null
        return when (query.mediaFilter) {
            SearchMediaFilter.ALL -> null
            SearchMediaFilter.HAS_QR_BARCODE -> dao.findQrAndBarcodeIds(
                query.includeSensitive,
                MAX_CANDIDATE_POOL,
            ).toSet()
            SearchMediaFilter.VAULTED_ONLY -> {
                if (query.includeSensitive) dao.findVaultedIds(MAX_CANDIDATE_POOL).toSet() else emptySet()
            }
            SearchMediaFilter.VISUAL_NO_TEXT -> dao.findVisualOnlyIds(
                query.includeSensitive,
                MAX_CANDIDATE_POOL,
            ).toSet()
            SearchMediaFilter.FAVORITES_ONLY -> dao.findFilteredIds(
                includeSensitive = query.includeSensitive,
                favoritesOnly = true,
                fromMs = 0L,
                toMs = Long.MAX_VALUE,
                limit = MAX_CANDIDATE_POOL,
            ).toSet()
        }
    }

    private data class HydratedCandidates(
        val rowsById: Map<String, SearchCandidateRow>,
        val blocksByShot: Map<String, List<SearchBlockRow>>,
        val entitiesByShot: Map<String, List<ExtractedEntityRow>>,
        val catsByShot: Map<String, Set<String>>,
    )

    private suspend fun scoreAndBuildResponse(
        candidateIds: Set<String>,
        facets: ParsedQueryFacets,
        semanticHits: Map<String, InMemoryVectorIndex.VectorHit>,
        visualHits: Map<String, InMemoryVectorIndex.VectorHit>,
        query: SearchQuery,
    ): SearchResponse {
        val hydrated = hydrateCandidates(candidateIds, query.includeSensitive)
        val lexicalScores = computeLexicalScores(hydrated, facets)

        val fusionInputs = hydrated.rowsById.values.map { row ->
            val eval = ConstraintMatcher.evaluate(
                facets = facets,
                normalizedText = row.normalizedText,
                capturedAtMs = row.capturedAtMs,
                contentDateMs = row.contentDateMs,
                entities = hydrated.entitiesByShot[row.id].orEmpty(),
                categoryIds = hydrated.catsByShot[row.id].orEmpty(),
                preferContentDate = query.preferContentDate,
            )
            val semHit = semanticHits[row.id]
            val visHit = visualHits[row.id]
            val visualAttrBoost = computeVisualAttributeBoost(row, facets)
            HybridRanker.CandidateInput(
                id = row.id,
                lexicalScore = (lexicalScores[row.id] ?: 0.0) + visualAttrBoost,
                semanticScore = semHit?.score,
                bestSemanticBlockId = semHit?.bestBlockId,
                evaluation = eval,
                visualSemanticScore = visHit?.score,
            )
        }

        val ranked = HybridRanker.rank(
            candidates = fusionInputs,
            hasTextTerms = facets.lexicalTerms.isNotEmpty(),
            preferContentDate = query.preferContentDate,
            limit = query.limit,
        ).ifEmpty {
            if (facets.normalizedQuery.isBlank()) {
                hydrated.rowsById.values
                    .sortedByDescending { it.contentDateMs ?: it.capturedAtMs }
                    .take(query.limit)
                    .map { row ->
                        HybridRanker.RankedCandidate(
                            id = row.id,
                            finalScore = 1.0,
                            hasLexicalMatch = false,
                            semanticScore = null,
                            bestSemanticBlockId = null,
                            evaluation = ConstraintMatcher.ConstraintEvaluation(),
                        )
                    }
            } else {
                emptyList()
            }
        }

        val unsortedItems = ranked.mapNotNull { hit -> buildResultItem(hit, hydrated, facets, query.preferContentDate) }
        val items = sortItems(unsortedItems, hydrated, query.sortBy)
        return if (items.isEmpty()) {
            SearchResponse(emptyList(), SearchEmptyReason.LOW_CONFIDENCE)
        } else {
            SearchResponse(items, emptyReason = null)
        }
    }

    private fun sortItems(
        items: List<SearchResultItem>,
        hydrated: HydratedCandidates,
        sortBy: SearchSortOrder,
    ): List<SearchResultItem> = when (sortBy) {
        SearchSortOrder.RELEVANCE -> items
        SearchSortOrder.NEWEST -> items.sortedByDescending { it.screenshot.contentDateMs ?: it.screenshot.capturedAtMs }
        SearchSortOrder.OLDEST -> items.sortedBy { it.screenshot.contentDateMs ?: it.screenshot.capturedAtMs }
        SearchSortOrder.AMOUNT_DESC -> items.sortedByDescending { item ->
            hydrated.entitiesByShot[item.screenshot.id]
                .orEmpty()
                .filter { it.entityType == EntityType.AMOUNT.name }
                .mapNotNull { it.numericValue }
                .maxOrNull() ?: Double.MIN_VALUE
        }
    }

    private suspend fun hydrateCandidates(candidateIds: Set<String>, includeSensitive: Boolean): HydratedCandidates {
        val rows = ArrayList<SearchCandidateRow>(candidateIds.size)
        val blocksByShot = HashMap<String, List<SearchBlockRow>>()
        val entitiesByShot = HashMap<String, List<ExtractedEntityRow>>()
        val catsByShot = HashMap<String, Set<String>>()

        candidateIds.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
            rows.addAll(searchDao.loadSearchCandidates(chunk, includeSensitive))
            searchDao.loadTopBlocksForScreenshots(chunk)
                .groupBy { it.screenshotId }
                .forEach { (k, v) -> blocksByShot[k] = v }
            searchDao.loadEntitiesForScreenshots(chunk)
                .groupBy { it.screenshotId }
                .forEach { (k, v) -> entitiesByShot[k] = v }
            searchDao.loadCategoryRefsForScreenshots(chunk)
                .groupBy { it.screenshotId }
                .forEach { (k, v) -> catsByShot[k] = v.map { it.collectionId }.toSet() }
        }
        return HydratedCandidates(
            rowsById = rows.associateBy { it.id },
            blocksByShot = blocksByShot,
            entitiesByShot = entitiesByShot,
            catsByShot = catsByShot,
        )
    }

    private fun computeLexicalScores(hydrated: HydratedCandidates, facets: ParsedQueryFacets): Map<String, Double> {
        val lexicalDocs = hydrated.rowsById.values.map { row ->
            val topText = hydrated.blocksByShot[row.id].orEmpty().joinToString(" ") { it.text }
            val entityText = hydrated.entitiesByShot[row.id].orEmpty().joinToString(" ") {
                "${it.rawValue} ${it.normalizedValue}"
            }
            val labelText = hydrated.catsByShot[row.id].orEmpty()
                .mapNotNull { categoryById[it]?.displayName }
                .joinToString(" ")
            val visualText = "${row.visualTags} ${row.dominantColors}".trim()
            LexicalScorer.LexicalDocument(
                id = row.id,
                bodyText = row.normalizedText,
                topBlocksText = topText,
                entityTokensText = entityText,
                collectionLabelsText = labelText,
                visualTokensText = visualText,
            )
        }
        return LexicalScorer.scoreAll(
            terms = facets.lexicalTerms,
            phraseQuery = facets.normalizedQuery,
            documents = lexicalDocs,
        )
    }

    private fun buildResultItem(
        hit: HybridRanker.RankedCandidate,
        hydrated: HydratedCandidates,
        facets: ParsedQueryFacets,
        preferContentDate: Boolean?,
    ): SearchResultItem? {
        val row = hydrated.rowsById[hit.id] ?: return null
        val blocks = hydrated.blocksByShot[hit.id].orEmpty()
        val bestBlockText = hit.bestSemanticBlockId?.let { blkId ->
            blocks.firstOrNull { it.id == blkId }?.text
        } ?: blocks.firstOrNull()?.text

        val visualTagsList = row.visualTags.split(',').mapNotNull { it.trim().takeIf(String::isNotEmpty) }
        val dominantColorsList = row.dominantColors.split(',').mapNotNull { it.trim().takeIf(String::isNotEmpty) }
        val visualFallback = buildVisualSummary(visualTagsList, dominantColorsList)

        val snippet = if (row.isSensitive) {
            null
        } else {
            SnippetExtractor.extract(row.normalizedText, bestBlockText, facets, visualFallback)
        }
        val categories = hydrated.catsByShot[hit.id].orEmpty().mapNotNull { categoryById[it] }
        val baseReasons = ConstraintMatcher.buildReasons(
            eval = hit.evaluation,
            hasLexicalMatch = hit.hasLexicalMatch,
            semanticScore = hit.semanticScore,
            preferContentDate = preferContentDate,
        )
        val reasons = augmentVisualReasons(
            baseReasons = baseReasons,
            visualTags = visualTagsList,
            dominantColors = dominantColorsList,
            entities = hydrated.entitiesByShot[hit.id].orEmpty(),
            facets = facets,
            visualSemanticScore = hit.visualSemanticScore,
        )

        return SearchResultItem(
            screenshot = com.recall.app.core.model.ScreenshotSummary(
                id = row.id,
                thumbnailPath = row.thumbnailPath,
                sourceUri = row.sourceUri,
                mediaStatus = MediaStatus.valueOf(row.mediaStatus),
                indexingStatus = IndexingStatus.valueOf(row.indexingStatus),
                capturedAtMs = row.capturedAtMs,
                contentDateMs = row.contentDateMs,
                isFavorite = row.isFavorite,
                isSensitive = row.isSensitive,
                isDemo = row.isDemo,
                categories = categories,
                visualTags = visualTagsList,
                dominantColors = dominantColorsList,
                isVaulted = row.isVaulted,
            ),
            score = hit.finalScore,
            snippet = snippet,
            reasons = reasons,
        )
    }

    private fun buildVisualSummary(tags: List<String>, colors: List<String>): String? {
        if (tags.isEmpty() && colors.isEmpty()) return null
        return buildString {
            if (tags.isNotEmpty()) append("Objects: ${tags.take(3).joinToString(", ")}")
            if (colors.isNotEmpty()) {
                if (isNotEmpty()) append(" • ")
                append("Colors: ${colors.take(3).joinToString(", ")}")
            }
        }
    }

    private fun computeVisualAttributeBoost(row: SearchCandidateRow, facets: ParsedQueryFacets): Double {
        if (!facets.isVisualAppearanceHint) return 0.0
        val attr = facets.visualAttributeTerms
        val colorSet = row.dominantColors.lowercase().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val tagTokens = row.visualTags.lowercase().split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val normalizedColors = colorSet + buildSet {
            if ("black" in colorSet) add("dark")
            if ("white" in colorSet) add("light")
        }
        val colorHits = attr.count { it in normalizedColors }
        val tagHits = attr.count { it in tagTokens }
        return (colorHits * 0.45) + (tagHits * 0.35)
    }

    private fun augmentVisualReasons(
        baseReasons: List<MatchReason>,
        visualTags: List<String>,
        dominantColors: List<String>,
        entities: List<ExtractedEntityRow>,
        facets: ParsedQueryFacets,
        visualSemanticScore: Float? = null,
    ): List<MatchReason> {
        val extras = mutableListOf<MatchReason>()
        if ((visualSemanticScore ?: 0f) >= HybridRanker.MIN_VISUAL_SEMANTIC_SCORE) {
            extras += MatchReason(MatchReasonType.VISUAL_SEMANTIC, "Visual semantic match")
        }
        val termsLower = facets.lexicalTerms.map { it.lowercase() }.toSet()
        val matchedObj = visualTags.firstOrNull { tag ->
            tag.lowercase().split(' ').any { it in termsLower }
        }
        if (matchedObj != null) {
            extras += MatchReason(MatchReasonType.VISUAL_OBJECT, "Object: $matchedObj")
        }
        val matchedColor = dominantColors.firstOrNull { col ->
            val lower = col.lowercase()
            lower in termsLower ||
                (lower == "black" && "dark" in termsLower) ||
                (lower == "white" && "light" in termsLower)
        }
        if (matchedColor != null) {
            extras += MatchReason(MatchReasonType.DOMINANT_COLOR, "Color: $matchedColor")
        }
        val qrTypes = setOf(EntityType.QR_CODE.name, EntityType.BARCODE.name, EntityType.WIFI_CONFIG.name)
        val hasQr = entities.any { it.entityType in qrTypes }
        val wantsQr = termsLower.any { it in setOf("qr", "barcode", "wifi") }
        if (hasQr && wantsQr) {
            extras += MatchReason(MatchReasonType.QR_BARCODE, "QR / Barcode")
        }
        return (extras + baseReasons).distinctBy { it.label }.take(4)
    }

    private companion object {
        const val TAG = "HybridSearchEngine"
        const val MAX_BRANCH_CANDIDATES = 200
        const val MAX_FUZZY_POOL = 250
        const val MAX_CANDIDATE_POOL = 400
        const val SQLITE_BIND_CHUNK_SIZE = 500
        val categoryById = SmartCategory.entries.associateBy { it.collectionId }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RetrievalModule {
    @Binds
    @Singleton
    abstract fun bindSearchRepository(impl: SearchRepositoryImpl): SearchRepository

    @Binds
    @Singleton
    abstract fun bindAskRecallEngine(impl: AskRecallEngineImpl): AskRecallEngine

    @Binds
    @Singleton
    abstract fun bindMemoryGraphRepository(impl: MemoryGraphRepositoryImpl): MemoryGraphRepository

    @Binds
    @Singleton
    abstract fun bindDuplicateRepository(impl: DuplicateRepositoryImpl): DuplicateRepository

    @Binds
    @Singleton
    abstract fun bindVectorIndexEngine(impl: PersistentQuantizedVectorEngine): VectorIndexEngine

    @Binds
    @Singleton
    abstract fun bindVectorIndexUpdater(impl: RetrievalVectorIndexUpdater): VectorIndexUpdater
}
