package com.recall.app.core.media

import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.ReminderDao
import com.recall.app.core.database.entity.ReminderEntity
import com.recall.app.core.database.entity.ReminderSuggestionEntity
import com.recall.app.core.model.ConfidenceLevel
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.OcrDocument
import com.recall.app.core.model.OcrScript
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Test

class ReminderSuggestionGeneratorTest {

    private class FakeReminderDao : ReminderDao {
        override fun observeReminders(): Flow<List<ReminderEntity>> = flowOf(emptyList())
        override fun observePendingSuggestions(): Flow<List<ReminderSuggestionEntity>> = flowOf(emptyList())
        override suspend fun findScheduledReminders() = emptyList<ReminderEntity>()
        override suspend fun findReminderById(id: String): ReminderEntity? = null
        override suspend fun findSuggestionById(id: String): ReminderSuggestionEntity? = null
        override suspend fun upsertReminder(reminder: ReminderEntity) = Unit
        override suspend fun insertSuggestions(suggestions: List<ReminderSuggestionEntity>) = Unit
        override suspend fun updateSuggestionStatus(suggestionId: String, status: String) = Unit
        override suspend fun updateReminderStatus(reminderId: String, status: String) = Unit
        override suspend fun isScreenshotSensitive(screenshotId: String): Boolean? = null
        override suspend fun deleteReminder(id: String) = Unit
    }

    @Test
    fun `deadline generates PENDING suggestion with lead time and sensitive masking`() {
        val nowMs = 1_765_000_000_000L
        val eventMs = nowMs + 5 * 86_400_000L
        val generator = ReminderSuggestionGenerator(
            reminderDao = FakeReminderDao(),
            timeProvider = object : TimeProvider {
                override fun nowEpochMs(): Long = nowMs
            },
        )
        val doc = OcrDocument(
            screenshotId = "s1",
            rawText = "ChiSquareX Internship Deadline 16 Dec 2026",
            normalizedText = "ChiSquareX Internship Deadline 16 Dec 2026",
            detectedScripts = setOf(OcrScript.LATIN),
            blocks = emptyList(),
            engineVersion = 1,
            processedAtMs = nowMs,
        )
        val entities = listOf(
            ExtractedEntity(
                "e1",
                "s1",
                null,
                EntityType.DEADLINE,
                "16 Dec 2026",
                "2026-12-16",
                epochMs = eventMs,
                confidence = ConfidenceLevel.HIGH,
            ),
            ExtractedEntity(
                "e2",
                "s1",
                null,
                EntityType.ORG,
                "ChiSquareX",
                "chisquarex",
                confidence = ConfidenceLevel.HIGH,
            ),
        )

        val suggestions = generator.buildSuggestions("s1", doc, entities, isSensitive = false)
        assertThat(suggestions).hasSize(1)
        assertThat(suggestions.first().status).isEqualTo(ReminderSuggestionGenerator.STATUS_PENDING)
        assertThat(suggestions.first().triggerAtMs).isEqualTo(eventMs - 86_400_000L)
        assertThat(suggestions.first().suggestedTitle).contains("ChiSquareX")

        val sensitiveSuggestions = generator.buildSuggestions("s1", doc, entities, isSensitive = true)
        assertThat(sensitiveSuggestions.first().suggestedTitle).doesNotContain("ChiSquareX")
        assertThat(sensitiveSuggestions.first().suggestedTitle).contains("sensitive")
    }
}
