package com.recall.app.core.retrieval

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.ai.TextEmbedder
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.RecallDatabase
import com.recall.app.core.database.VectorBlobCodec
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.database.entity.OcrDocumentEntity
import com.recall.app.core.database.entity.ScreenshotEntity
import com.recall.app.core.database.entity.ScreenshotFtsEntity
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.IndexingStatus
import com.recall.app.core.model.MediaStatus
import com.recall.app.core.model.ScreenshotSourceType
import com.recall.app.core.model.SearchQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HybridSearchBenchmarkTest {

    private lateinit var db: RecallDatabase

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, RecallDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun closeDb() {
        db.close()
    }

    @Test
    fun hybridSearchAcross1000SyntheticScreenshotsFindsExactMatchesWithinTargetBudget() = runTest {
        val screenshotDao = db.screenshotDao()
        val baseTime = 1_765_000_000_000L

        for (i in 0 until 1000) {
            val id = "bench_$i"
            val text = if (i == 777) {
                "IRCTC PNR 4829104512 Train ticket paid ₹1485 Delhi to Shimla"
            } else {
                "Synthetic screenshot item $i merchant transaction ₹${(i % 20) * 100 + 50}"
            }
            val emb = VectorBlobCodec.l2Normalize(floatArrayOf((i % 7).toFloat(), 1f, 0.2f, 0.1f))
            val q = VectorBlobCodec.quantizeInt8(emb)
            screenshotDao.commitIndexedArtifacts(
                screenshot = ScreenshotEntity(
                    id = id,
                    sha256 = "sha_$i",
                    sourceType = ScreenshotSourceType.DEMO.name,
                    sourceUri = null,
                    privateMediaPath = null,
                    thumbnailPath = null,
                    mediaStatus = MediaStatus.AVAILABLE.name,
                    indexingStatus = IndexingStatus.INDEXED.name,
                    failureReason = null,
                    width = 1080,
                    height = 1920,
                    fileSizeBytes = 10_000L,
                    capturedAtMs = baseTime - i * 60_000L,
                    contentDateMs = null,
                    importedAtMs = baseTime,
                    dhash = null,
                    phash = null,
                    embeddingModelVersion = 1,
                ),
                ocrDocument = OcrDocumentEntity(id, text, text, "LATIN", 8, 1, baseTime),
                ocrBlocks = emptyList(),
                fts = ScreenshotFtsEntity(id, text, "", ""),
                embeddings = listOf(
                    EmbeddingEntity("${id}_c-1", id, -1, null, "bench", 1, 4, "INT8_L2", q.scale, q.bytes),
                ),
                entities = emptyList(),
                categories = emptyList(),
            )
        }

        val noOpLogger = object : RecallLogger {
            override fun d(tag: String, message: String) = Unit
            override fun w(tag: String, message: String, throwable: Throwable?) = Unit
            override fun e(tag: String, message: String, throwable: Throwable?) = Unit
        }
        val fakeEmbedder = object : TextEmbedder {
            override val modelId = "bench"
            override val modelVersion = 1
            override val dimension = 4
            override suspend fun embed(text: String) = AppResult.Success(floatArrayOf(0f, 1f, 0.2f, 0.1f))
            override suspend fun embedBatch(texts: List<String>) =
                AppResult.Success(texts.map { floatArrayOf(0f, 1f, 0.2f, 0.1f) })
        }

        val engine = SearchRepositoryImpl(
            searchDao = db.searchDao(),
            vectorIndex = InMemoryVectorIndex(db.searchDao(), Dispatchers.IO, Dispatchers.Default),
            textEmbedder = fakeEmbedder,
            timeProvider = object : TimeProvider {
                override fun nowEpochMs(): Long = baseTime
            },
            logger = noOpLogger,
            ioDispatcher = Dispatchers.IO,
            defaultDispatcher = Dispatchers.Default,
        )
        engine.warmupVectorIndex()

        val startNs = System.nanoTime()
        val response = (engine.search(SearchQuery("Train ticket PNR 4829104512")) as AppResult.Success).value
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000

        assertThat(response.results).isNotEmpty()
        assertThat(response.results.first().screenshot.id).isEqualTo("bench_777")
        assertThat(elapsedMs).isLessThan(1500L)
    }
}
