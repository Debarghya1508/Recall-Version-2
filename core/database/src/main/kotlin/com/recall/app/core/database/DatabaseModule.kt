package com.recall.app.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.recall.app.core.database.dao.CollectionDao
import com.recall.app.core.database.dao.DuplicateDao
import com.recall.app.core.database.dao.MemoryClusterDao
import com.recall.app.core.database.dao.ReminderDao
import com.recall.app.core.database.dao.ScreenshotDao
import com.recall.app.core.database.dao.SearchDao
import com.recall.app.core.database.dao.VaultAndBatchDao
import com.recall.app.core.model.SmartCategory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideRecallDatabase(@ApplicationContext context: Context): RecallDatabase = Room
        .databaseBuilder(
            context,
            RecallDatabase::class.java,
            "recall.db",
        )
        // Never use fallbackToDestructiveMigration(); explicit Migrations required per DATABASE_SCHEMA.md.
        .addMigrations(
            RecallMigrations.MIGRATION_1_2,
            RecallMigrations.MIGRATION_2_3,
            RecallMigrations.MIGRATION_3_4,
        )
        .addCallback(
            object : RoomDatabase.Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    super.onCreate(db)
                    SmartCategory.entries.forEachIndexed { index, category ->
                        db.execSQL(
                            """
                                INSERT OR IGNORE INTO collections (id, name, is_system, is_sensitive_masked, sort_order)
                                VALUES (?, ?, 1, ?, ?)
                            """.trimIndent(),
                            arrayOf(
                                category.collectionId,
                                category.displayName,
                                if (category.isSensitiveByDefault) 1 else 0,
                                index,
                            ),
                        )
                    }
                }
            },
        ).build()

    @Provides
    fun provideScreenshotDao(db: RecallDatabase): ScreenshotDao = db.screenshotDao()

    @Provides
    fun provideCollectionDao(db: RecallDatabase): CollectionDao = db.collectionDao()

    @Provides
    fun provideSearchDao(db: RecallDatabase): SearchDao = db.searchDao()

    @Provides
    fun provideReminderDao(db: RecallDatabase): ReminderDao = db.reminderDao()

    @Provides
    fun provideMemoryClusterDao(db: RecallDatabase): MemoryClusterDao = db.memoryClusterDao()

    @Provides
    fun provideDuplicateDao(db: RecallDatabase): DuplicateDao = db.duplicateDao()

    @Provides
    fun provideVaultAndBatchDao(db: RecallDatabase): VaultAndBatchDao = db.vaultAndBatchDao()
}
