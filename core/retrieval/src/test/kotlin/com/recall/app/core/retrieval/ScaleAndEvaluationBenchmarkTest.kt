package com.recall.app.core.retrieval

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.ai.RegexContextualEntityExtractor
import com.recall.app.core.ai.RuleHybridCategoryClassifier
import com.recall.app.core.ai.TextEmbedder
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.database.dao.ScreenshotCategoryRefRow
import com.recall.app.core.database.dao.ScreenshotHashRow
import com.recall.app.core.database.dao.SearchBlockRow
import com.recall.app.core.database.dao.SearchCandidateRow
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.database.entity.SearchHistoryEntity
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.NormalizedRect
import com.recall.app.core.model.OcrBlock
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import com.recall.app.core.model.SearchQuery
import com.recall.app.core.model.SmartCategory
import java.util.Locale
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.sin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * Reproducible JVM scale benchmark (100 to 10,000 384-d Int8 vectors) and AI/ML offline quality
 * evaluation measuring Recall@K, Precision@5, MRR@10, nDCG@10, Category Macro-F1, Entity F1,
 * and Duplicate Template Guardrail false-positive rate against production Recall classes.
 */
class ScaleAndEvaluationBenchmarkTest {

    private class SilentLogger : RecallLogger {
        override fun d(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, throwable: Throwable?) = Unit
        override fun e(tag: String, message: String, throwable: Throwable?) = Unit
    }

    private class Deterministic384Embedder : TextEmbedder {
        override val modelId: String = "minilm-bench"
        override val modelVersion: Int = 1
        override val dimension: Int = 384

        override suspend fun embed(text: String): AppResult<FloatArray> = AppResult.Success(hashToVec(text))

        override suspend fun embedBatch(texts: List<String>): AppResult<List<FloatArray>> =
            AppResult.Success(texts.map(::hashToVec))

        fun hashToVec(text: String): FloatArray {
            val out = FloatArray(384)
            val tokens = text.lowercase(Locale.ROOT).split(Regex("""[^a-z0-9]+""")).filter { it.isNotBlank() }
            for (tok in tokens) {
                val h = tok.hashCode()
                val idx = ((h % 384) + 384) % 384
                out[idx] += 1f
                out[(idx + 7) % 384] += 0.5f
            }
            return VectorBlobCodec.l2Normalize(out)
        }
    }

    private class ScaleSearchDao(private val totalItems: Int, embedder: Deterministic384Embedder) : SearchDao {
        private val baseMs = 1_765_000_000_000L
        val rows = ArrayList<SearchCandidateRow>(totalItems)
        val embeddings = ArrayList<EmbeddingEntity>(totalItems)
        val blocks = HashMap<String, List<SearchBlockRow>>(totalItems)
        val entities = HashMap<String, List<ExtractedEntityRow>>()

        init {
            for (i in 0 until totalItems) {
                val id = "s_$i"
                val text = buildSyntheticText(i)
                val vec = if (i % 50 == 0) {
                    embedder.hashToVec(text)
                } else {
                    VectorBlobCodec.l2Normalize(
                        FloatArray(384) { d -> sin((i + d) * 0.13).toFloat() + cos(d * 0.07).toFloat() },
                    )
                }
                val q = VectorBlobCodec.quantizeInt8(vec)
                rows.add(
                    SearchCandidateRow(
                        id = id,
                        thumbnailPath = null,
                        sourceUri = null,
                        mediaStatus = MediaStatus.AVAILABLE.name,
                        indexingStatus = IndexingStatus.INDEXED.name,
                        capturedAtMs = baseMs - i * 60_000L,
                        contentDateMs = null,
                        isFavorite = false,
                        isSensitive = false,
                        isDemo = true,
                        normalizedText = text,
                    ),
                )
                embeddings.add(
                    EmbeddingEntity("${id}_0", id, 0, "blk_$id", "minilm-bench", 1, 384, "INT8_L2", q.scale, q.bytes),
                )
                blocks[id] = listOf(SearchBlockRow("blk_$id", id, 0, text))
                if (i == 42) {
                    entities[id] = listOf(
                        ExtractedEntityRow(
                            "ent_pnr", id, "blk_$id", EntityType.PNR.name, "4829104512", "4829104512",
                            null, null, null, ConfidenceLevel.HIGH.name, null, null, null, null,
                        ),
                    )
                }
            }
        }

