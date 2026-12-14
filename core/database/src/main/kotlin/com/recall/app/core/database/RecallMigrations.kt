package com.recall.app.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Explicit non-destructive Room schema migrations for Recall.
 */
object RecallMigrations {

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE `screenshots` ADD COLUMN `visual_tags` TEXT NOT NULL DEFAULT ''",
            )
            db.execSQL(
                "ALTER TABLE `screenshots` ADD COLUMN `dominant_colors` TEXT NOT NULL DEFAULT ''",
            )
            db.execSQL(
                "ALTER TABLE `screenshots` ADD COLUMN `color_signature` BLOB",
            )
            db.execSQL(
                "ALTER TABLE `screenshots` ADD COLUMN `is_vaulted` INTEGER NOT NULL DEFAULT 0",
            )
            db.execSQL(
                "ALTER TABLE `screenshots` ADD COLUMN `vault_encrypted_path` TEXT",
            )

            // Recreate @Fts4 table to include visual_tokens without losing existing lexical rows.
            db.execSQL("DROP TABLE IF EXISTS `screenshot_fts`")
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `screenshot_fts` USING FTS4(" +
                    "`screenshot_id` TEXT NOT NULL, " +
                    "`normalized_text` TEXT NOT NULL, " +
                    "`entity_tokens` TEXT NOT NULL, " +
                    "`collection_labels` TEXT NOT NULL, " +
                    "`visual_tokens` TEXT NOT NULL, tokenize=unicode61)",
            )
            db.execSQL(
                """
                INSERT INTO `screenshot_fts`(
                    `screenshot_id`, `normalized_text`, `entity_tokens`, `collection_labels`, `visual_tokens`
                )
                SELECT s.id,
                       COALESCE(od.normalized_text, ''),
                       COALESCE(
                           (SELECT GROUP_CONCAT(ee.normalized_value, ' ')
                            FROM extracted_entities ee WHERE ee.screenshot_id = s.id),
                           ''
                       ),
                       COALESCE(
                           (SELECT GROUP_CONCAT(c.name, ' ')
                            FROM screenshot_categories sc
                            INNER JOIN collections c ON c.id = sc.collection_id
                            WHERE sc.screenshot_id = s.id),
                           ''
                       ),
                       ''
                FROM screenshots s
                LEFT JOIN ocr_documents od ON od.screenshot_id = s.id
                WHERE s.indexing_status = 'INDEXED'
                """.trimIndent(),
            )
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE `screenshots` ADD COLUMN `memory_type` TEXT NOT NULL DEFAULT 'SCREENSHOT'",
            )
            db.execSQL(
                "ALTER TABLE `screenshots` ADD COLUMN `pipeline_stage` TEXT NOT NULL DEFAULT 'DISCOVERED'",
            )
            db.execSQL(
                "ALTER TABLE `screenshots` ADD COLUMN `operation_id` TEXT",
            )
            db.execSQL(
                "ALTER TABLE `screenshots` ADD COLUMN `retry_count` INTEGER NOT NULL DEFAULT 0",
            )
            db.execSQL(
                "ALTER TABLE `screenshots` ADD COLUMN `stage_updated_at_ms` INTEGER NOT NULL DEFAULT 0",
            )
            db.execSQL(
                "UPDATE `screenshots` SET `pipeline_stage` = 'GRAPH_UPDATED' WHERE `indexing_status` = 'INDEXED'",
            )
        }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE `ocr_documents` ADD COLUMN `layout_type` TEXT NOT NULL DEFAULT 'UNKNOWN'",
            )
            db.execSQL(
                "ALTER TABLE `ocr_blocks` ADD COLUMN `page_number` INTEGER NOT NULL DEFAULT 1",
            )
            db.execSQL(
                "ALTER TABLE `ocr_blocks` ADD COLUMN `reading_order` INTEGER NOT NULL DEFAULT 0",
            )
            db.execSQL(
                "ALTER TABLE `ocr_blocks` ADD COLUMN `region_role` TEXT NOT NULL DEFAULT 'UNKNOWN'",
            )
            db.execSQL(
                "UPDATE `ocr_blocks` SET `reading_order` = `block_index`",
            )
        }
    }
}
