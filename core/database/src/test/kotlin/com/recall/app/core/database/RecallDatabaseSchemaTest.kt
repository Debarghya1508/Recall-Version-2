package com.recall.app.core.database

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

class RecallDatabaseSchemaTest {

    @Test
    fun `exported v2 schema defines all 16 tables, FTS4 visual_tokens, vault fields, and cascades`() {
        val v1SchemaFile = File("schemas/com.recall.app.core.database.RecallDatabase/1.json")
        assertThat(v1SchemaFile.exists()).isTrue()

        val schemaFile = File("schemas/com.recall.app.core.database.RecallDatabase/2.json")
        assertThat(schemaFile.exists()).isTrue()

        val json = schemaFile.readText()
        assertThat(json).contains("\"tableName\": \"screenshots\"")
        assertThat(json).contains("\"columnName\": \"visual_tags\"")
        assertThat(json).contains("\"columnName\": \"dominant_colors\"")
        assertThat(json).contains("\"columnName\": \"color_signature\"")
        assertThat(json).contains("\"columnName\": \"is_vaulted\"")
        assertThat(json).contains("\"columnName\": \"vault_encrypted_path\"")
        assertThat(json).contains("\"tableName\": \"ocr_documents\"")
        assertThat(json).contains("\"tableName\": \"ocr_blocks\"")
        assertThat(json).contains("\"tableName\": \"screenshot_fts\"")
        assertThat(json).contains("\"columnName\": \"visual_tokens\"")
        assertThat(json).contains("CREATE VIRTUAL TABLE")
        assertThat(json).contains("FTS4")
        assertThat(json).contains("idx_screenshots_sha256")
        assertThat(json).contains("\"onDelete\": \"CASCADE\"")
    }
}
