package com.recall.app.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.recall.app.core.database.entity.OcrBlockEntity
import com.recall.app.core.database.entity.OcrDocumentEntity
import com.recall.app.core.database.entity.ScreenshotEntity
import com.recall.app.core.database.entity.ScreenshotFtsEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScreenshotDaoTest {

    private lateinit var db: RecallDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, RecallDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun commitIndexedArtifactsSupportsFts4SearchAndSensitiveExclusion() = runBlocking {
        val dao = db.screenshotDao()
        val searchDao = db.searchDao()

        val normalRow = sampleEntity(id = "id-1", sha = "sha-1", sensitive = false)
        val sensitiveRow = sampleEntity(id = "id-2", sha = "sha-2", sensitive = true)

        dao.commitIndexedArtifacts(
            screenshot = normalRow,
            ocrDocument = OcrDocumentEntity("id-1", "Paid Rs 1485 IRCTC", "Paid Rs 1485 IRCTC", "LATIN", 4, 1, 100L),
            ocrBlocks = listOf(
                OcrBlockEntity("b-1", "id-1", 0, "Paid Rs 1485 IRCTC", 0.1f, 0.1f, 0.9f, 0.2f, "LATIN", null),
            ),
            fts = ScreenshotFtsEntity("id-1", "Paid Rs 1485 IRCTC", "1485", "Payments"),
            embeddings = emptyList(),
            entities = emptyList(),
            categories = emptyList(),
        )
        dao.commitIndexedArtifacts(
            screenshot = sensitiveRow,
            ocrDocument = OcrDocumentEntity("id-2", "OTP 9921 IRCTC", "OTP 9921 IRCTC", "LATIN", 3, 1, 100L),
            ocrBlocks = emptyList(),
            fts = ScreenshotFtsEntity("id-2", "OTP 9921 IRCTC", "9921", "Sensitive"),
            embeddings = emptyList(),
            entities = emptyList(),
            categories = emptyList(),
        )

        val nonSensitiveHits = searchDao.searchFtsIds("IRCTC", includeSensitive = false, limit = 10)
        assertEquals(listOf("id-1"), nonSensitiveHits)

        val allHits = searchDao.searchFtsIds("IRCTC", includeSensitive = true, limit = 10)
        assertEquals(listOf("id-1", "id-2"), allHits)

        assertEquals("id-1", dao.findBySha256("sha-1")?.id)

        dao.deleteByIds(listOf("id-1"))
        assertNull(dao.findById("id-1"))
    }

    @Test
    fun resetInterruptedJobsRestoresProcessingToQueued() = runBlocking {
        val dao = db.screenshotDao()
        dao.upsertScreenshot(sampleEntity(id = "proc-1", sha = "sha-p1", sensitive = false, status = "PROCESSING"))

        val resetCount = dao.resetInterruptedJobs()
        assertEquals(1, resetCount)
        assertEquals("QUEUED", dao.findById("proc-1")?.indexingStatus)
    }

    private fun sampleEntity(id: String, sha: String, sensitive: Boolean, status: String = "INDEXED") =
        ScreenshotEntity(
            id = id,
            sha256 = sha,
            sourceType = "DEMO",
            sourceUri = null,
            privateMediaPath = "/tmp/$id.png",
            thumbnailPath = null,
            mediaStatus = "AVAILABLE",
            indexingStatus = status,
            failureReason = null,
            width = 1080,
            height = 1440,
            fileSizeBytes = 1024L,
            capturedAtMs = 1_000L,
            contentDateMs = null,
            importedAtMs = 1_000L,
            dhash = null,
            phash = null,
            isSensitive = sensitive,
        )
}