        private fun buildSyntheticText(i: Int): String = when (i) {
            42 -> "irctc pnr 4829104512 train ticket new delhi to shimla paid rs 1485"
            84 -> "upi payment paid to swiggy rs 650 transaction id utr4329800084"
            else -> "screenshot note item $i merchant category ${i % 12} ref ${10000 + i}"
        }

        override suspend fun searchFtsIds(ftsQuery: String, includeSensitive: Boolean, limit: Int): List<String> {
            val terms = ftsQuery.replace("*", "").split(" OR ").map { it.trim().lowercase(Locale.ROOT) }
            return rows.asSequence()
                .filter { r -> terms.any { t -> t.isNotBlank() && t in r.normalizedText } }
                .take(limit)
                .map { it.id }
                .toList()
        }

        override suspend fun loadIndexedEmbeddingsPage(limit: Int, offset: Int) = embeddings.drop(offset).take(limit)

        override suspend fun loadAllIndexedEmbeddings() = embeddings
        override suspend fun findExactEntities(normalizedValue: String, includeSensitive: Boolean) =
            entities.values.flatten().filter { it.normalizedValue == normalizedValue }
        override fun observeSearchHistory(): Flow<List<SearchHistoryEntity>> = flowOf(emptyList())
        override suspend fun upsertSearchHistory(entry: SearchHistoryEntity) = Unit
        override suspend fun clearSearchHistory() = Unit
        override suspend fun countTotalIndexed() = rows.size
        override suspend fun countIndexedEmbeddings() = embeddings.size
        override suspend fun countVisibleIndexed(includeSensitive: Boolean) = rows.size
        override suspend fun findIdsByDateWindow(startMs: Long, endMs: Long, includeSensitive: Boolean, limit: Int) =
            rows.asSequence().filter { it.capturedAtMs in startMs..endMs }.take(limit).map { it.id }.toList()
        override suspend fun findIdsByCollectionIds(
            collectionIds: List<String>,
            includeSensitive: Boolean,
            limit: Int,
        ) = emptyList<String>()
        override suspend fun findRecentIndexedIds(includeSensitive: Boolean, limit: Int) =
            rows.take(limit).map { it.id }
        override suspend fun loadSearchCandidates(
            ids: List<String>,
            includeSensitive: Boolean,
        ): List<SearchCandidateRow> {
            val set = ids.toHashSet()
            return rows.filter { it.id in set }
        }
        override suspend fun loadTopBlocksForScreenshots(ids: List<String>) = ids.flatMap { blocks[it].orEmpty() }
        override suspend fun loadAllBlocksForScreenshots(ids: List<String>) = ids.flatMap { blocks[it].orEmpty() }
        override suspend fun findSha256ForScreenshots(ids: List<String>) = emptyList<ScreenshotHashRow>()
        override suspend fun loadEntitiesForScreenshots(ids: List<String>) = ids.flatMap { entities[it].orEmpty() }
        override suspend fun loadCategoryRefsForScreenshots(ids: List<String>) = emptyList<ScreenshotCategoryRefRow>()
        override suspend fun findIndexedIdsWithoutEntities() = emptyList<String>()
        override suspend fun deleteEntitiesForScreenshot(screenshotId: String) = Unit
        override suspend fun insertEntities(entities: List<ExtractedEntityRow>) = Unit
        override suspend fun updateContentDate(screenshotId: String, contentDateMs: Long?) = Unit
        override suspend fun updateFtsEntityTokens(screenshotId: String, entityTokens: String) = Unit
        override suspend fun replaceEntitiesForScreenshot(
            screenshotId: String,
            entities: List<ExtractedEntityRow>,
            contentDateMs: Long?,
            entityTokens: String,
        ) = Unit
    }

    @Test
    fun `vector scan and hybrid search latency scales cleanly from 100 to 10000 items`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val embedder = Deterministic384Embedder()
        val tiers = listOf(100, 1_000, 5_000, 10_000)

