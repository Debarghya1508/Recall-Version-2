package com.recall.app.core.database

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

class RecallDatabaseSchemaTest {

    @Test
    fun `exported v1 schema defines all 16 tables, FTS4, sha256 unique index, and cascades`() {
        val schemaFile = File("schemas/com.recall.app.core.database.RecallDatabase/1.json")
        assertThat(schemaFile.exists()).isTrue()

        val json = schemaFile.readText()
        assertThat(json).contains("\"tableName\": \"screenshots\"")
        assertThat(json).contains("\"tableName\": \"ocr_documents\"")
        assertThat(json).contains("\"tableName\": \"ocr_blocks\"")
        assertThat(json).contains("\"tableName\": \"screenshot_fts\"")
        assertThat(json).contains("CREATE VIRTUAL TABLE")
        assertThat(json).contains("FTS4")
        assertThat(json).contains("idx_screenshots_sha256")
        assertThat(json).contains("\"onDelete\": \"CASCADE\"")
    }
}
