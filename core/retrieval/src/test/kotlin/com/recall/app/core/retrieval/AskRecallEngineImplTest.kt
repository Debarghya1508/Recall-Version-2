package com.recall.app.core.retrieval

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.RecallLogger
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
import com.recall.app.core.model.QaIntent
import com.recall.app.core.model.ScreenshotSummary
import com.recall.app.core.model.SearchQuery
import com.recall.app.core.model.SearchRepository
import com.recall.app.core.model.SearchResponse
import com.recall.app.core.model.SearchResultItem
import com.recall.app.core.model.SmartCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

class AskRecallEngineImplTest {

    private class NoOpLogger : RecallLogger {
        override fun d(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, throwable: Throwable?) = Unit
        override fun e(tag: String, message: String, throwable: Throwable?) = Unit
    }

    private class StubSearchRepo(private val provider: (SearchQuery) -> List<SearchResultItem>) : SearchRepository {
        override suspend fun search(query: SearchQuery): AppResult<SearchResponse> =
            AppResult.Success(SearchResponse(results = provider(query), emptyReason = null))

        override suspend fun warmupVectorIndex(): AppResult<Unit> = AppResult.Success(Unit)
    }

    private class FakeQaSearchDao : SearchDao {
        val blocks = mutableListOf<SearchBlockRow>()
        val entities = mutableListOf<ExtractedEntityRow>()
        val hashes = mutableListOf<ScreenshotHashRow>()

        override suspend fun searchFtsIds(ftsQuery: String, includeSensitive: Boolean, limit: Int) = emptyList<String>()
        override suspend fun loadIndexedEmbeddingsPage(limit: Int, offset: Int) = emptyList<EmbeddingEntity>()
        override suspend fun loadAllIndexedEmbeddings() = emptyList<EmbeddingEntity>()
        override suspend fun findExactEntities(normalizedValue: String, includeSensitive: Boolean) =
            emptyList<ExtractedEntityRow>()
        override fun observeSearchHistory(): Flow<List<SearchHistoryEntity>> = flowOf(emptyList())
        override suspend fun upsertSearchHistory(entry: SearchHistoryEntity) = Unit
        override suspend fun clearSearchHistory() = Unit
        override suspend fun countTotalIndexed() = 0
        override suspend fun countIndexedEmbeddings() = 0
        override suspend fun countVisibleIndexed(includeSensitive: Boolean) = 0
        override suspend fun findIdsByDateWindow(startMs: Long, endMs: Long, includeSensitive: Boolean, limit: Int) =
            emptyList<String>()
        override suspend fun findIdsByCollectionIds(
            collectionIds: List<String>,
            includeSensitive: Boolean,
            limit: Int,
        ) = emptyList<String>()
        override suspend fun findRecentIndexedIds(includeSensitive: Boolean, limit: Int) = emptyList<String>()
        override suspend fun loadSearchCandidates(ids: List<String>, includeSensitive: Boolean) =
            emptyList<SearchCandidateRow>()
        override suspend fun loadTopBlocksForScreenshots(ids: List<String>) = blocks.filter { it.screenshotId in ids }
        override suspend fun loadAllBlocksForScreenshots(ids: List<String>) = blocks.filter { it.screenshotId in ids }
        override suspend fun findSha256ForScreenshots(ids: List<String>) = hashes.filter { it.id in ids }
        override suspend fun loadEntitiesForScreenshots(ids: List<String>) = entities.filter { it.screenshotId in ids }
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

    private fun entityRow(
        id: String,
        screenshotId: String,
        type: EntityType,
        rawValue: String,
        normalizedValue: String,
        blockId: String?,
        numericValue: Double? = null,
    ) = ExtractedEntityRow(
        id = id,
        screenshotId = screenshotId,
        blockId = blockId,
        entityType = type.name,
        rawValue = rawValue,
        normalizedValue = normalizedValue,
        numericValue = numericValue,
        currency = if (type == EntityType.AMOUNT) "INR" else null,
        epochMs = null,
        confidence = ConfidenceLevel.HIGH.name,
        leftNorm = null,
        topNorm = null,
        rightNorm = null,
        bottomNorm = null,
    )