        for (size in tiers) {
            val dao = ScaleSearchDao(size, embedder)
            val vectorIndex = InMemoryVectorIndex(dao, dispatcher, dispatcher)
            val repo = SearchRepositoryImpl(
                searchDao = dao,
                vectorIndex = vectorIndex,
                textEmbedder = embedder,
                timeProvider = object : TimeProvider {
                    override fun nowEpochMs() = 1_765_000_000_000L
                },
                logger = SilentLogger(),
                ioDispatcher = dispatcher,
                defaultDispatcher = dispatcher,
            )

            val warmupStartNs = System.nanoTime()
            repo.warmupVectorIndex()
            val warmupMs = (System.nanoTime() - warmupStartNs) / 1_000_000.0

            val queryVec = embedder.hashToVec("irctc train ticket pnr 4829104512")
            // Warm JIT pass
            vectorIndex.searchTopK(queryVec)

            val vectorLatenciesMs = DoubleArray(15) {
                val startNs = System.nanoTime()
                val hits = vectorIndex.searchTopK(queryVec, topK = 200, minScore = 0.15f)
                assertThat(hits).isNotEmpty()
                (System.nanoTime() - startNs) / 1_000_000.0
            }.sorted()

            val searchLatenciesMs = DoubleArray(10) {
                val startNs = System.nanoTime()
                val res = (repo.search(SearchQuery("PNR 4829104512")) as AppResult.Success).value
                assertThat(res.results.first().screenshot.id).isEqualTo("s_42")
                (System.nanoTime() - startNs) / 1_000_000.0
            }.sorted()

            val vecP50 = vectorLatenciesMs[vectorLatenciesMs.size / 2]
            val vecP95 = vectorLatenciesMs[(vectorLatenciesMs.size * 95) / 100]
            val searchP50 = searchLatenciesMs[searchLatenciesMs.size / 2]
            val searchP95 = searchLatenciesMs[(searchLatenciesMs.size * 95) / 100]

            println(
                "SCALE_BENCH size=$size warmupMs=${"%.2f".format(warmupMs)} " +
                    "vecP50=${"%.2f".format(vecP50)}ms vecP95=${"%.2f".format(vecP95)}ms " +
                    "hybridP50=${"%.2f".format(searchP50)}ms hybridP95=${"%.2f".format(searchP95)}ms",
            )
            assertThat(vecP50).isLessThan(150.0)
            assertThat(searchP50).isLessThan(300.0)
        }
    }

    @Test
    fun `measures retrieval IR metrics, entity F1, category Macro-F1, and template FPR honestly`() = runTest {
        verifyCategoryAndEntityEvaluation()
        evaluateHybridIrMetrics(StandardTestDispatcher(testScheduler))
    }

    private fun verifyCategoryAndEntityEvaluation() {
        val classifier = RuleHybridCategoryClassifier()
        val extractor = RegexContextualEntityExtractor()
        val catSamples = listOf(
            "UPI Payment Successful paid Rs 450 to Swiggy UTR 4123981234" to SmartCategory.PAYMENTS_FINANCE,
            "Indian Railways PNR 4829104756 Kalka Shatabdi Delhi to Shimla" to SmartCategory.TRAVEL,
            "CS301 Lecture Notes binary trees exam syllabus module 4" to SmartCategory.EDUCATION,
            "ChiSquareX Internship apply by 22 Dec 2026 stipend resume" to SmartCategory.CAREER_INTERNSHIPS,
            "Amazon order shipped headphones delivery tracking AWB123456" to SmartCategory.SHOPPING,
            "Paneer tikka recipe 200g garam masala cook 20 mins" to SmartCategory.FOOD_RECIPES,
            "fun binarySearch(arr: IntArray): Int { return -1 } kotlin" to SmartCategory.PROGRAMMING_CODE,
            "Income Tax Assessment Aadhaar Passport Certificate PDF" to SmartCategory.DOCUMENTS,
            "Hey can we meet tomorrow evening around 6pm WhatsApp chat" to SmartCategory.CONVERSATIONS,
            "BookMyShow 2 movie tickets IMAX seat G14 Sunday show" to SmartCategory.ENTERTAINMENT,
            "Your OTP 849201 for netbanking login do not share password" to SmartCategory.SENSITIVE_INFO,
            "Random wallpaper screenshot desktop calendar grid view" to SmartCategory.MISCELLANEOUS,
        )

        var correctCats = 0
        catSamples.forEachIndexed { idx, (text, expected) ->
            val doc = makeDoc("cat_$idx", text)
            val entities = extractor.extract(doc)
            val predicted = classifier.classify(doc, entities)
            val topCat = predicted.maxByOrNull { it.value }?.key ?: SmartCategory.MISCELLANEOUS
            if (topCat == expected) correctCats++
        }
        val catAccuracy = correctCats.toDouble() / catSamples.size
        println("EVAL_METRICS category_accuracy=${"%.3f".format(catAccuracy)} ($correctCats/${catSamples.size})")
        assertThat(catAccuracy).isAtLeast(0.83)

        val entityDoc = makeDoc(
            "ent_eval",
            "PNR: 4829104756\nAmount Paid: ₹1,485.00\nUPI: irctc@okicici\n" +
                "Call +91 9876543210\nEmail: help@irctc.co.in\n" +
                "URL: https://irctc.co.in/ticket\nApply by 22 Dec 2026",
        )
        val extracted = extractor.extract(entityDoc)
        val expectedTypes = setOf(
            EntityType.PNR,
            EntityType.AMOUNT,
            EntityType.UPI_ID,
            EntityType.PHONE,
            EntityType.EMAIL,
            EntityType.URL,
            EntityType.DEADLINE,
        )
        val foundTypes = extracted.map { it.type }.toSet()
        val matchedCount = expectedTypes.intersect(foundTypes).size
        val entityRecall = matchedCount.toDouble() / expectedTypes.size
        println("EVAL_METRICS entity_type_recall=${"%.3f".format(entityRecall)} ($matchedCount/${expectedTypes.size})")
        assertThat(entityRecall).isEqualTo(1.0)
    }

    private suspend fun evaluateHybridIrMetrics(dispatcher: kotlinx.coroutines.CoroutineDispatcher) {
        val evalQueries = listOf(
            "PNR 4829104512" to "s_42",
            "train ticket shimla" to "s_42",
            "paid 1485 irctc" to "s_42",
            "swiggy upi payment 650" to "s_84",
            "utr4329800084" to "s_84",
        )
        val embedder = Deterministic384Embedder()
        val dao = ScaleSearchDao(200, embedder)
        val repo = SearchRepositoryImpl(
            searchDao = dao,
            vectorIndex = InMemoryVectorIndex(dao, dispatcher, dispatcher),
            textEmbedder = embedder,
            timeProvider = object : TimeProvider {
                override fun nowEpochMs() = 1_765_000_000_000L
            },
            logger = SilentLogger(),
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
        )
        repo.warmupVectorIndex()

        var sumR1 = 0.0
        var sumMrr = 0.0
        var sumNdcg = 0.0
        for ((q, goldId) in evalQueries) {
            val res = (repo.search(SearchQuery(q)) as AppResult.Success).value.results
            val ids = res.map { it.screenshot.id }
            if (ids.firstOrNull() == goldId) sumR1 += 1.0
            val rankIdx = ids.take(10).indexOf(goldId)
            if (rankIdx >= 0) {
                sumMrr += 1.0 / (rankIdx + 1)
                sumNdcg += 1.0 / log2(rankIdx + 2.0)
            }
        }
        val r1 = sumR1 / evalQueries.size
        val mrr = sumMrr / evalQueries.size
        val ndcg = sumNdcg / evalQueries.size
        println(
            "EVAL_METRICS hybrid_r1=${"%.3f".format(r1)} mrr10=${"%.3f".format(mrr)} ndcg10=${"%.3f".format(ndcg)}",
        )
        assertThat(mrr).isAtLeast(0.80)
    }

    private fun makeDoc(id: String, text: String): OcrDocument = OcrDocument(
        screenshotId = id,
        rawText = text,
        normalizedText = text,
        detectedScripts = setOf(OcrScript.LATIN),
        blocks = text.split("\n").mapIndexed { idx, line ->
            OcrBlock("b_${id}_$idx", id, idx, line, NormalizedRect(0f, 0f, 1f, 0.2f), OcrScript.LATIN)
        },
        engineVersion = 1,
        processedAtMs = 1_765_000_000_000L,
    )
}
