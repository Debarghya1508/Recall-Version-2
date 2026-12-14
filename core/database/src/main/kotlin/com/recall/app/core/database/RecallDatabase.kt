package com.recall.app.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.recall.app.core.database.dao.CollectionDao
import com.recall.app.core.database.dao.DuplicateDao
import com.recall.app.core.database.dao.MemoryClusterDao
import com.recall.app.core.database.dao.ReminderDao
import com.recall.app.core.database.dao.ScreenshotDao
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.dao.VaultAndBatchDao
import com.recall.app.core.database.entity.CollectionEntity
import com.recall.app.core.database.entity.DuplicateGroupEntity
import com.recall.app.core.database.entity.DuplicateGroupMemberCrossRef
import com.recall.app.core.database.entity.EmbeddingEntity
import com.recall.app.core.database.entity.ExtractedEntityRow
import com.recall.app.core.database.entity.MemoryClusterEntity
import com.recall.app.core.database.entity.MemoryClusterMemberCrossRef
import com.recall.app.core.database.entity.OcrBlockEntity
import com.recall.app.core.database.entity.OcrDocumentEntity
import com.recall.app.core.database.entity.RejectedMemoryPairEntity
import com.recall.app.core.database.entity.ReminderEntity
import com.recall.app.core.database.entity.ReminderSuggestionEntity
import com.recall.app.core.database.entity.ScreenshotCategoryCrossRef
import com.recall.app.core.database.entity.ScreenshotEntity
import com.recall.app.core.database.entity.ScreenshotFtsEntity
import com.recall.app.core.database.entity.SearchHistoryEntity

@Database(
    entities = [
        ScreenshotEntity::class,
        OcrDocumentEntity::class,
        OcrBlockEntity::class,
        ScreenshotFtsEntity::class,
        EmbeddingEntity::class,
        ExtractedEntityRow::class,
        CollectionEntity::class,
        ScreenshotCategoryCrossRef::class,
        ReminderSuggestionEntity::class,
        ReminderEntity::class,
        MemoryClusterEntity::class,
        MemoryClusterMemberCrossRef::class,
        RejectedMemoryPairEntity::class,
        DuplicateGroupEntity::class,
        DuplicateGroupMemberCrossRef::class,
        SearchHistoryEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class RecallDatabase : RoomDatabase() {
    abstract fun screenshotDao(): ScreenshotDao

    abstract fun collectionDao(): CollectionDao

    abstract fun searchDao(): SearchDao

    abstract fun reminderDao(): ReminderDao

    abstract fun memoryClusterDao(): MemoryClusterDao

    abstract fun duplicateDao(): DuplicateDao

    abstract fun vaultAndBatchDao(): VaultAndBatchDao
}