    private fun makeItem(
        id: String,
        score: Double,
        isSensitive: Boolean = false,
        capturedAtMs: Long = 1_765_000_000_000L,
    ) = SearchResultItem(
        screenshot = ScreenshotSummary(
            id = id,
            thumbnailPath = null,
            sourceUri = null,
            mediaStatus = MediaStatus.AVAILABLE,
            indexingStatus = IndexingStatus.INDEXED,
            capturedAtMs = capturedAtMs,
            contentDateMs = capturedAtMs,
            isFavorite = false,
            isSensitive = isSensitive,
            isDemo = true,
            categories = listOf(SmartCategory.TRAVEL),
        ),
        score = score,
        snippet = "Total Fare ₹1,485",
        reasons = emptyList(),
    )

    @Test
    fun `qa intent classifier routes single, total, identifier, deadline, and contact queries`() {
        val single = QaIntentClassifier.classify("How much did I pay for my train ticket?")
        assertThat(single.intent).isEqualTo(QaIntent.AMOUNT_SINGLE)
        assertThat(single.searchQueryText.lowercase()).contains("train ticket")

        val total = QaIntentClassifier.classify("How much did I spend on travel?")
        assertThat(total.intent).isEqualTo(QaIntent.AMOUNT_TOTAL)

        val wifi = QaIntentClassifier.classify("What is my Wi-Fi password?")
        assertThat(wifi.intent).isEqualTo(QaIntent.IDENTIFIER_LOOKUP)
        assertThat(wifi.subtypeHint).isEqualTo(EntityType.WIFI_CONFIG)

        val pnr = QaIntentClassifier.classify("What is my PNR number?")
        assertThat(pnr.intent).isEqualTo(QaIntent.IDENTIFIER_LOOKUP)
        assertThat(pnr.subtypeHint).isEqualTo(EntityType.PNR)

        val listPnr = QaIntentClassifier.classify("List all my PNRs")
        assertThat(listPnr.isListQuery).isTrue()
        assertThat(listPnr.subtypeHint).isEqualTo(EntityType.PNR)

        val deadline = QaIntentClassifier.classify("When is the internship deadline?")
        assertThat(deadline.intent).isEqualTo(QaIntent.DATE_DEADLINE)
    }

    @Test
    fun `extracts formatted wifi credentials and multi-item identifier lists cleanly`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dao = FakeQaSearchDao().apply {
            blocks.add(SearchBlockRow("bw1", "w1", 0, "Guest WiFi Home5G"))
            entities.add(
                entityRow("ew1", "w1", EntityType.WIFI_CONFIG, "WIFI:S:Home5G;T:WPA;P:recall2026;;", "home5g", "bw1"),
            )
            blocks.add(SearchBlockRow("bp1", "p1", 0, "PNR XY88KZ"))
            blocks.add(SearchBlockRow("bp2", "p2", 0, "PNR AB12CD"))
            entities.add(entityRow("ep1", "p1", EntityType.PNR, "XY88KZ", "xy88kz", "bp1"))
            entities.add(entityRow("ep2", "p2", EntityType.PNR, "AB12CD", "ab12cd", "bp2"))
        }
        val engine = AskRecallEngineImpl(
            searchRepository = StubSearchRepo { q ->
                if ("pnr" in q.rawText.lowercase()) {
                    listOf(makeItem("p1", 0.9), makeItem("p2", 0.85))
                } else {
                    listOf(makeItem("w1", 0.9))
                }
            },
            searchDao = dao,
            logger = NoOpLogger(),
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
        )

        val wifiAns = (engine.answer("What is my Wi-Fi password?", includeSensitive = false) as AppResult.Success).value
        assertThat(wifiAns.fallbackOnly).isFalse()
        assertThat(wifiAns.answerText).isEqualTo("Wi-Fi: Home5G • Password: recall2026")

        val listAns = (engine.answer("List all my PNRs", includeSensitive = false) as AppResult.Success).value
        assertThat(listAns.fallbackOnly).isFalse()
        assertThat(listAns.answerText).contains("XY88KZ")
        assertThat(listAns.answerText).contains("AB12CD")
    }

    @Test
    fun `extracts single ticket fare with exact block citation`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dao = FakeQaSearchDao().apply {
            blocks.add(SearchBlockRow("blk_tax", "s1", 1, "GST ₹70"))
            blocks.add(SearchBlockRow("blk_fare", "s1", 2, "Total Fare Paid: ₹1,485"))
            entities.add(entityRow("e1", "s1", EntityType.AMOUNT, "₹70", "70.0", "blk_tax", 70.0))
            entities.add(entityRow("e2", "s1", EntityType.AMOUNT, "₹1,485", "1485.0", "blk_fare", 1485.0))
        }
        val engine = AskRecallEngineImpl(
            searchRepository = StubSearchRepo { listOf(makeItem("s1", 0.92)) },
            searchDao = dao,
            logger = NoOpLogger(),
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
        )

