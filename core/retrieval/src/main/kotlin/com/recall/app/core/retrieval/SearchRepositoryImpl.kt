package com.recall.app.core.retrieval

import com.recall.app.core.ai.TextEmbedder
import com.recall.app.core.common.DefaultDispatcher
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.database.dao.SearchBlockRow
import com.recall.app.core.database.dao.SearchCandidateRow
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.AskRecallEngine
import com.recall.app.core.model.DuplicateRepository
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.MemoryGraphRepository
import com.recall.app.core.model.SearchEmptyReason
import com.recall.app.core.model.SearchQuery
import com.recall.app.core.model.SearchRepository
import com.recall.app.core.model.SearchResponse
import com.recall.app.core.model.SearchResultItem
import com.recall.app.core.model.SmartCategory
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
) : SearchRepository {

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
            val candidateIds = collectCandidateIds(facets, semanticHits, query)

            if (candidateIds.isEmpty()) {
                return@withContext AppResult.Success(
                    SearchResponse(emptyList(), SearchEmptyReason.LOW_CONFIDENCE),
                )
            }

            val response = withContext(defaultDispatcher) {
                scoreAndBuildResponse(candidateIds, facets, semanticHits, query)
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
        val dbEmbedCount = searchDao.countIndexedEmbeddings()
        if (!vectorIndex.isWarmedUp() || vectorIndex.entryCount() != dbEmbedCount) {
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

    private suspend fun collectCandidateIds(
        facets: ParsedQueryFacets,
        semanticHits: Map<String, InMemoryVectorIndex.VectorHit>,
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

        if (query.categoryFilter.isNotEmpty()) {
            val allowedByCat = searchDao.findIdsByCollectionIds(
                collectionIds = query.categoryFilter.toList(),
                includeSensitive = query.includeSensitive,
                limit = MAX_CANDIDATE_POOL,
            ).toSet()
            return if (facets.normalizedQuery.isBlank()) {
                allowedByCat
            } else {
                pool.intersect(allowedByCat)
            }
        }

        if (facets.normalizedQuery.isBlank() && pool.isEmpty()) {
            pool.addAll(searchDao.findRecentIndexedIds(query.includeSensitive, query.limit))
        }

        return pool.take(MAX_CANDIDATE_POOL).toSet()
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
            HybridRanker.CandidateInput(
                id = row.id,
                lexicalScore = lexicalScores[row.id] ?: 0.0,
                semanticScore = semHit?.score,
                bestSemanticBlockId = semHit?.bestBlockId,
                evaluation = eval,
            )
        }

        val ranked = HybridRanker.rank(
            candidates = fusionInputs,
            hasTextTerms = facets.lexicalTerms.isNotEmpty(),
            preferContentDate = query.preferContentDate,
            limit = query.limit,
        )

        val items = ranked.mapNotNull { hit -> buildResultItem(hit, hydrated, facets, query.preferContentDate) }
        return if (items.isEmpty()) {
            SearchResponse(emptyList(), SearchEmptyReason.LOW_CONFIDENCE)
        } else {
            SearchResponse(items, emptyReason = null)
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
            LexicalScorer.LexicalDocument(
                id = row.id,
                bodyText = row.normalizedText,
                topBlocksText = topText,
                entityTokensText = entityText,
                collectionLabelsText = labelText,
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

        val snippet = if (row.isSensitive) {
            null
        } else {
            SnippetExtractor.extract(row.normalizedText, bestBlockText, facets)
        }
        val categories = hydrated.catsByShot[hit.id].orEmpty().mapNotNull { categoryById[it] }
        val reasons = ConstraintMatcher.buildReasons(
            eval = hit.evaluation,
            hasLexicalMatch = hit.hasLexicalMatch,
            semanticScore = hit.semanticScore,
            preferContentDate = preferContentDate,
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
            ),
            score = hit.finalScore,
            snippet = snippet,
            reasons = reasons,
        )
    }

    private companion object {
        const val TAG = "HybridSearchEngine"
        const val MAX_BRANCH_CANDIDATES = 200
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
}
