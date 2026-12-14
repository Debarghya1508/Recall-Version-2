package com.recall.app.core.database

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.recall.app.core.database.entity.OcrBlockEntity
import com.recall.app.core.database.entity.OcrDocumentEntity
import com.recall.app.core.database.entity.ScreenshotEntity
import com.recall.app.core.database.entity.ScreenshotFtsEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun migration1To2PreservesScreenshotsAndRebuildsFts4WithVisualTokens() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "recall_mig_v1_to_v2.db"
        context.deleteDatabase(dbName)

        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(1) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createV1MinimalSchema(db)
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    },
                )
                .build(),
        )
        v1Helper.writableDatabase.use { v1Db ->
            v1Db.execSQL(
                "INSERT INTO screenshots VALUES ('v1-id', 'v1-sha', 'DEMO', NULL, '/tmp/v1.png', NULL, " +
                    "'AVAILABLE', 'INDEXED', NULL, 1080, 1440, 2048, 1000, NULL, 1000, NULL, NULL, 0, 0, 1, 1, 1)",
            )
            v1Db.execSQL(
                "INSERT INTO ocr_documents VALUES ('v1-id', 'Flight PNR ZX99', 'Flight PNR ZX99', 'LATIN', 3, 1, 1000)",
            )
            v1Db.execSQL(
                "INSERT INTO screenshot_fts VALUES ('v1-id', 'Flight PNR ZX99', 'ZX99', 'Travel')",
            )
        }
        v1Helper.close()

        val upgraded = Room.databaseBuilder(context, RecallDatabase::class.java, dbName)
            .addMigrations(
                RecallMigrations.MIGRATION_1_2,
                RecallMigrations.MIGRATION_2_3,
                RecallMigrations.MIGRATION_3_4,
            )
            .allowMainThreadQueries()
            .build()
        try {
            val loaded = upgraded.screenshotDao().findById("v1-id")
            assertNotNull(loaded)
            assertEquals("", loaded?.visualTags)
            assertEquals("", loaded?.dominantColors)
            assertFalse(loaded?.isVaulted ?: true)

            val hits = upgraded.searchDao().searchFtsIds("ZX99", includeSensitive = false, limit = 10)
            assertTrue("Expected migrated FTS4 to find ZX99", "v1-id" in hits)
        } finally {
            upgraded.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migration2To3PreservesV14DataAndBackfillsPipelineStage() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "recall_mig_v2_to_v3.db"
        context.deleteDatabase(dbName)

        val v2Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(2) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createV1MinimalSchema(db)
                            RecallMigrations.MIGRATION_1_2.migrate(db)
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    },
                )
                .build(),
        )
        v2Helper.writableDatabase.use { v2Db ->
            v2Db.execSQL(
                "INSERT INTO screenshots VALUES ('v2-idx', 'v2-sha-idx', 'DEMO', NULL, '/tmp/idx.png', NULL, " +
                    "'AVAILABLE', 'INDEXED', NULL, 1080, 1440, 2048, 1000, NULL, 1000, NULL, NULL, 0, 0, 1, 1, 1, " +
                    "'receipt', 'white,indigo', NULL, 0, NULL)",
            )
            v2Db.execSQL(
                "INSERT INTO screenshots VALUES ('v2-q', 'v2-sha-q', 'PHOTO_PICKER', NULL, '/tmp/q.png', NULL, " +
                    "'AVAILABLE', 'QUEUED', NULL, 1080, 1440, 1024, 2000, NULL, 2000, NULL, NULL, 0, 0, 0, 0, 0, " +
                    "'', '', NULL, 0, NULL)",
            )
            v2Db.execSQL(
                "INSERT INTO ocr_documents VALUES ('v2-idx', 'Ticket PNR P991', 'Ticket PNR P991', 'LATIN', 3, 1, 1000)",
            )
            v2Db.execSQL(
                "INSERT INTO screenshot_fts VALUES ('v2-idx', 'Ticket PNR P991', 'P991', 'Travel', 'receipt white indigo')",
            )
        }
        v2Helper.close()

        val upgraded = Room.databaseBuilder(context, RecallDatabase::class.java, dbName)
            .addMigrations(RecallMigrations.MIGRATION_2_3, RecallMigrations.MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()
        try {
            val idxRow = upgraded.screenshotDao().findById("v2-idx")
            val qRow = upgraded.screenshotDao().findById("v2-q")
            assertNotNull(idxRow)
            assertNotNull(qRow)
            assertEquals("SCREENSHOT", idxRow?.memoryType)
            assertEquals("GRAPH_UPDATED", idxRow?.pipelineStage)
            assertEquals("DISCOVERED", qRow?.pipelineStage)
            assertEquals(0, idxRow?.retryCount)

            val hits = upgraded.searchDao().searchFtsIds("P991", includeSensitive = false, limit = 10)
            assertTrue("Expected migrated FTS4 to find P991", "v2-idx" in hits)
        } finally {
            upgraded.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migration3To4PreservesV3RowsAndBackfillsDocumentLayoutColumns() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "recall_mig_v3_to_v4.db"
        context.deleteDatabase(dbName)

        val v3Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(3) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createV1MinimalSchema(db)
                            RecallMigrations.MIGRATION_1_2.migrate(db)
                            RecallMigrations.MIGRATION_2_3.migrate(db)
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    },
                )
                .build(),
        )
        v3Helper.writableDatabase.use { v3Db ->
            v3Db.execSQL(
                "INSERT INTO screenshots VALUES ('v3-doc', 'v3-sha-doc', 'DEMO', NULL, '/tmp/d.png', NULL, " +
                    "'AVAILABLE', 'INDEXED', NULL, 1080, 1440, 2048, 1000, NULL, 1000, NULL, NULL, 0, 0, 1, 1, 1, " +
                    "'receipt', 'white', NULL, 0, NULL, 'SCREENSHOT', 'GRAPH_UPDATED', 'op-1', 0, 1000)",
            )
            v3Db.execSQL(
                "INSERT INTO ocr_documents VALUES ('v3-doc', 'Receipt INV-77', 'Receipt INV-77', 'LATIN', 2, 1, 1000)",
            )
            v3Db.execSQL(
                "INSERT INTO ocr_blocks VALUES ('v3-b5', 'v3-doc', 5, 'INV-77', 0.1, 0.1, 0.8, 0.2, 'LATIN', NULL)",
            )
        }
        v3Helper.close()

        val upgraded = Room.databaseBuilder(context, RecallDatabase::class.java, dbName)
            .addMigrations(RecallMigrations.MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()
        try {
            val doc = upgraded.screenshotDao().findOcrDocument("v3-doc")
            val blocks = upgraded.screenshotDao().findOcrBlocks("v3-doc")
            assertNotNull(doc)
            assertEquals("UNKNOWN", doc?.layoutType)
            assertEquals(1, blocks.size)
            assertEquals(1, blocks.first().pageNumber)
            assertEquals(5, blocks.first().readingOrder)
            assertEquals("UNKNOWN", blocks.first().regionRole)
        } finally {
            upgraded.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun recoverStalePipelineClaimsResetsOnlyExpiredProcessingRows() = runBlocking {
        val dao = db.screenshotDao()
        val vaultDao = db.vaultAndBatchDao()
        dao.upsertScreenshot(
            sampleEntity(id = "stale-1", sha = "sha-stale-1", sensitive = false, status = "PROCESSING")
                .copy(pipelineStage = "DECODED", stageUpdatedAtMs = 1_000L),
        )
        dao.upsertScreenshot(
            sampleEntity(id = "fresh-1", sha = "sha-fresh-1", sensitive = false, status = "PROCESSING")
                .copy(pipelineStage = "OCR_DONE", stageUpdatedAtMs = 95_000L),
        )

        val recovered = vaultDao.recoverStalePipelineClaims(staleBeforeMs = 50_000L, nowMs = 100_000L)
        assertEquals(1, recovered)
        val staleAfter = dao.findById("stale-1")
        val freshAfter = dao.findById("fresh-1")
        assertEquals("QUEUED", staleAfter?.indexingStatus)
        assertEquals("DISCOVERED", staleAfter?.pipelineStage)
        assertEquals("PROCESSING", freshAfter?.indexingStatus)
        assertEquals("OCR_DONE", freshAfter?.pipelineStage)
    }

    @Test
    fun largeQueuedAndIndexedLibraryDoesNotOverflowCursorWindow() = runBlocking {
        val dao = db.screenshotDao()
        val largeColorBlob = ByteArray(64) { it.toByte() }
        val longUriPrefix = "content://media/external/images/media/" + "x".repeat(180) + "/"
        val longTags = "receipt,document,invoice,travel,qr,screenshot,mobile,interface,screen"

        for (i in 0 until 3_000) {
            val status = if (i < 1_500) "QUEUED" else "INDEXED"
            dao.upsertScreenshot(
                ScreenshotEntity(
                    id = "large-$i",
                    sha256 = "sha-large-$i",
                    sourceType = "MEDIASTORE",
                    sourceUri = "$longUriPrefix$i",
                    privateMediaPath = "/data/user/0/com.recall.app/files/media/large-$i.jpg",
                    thumbnailPath = "/data/user/0/com.recall.app/files/thumbs/large-$i.jpg",
                    mediaStatus = "AVAILABLE",
                    indexingStatus = status,
                    failureReason = null,
                    width = 1080,
                    height = 2400,
                    fileSizeBytes = 250_000L,
                    capturedAtMs = 1_765_000_000_000L + i,
                    contentDateMs = null,
                    importedAtMs = 1_765_000_000_000L + i,
                    dhash = i.toLong(),
                    phash = i.toLong(),
                    isSensitive = false,
                    visualTags = longTags,
                    dominantColors = "indigo,charcoal,white",
                    colorSignature = largeColorBlob,
                ),
            )
        }

        val vDao = db.vaultAndBatchDao()
        val metrics = vDao.observeHomeMetrics(includeSensitive = false, sevenDaysAgoMs = 0L).first()
        assertEquals(3_000, metrics.totalCount)
        assertEquals(1_500, metrics.readyCount)
        assertEquals(1_500, vDao.observeIncompleteJobsCount().first())
        assertEquals(200, vDao.observeIncompleteJobRows(limit = 200).first().size)
        assertEquals(200, dao.observeIncompleteJobs().first().size)
        assertEquals(
            18,
            vDao.observeRecentSummaryRows(false, onlyFavorites = false, minEpochMs = 0L, limit = 18).first().size,
        )
        assertEquals(400, vDao.observeAllSummaryRows(includeSensitive = false, limit = 400).first().size)
    }

    private fun createV1MinimalSchema(db: SupportSQLiteDatabase) {
        val ddl = listOf(
            "CREATE TABLE IF NOT EXISTS `screenshots` (`id` TEXT NOT NULL, `sha256` TEXT NOT NULL, " +
                "`source_type` TEXT NOT NULL, `source_uri` TEXT, `private_media_path` TEXT, " +
                "`thumbnail_path` TEXT, `media_status` TEXT NOT NULL, `indexing_status` TEXT NOT NULL, " +
                "`failure_reason` TEXT, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, " +
                "`file_size_bytes` INTEGER NOT NULL, `captured_at_ms` INTEGER NOT NULL, " +
                "`content_date_ms` INTEGER, `imported_at_ms` INTEGER NOT NULL, `dhash` INTEGER, " +
                "`phash` INTEGER, `is_favorite` INTEGER NOT NULL, `is_sensitive` INTEGER NOT NULL, " +
                "`is_demo` INTEGER NOT NULL, `ocr_version` INTEGER NOT NULL, " +
                "`embedding_model_version` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE UNIQUE INDEX IF NOT EXISTS `idx_screenshots_sha256` ON `screenshots` (`sha256`)",
            "CREATE INDEX IF NOT EXISTS `idx_screenshots_status` ON `screenshots` (`indexing_status`)",
            "CREATE INDEX IF NOT EXISTS `idx_screenshots_captured` ON `screenshots` (`captured_at_ms`)",
            "CREATE INDEX IF NOT EXISTS `idx_screenshots_content_date` ON `screenshots` (`content_date_ms`)",
            "CREATE INDEX IF NOT EXISTS `idx_screenshots_dhash` ON `screenshots` (`dhash`)",
            "CREATE INDEX IF NOT EXISTS `idx_screenshots_sensitive` ON `screenshots` (`is_sensitive`)",
            "CREATE TABLE IF NOT EXISTS `ocr_documents` (`screenshot_id` TEXT NOT NULL, " +
                "`raw_text` TEXT NOT NULL, `normalized_text` TEXT NOT NULL, `detected_scripts` TEXT NOT NULL, " +
                "`word_count` INTEGER NOT NULL, `ocr_engine_version` INTEGER NOT NULL, " +
                "`processed_at_ms` INTEGER NOT NULL, PRIMARY KEY(`screenshot_id`), " +
                "FOREIGN KEY(`screenshot_id`) REFERENCES `screenshots`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE TABLE IF NOT EXISTS `ocr_blocks` (`id` TEXT NOT NULL, `screenshot_id` TEXT NOT NULL, " +
                "`block_index` INTEGER NOT NULL, `text` TEXT NOT NULL, `left_norm` REAL NOT NULL, " +
                "`top_norm` REAL NOT NULL, `right_norm` REAL NOT NULL, `bottom_norm` REAL NOT NULL, " +
                "`script` TEXT NOT NULL, `lines_json` TEXT, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`screenshot_id`) REFERENCES `screenshots`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE INDEX IF NOT EXISTS `idx_ocr_blocks_screenshot` ON `ocr_blocks` (`screenshot_id`)",
            "CREATE VIRTUAL TABLE IF NOT EXISTS `screenshot_fts` USING FTS4(" +
                "`screenshot_id` TEXT NOT NULL, `normalized_text` TEXT NOT NULL, " +
                "`entity_tokens` TEXT NOT NULL, `collection_labels` TEXT NOT NULL, tokenize=unicode61)",
            "CREATE TABLE IF NOT EXISTS `embeddings` (`id` TEXT NOT NULL, `screenshot_id` TEXT NOT NULL, " +
                "`chunk_index` INTEGER NOT NULL, `block_id` TEXT, `model_id` TEXT NOT NULL, " +
                "`model_version` INTEGER NOT NULL, `dimension` INTEGER NOT NULL, " +
                "`quantization` TEXT NOT NULL, `scale` REAL NOT NULL, `vector_blob` BLOB NOT NULL, " +
                "PRIMARY KEY(`id`), FOREIGN KEY(`screenshot_id`) REFERENCES `screenshots`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE INDEX IF NOT EXISTS `idx_embeddings_screenshot` ON `embeddings` (`screenshot_id`)",
            "CREATE INDEX IF NOT EXISTS `idx_embeddings_model_ver` ON `embeddings` (`model_version`)",
            "CREATE TABLE IF NOT EXISTS `extracted_entities` (`id` TEXT NOT NULL, " +
                "`screenshot_id` TEXT NOT NULL, `block_id` TEXT, `entity_type` TEXT NOT NULL, " +
                "`raw_value` TEXT NOT NULL, `normalized_value` TEXT NOT NULL, `numeric_value` REAL, " +
                "`currency` TEXT, `epoch_ms` INTEGER, `confidence` TEXT NOT NULL, `left_norm` REAL, " +
                "`top_norm` REAL, `right_norm` REAL, `bottom_norm` REAL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`screenshot_id`) REFERENCES `screenshots`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE INDEX IF NOT EXISTS `idx_entities_screenshot` ON `extracted_entities` (`screenshot_id`)",
            "CREATE INDEX IF NOT EXISTS `idx_entities_type` ON `extracted_entities` (`entity_type`)",
            "CREATE INDEX IF NOT EXISTS `idx_entities_norm_value` ON `extracted_entities` (`normalized_value`)",
            "CREATE TABLE IF NOT EXISTS `collections` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`is_system` INTEGER NOT NULL, `is_sensitive_masked` INTEGER NOT NULL, " +
                "`sort_order` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `screenshot_categories` (`screenshot_id` TEXT NOT NULL, " +
                "`collection_id` TEXT NOT NULL, `confidence` REAL NOT NULL, " +
                "`is_user_locked` INTEGER NOT NULL, PRIMARY KEY(`screenshot_id`, `collection_id`), " +
                "FOREIGN KEY(`screenshot_id`) REFERENCES `screenshots`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`collection_id`) REFERENCES `collections`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE INDEX IF NOT EXISTS `idx_sc_cat_collection` ON `screenshot_categories` (`collection_id`)",
            "CREATE TABLE IF NOT EXISTS `reminder_suggestions` (`id` TEXT NOT NULL, " +
                "`screenshot_id` TEXT NOT NULL, `entity_id` TEXT, `suggested_title` TEXT NOT NULL, " +
                "`trigger_at_ms` INTEGER NOT NULL, `status` TEXT NOT NULL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`screenshot_id`) REFERENCES `screenshots`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE INDEX IF NOT EXISTS `idx_rem_sug_screenshot` ON `reminder_suggestions` (`screenshot_id`)",
            "CREATE TABLE IF NOT EXISTS `reminders` (`id` TEXT NOT NULL, `screenshot_id` TEXT, " +
                "`title` TEXT NOT NULL, `notes` TEXT, `trigger_at_ms` INTEGER NOT NULL, " +
                "`timezone_id` TEXT NOT NULL, `is_exact_requested` INTEGER NOT NULL, " +
                "`status` TEXT NOT NULL, `notification_id` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`screenshot_id`) REFERENCES `screenshots`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE SET NULL)",
            "CREATE INDEX IF NOT EXISTS `idx_reminders_screenshot` ON `reminders` (`screenshot_id`)",
            "CREATE INDEX IF NOT EXISTS `idx_reminders_trigger` ON `reminders` (`trigger_at_ms`)",
            "CREATE TABLE IF NOT EXISTS `memory_clusters` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`cluster_type` TEXT NOT NULL, `status` TEXT NOT NULL, `start_ms` INTEGER NOT NULL, " +
                "`end_ms` INTEGER NOT NULL, `confidence` REAL NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `memory_cluster_members` (`cluster_id` TEXT NOT NULL, " +
                "`screenshot_id` TEXT NOT NULL, PRIMARY KEY(`cluster_id`, `screenshot_id`), " +
                "FOREIGN KEY(`cluster_id`) REFERENCES `memory_clusters`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`screenshot_id`) REFERENCES `screenshots`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE INDEX IF NOT EXISTS `idx_mcm_screenshot` ON `memory_cluster_members` (`screenshot_id`)",
            "CREATE TABLE IF NOT EXISTS `rejected_memory_pairs` (`screenshot_a_id` TEXT NOT NULL, " +
                "`screenshot_b_id` TEXT NOT NULL, PRIMARY KEY(`screenshot_a_id`, `screenshot_b_id`))",
            "CREATE TABLE IF NOT EXISTS `duplicate_groups` (`id` TEXT NOT NULL, `group_type` TEXT NOT NULL, " +
                "`dismissed` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `duplicate_group_members` (`group_id` TEXT NOT NULL, " +
                "`screenshot_id` TEXT NOT NULL, `is_recommended_keep` INTEGER NOT NULL, " +
                "`similarity_score` REAL NOT NULL, PRIMARY KEY(`group_id`, `screenshot_id`), " +
                "FOREIGN KEY(`group_id`) REFERENCES `duplicate_groups`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`screenshot_id`) REFERENCES `screenshots`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE INDEX IF NOT EXISTS `idx_dgm_screenshot` ON `duplicate_group_members` (`screenshot_id`)",
            "CREATE TABLE IF NOT EXISTS `search_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`query_text` TEXT NOT NULL, `last_searched_ms` INTEGER NOT NULL)",
            "CREATE UNIQUE INDEX IF NOT EXISTS `idx_search_history_query` ON `search_history` (`query_text`)",
        )
        ddl.forEach(db::execSQL)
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