        val response = (
            engine.answer(
                "How much did I pay for my train ticket?",
                includeSensitive = false,
            ) as AppResult.Success
            ).value
        assertThat(response.fallbackOnly).isFalse()
        assertThat(response.answerText).isEqualTo("₹1,485")
        assertThat(response.confidence).isEqualTo(ConfidenceLevel.HIGH)
        assertThat(response.evidenceList).hasSize(1)
        assertThat(response.evidenceList.first().blockId).isEqualTo("blk_fare")
    }

    @Test
    fun `sums multi-receipt travel spending without double counting duplicate txn id`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dao = FakeQaSearchDao().apply {
            blocks.add(SearchBlockRow("b1", "s1", 0, "Flight Paid ₹4,200"))
            blocks.add(SearchBlockRow("b2", "s2", 0, "Flight Paid ₹4,200 copy"))
            blocks.add(SearchBlockRow("b3", "s3", 0, "Train Fare ₹800"))

            entities.add(entityRow("e1", "s1", EntityType.AMOUNT, "₹4,200", "4200", "b1", 4200.0))
            entities.add(entityRow("e2", "s1", EntityType.TXN_ID, "TXN12345", "TXN12345", "b1"))

            // s2 has same TXN_ID as s1 (duplicate payment receipt) -> must be deduplicated!
            entities.add(entityRow("e3", "s2", EntityType.AMOUNT, "₹4,200", "4200", "b2", 4200.0))
            entities.add(entityRow("e4", "s2", EntityType.TXN_ID, "TXN12345", "TXN12345", "b2"))

            entities.add(entityRow("e5", "s3", EntityType.AMOUNT, "₹800", "800", "b3", 800.0))
            entities.add(entityRow("e6", "s3", EntityType.TXN_ID, "TXN99999", "TXN99999", "b3"))

            hashes.addAll(
                listOf(
                    ScreenshotHashRow("s1", "hash1"),
                    ScreenshotHashRow("s2", "hash2"),
                    ScreenshotHashRow("s3", "hash3"),
                ),
            )
        }
        val engine = AskRecallEngineImpl(
            searchRepository = StubSearchRepo {
                listOf(
                    makeItem("s1", 0.90),
                    makeItem("s2", 0.88),
                    makeItem("s3", 0.85, capturedAtMs = 1_765_200_000_000L),
                )
            },
            searchDao = dao,
            logger = NoOpLogger(),
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
        )

        val response = (
            engine.answer(
                "How much did I spend on travel?",
                includeSensitive = false,
            ) as AppResult.Success
            ).value
        assertThat(response.fallbackOnly).isFalse()
        assertThat(response.answerText).isEqualTo("₹5,000")
        assertThat(response.citations.map { it.screenshot.id }).containsExactly("s1", "s3")
        assertThat(response.evidenceList).hasSize(2)
    }

    @Test
    fun `falls back without fabricating when rival receipts conflict or no amount is extracted`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dao = FakeQaSearchDao().apply {
            blocks.add(SearchBlockRow("b1", "s1", 0, "Total Paid ₹1,200"))
            blocks.add(SearchBlockRow("b2", "s2", 0, "Total Paid ₹2,400"))
            entities.add(entityRow("e1", "s1", EntityType.AMOUNT, "₹1,200", "1200", "b1", 1200.0))
            entities.add(entityRow("e2", "s2", EntityType.AMOUNT, "₹2,400", "2400", "b2", 2400.0))
        }
        val engine = AskRecallEngineImpl(
            searchRepository = StubSearchRepo {
                listOf(makeItem("s1", 0.85), makeItem("s2", 0.82))
            },
            searchDao = dao,
            logger = NoOpLogger(),
            ioDispatcher = dispatcher,
            defaultDispatcher = dispatcher,
        )

        val response = (
            engine.answer(
                "How much did I pay for my train ticket?",
                includeSensitive = false,
            ) as AppResult.Success
            ).value
        assertThat(response.fallbackOnly).isTrue()
        assertThat(response.answerText).isNull()
        assertThat(response.confidence).isEqualTo(ConfidenceLevel.LOW)
        assertThat(response.citations).hasSize(2)
    }
}
