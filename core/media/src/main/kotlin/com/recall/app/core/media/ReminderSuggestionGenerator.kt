package com.recall.app.core.media

import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.ReminderDao
import com.recall.app.core.database.entity.ReminderSuggestionEntity
import com.recall.app.core.model.EntityType
import com.recall.app.core.model.ExtractedEntity
import com.recall.app.core.model.OcrDocument
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Generates unconfirmed [ReminderSuggestionEntity] rows from extracted deadline/event entities.
 * Never schedules alarms or notifications without explicit user confirmation (Rule 9).
 */
@Singleton
class ReminderSuggestionGenerator @Inject constructor(
    private val reminderDao: ReminderDao,
    private val timeProvider: TimeProvider,
) {
    fun buildSuggestions(
        screenshotId: String,
        document: OcrDocument,
        entities: List<ExtractedEntity>,
        isSensitive: Boolean,
    ): List<ReminderSuggestionEntity> {
        if (entities.isEmpty()) return emptyList()
        val nowMs = timeProvider.nowEpochMs()
        val windowStart = nowMs - PAST_GRACE_MS

        val candidates = entities
            .filter { it.epochMs != null && isEligibleReminderEntity(it, document.normalizedText) }
            .filter { (it.epochMs ?: 0L) >= windowStart }
            .distinctBy { it.normalizedValue }
            .take(MAX_SUGGESTIONS_PER_SCREENSHOT)

        if (candidates.isEmpty()) return emptyList()

        val orgName = entities.firstOrNull { it.type == EntityType.ORG }?.rawValue
        return candidates.map { entity ->
            val eventMs = entity.epochMs ?: nowMs
            val suggestedTrigger = computeLeadTimeMs(eventMs, nowMs)
            val title = buildTitle(
                entity = entity,
                orgName = orgName,
                document = document,
                isSensitive = isSensitive,
            )
            ReminderSuggestionEntity(
                id = "sug_${entity.id}",
                screenshotId = screenshotId,
                entityId = entity.id,
                suggestedTitle = title,
                triggerAtMs = suggestedTrigger,
                status = STATUS_PENDING,
            )
        }
    }

    suspend fun saveSuggestionsForScreenshot(
        screenshotId: String,
        document: OcrDocument,
        entities: List<ExtractedEntity>,
        isSensitive: Boolean,
    ) {
        val suggestions = buildSuggestions(screenshotId, document, entities, isSensitive)
        if (suggestions.isNotEmpty()) {
            reminderDao.insertSuggestions(suggestions)
        }
    }

    private fun isEligibleReminderEntity(entity: ExtractedEntity, fullText: String): Boolean {
        if (entity.type == EntityType.DEADLINE) return true
        if (entity.type != EntityType.DATE_TIME) return false
        val lower = fullText.lowercase(Locale.ROOT)
        return eventCueKeywords.any { lower.contains(it) }
    }

    private fun computeLeadTimeMs(eventMs: Long, nowMs: Long): Long {
        val oneDayBefore = eventMs - ONE_DAY_MS
        val minimumLead = nowMs + FIFTEEN_MIN_MS
        return when {
            oneDayBefore > minimumLead -> oneDayBefore
            eventMs > minimumLead -> eventMs - ONE_HOUR_MS.coerceAtMost((eventMs - minimumLead) / 2)
            else -> minimumLead
        }
    }

    private fun buildTitle(
        entity: ExtractedEntity,
        orgName: String?,
        document: OcrDocument,
        isSensitive: Boolean,
    ): String {
        if (isSensitive) return "Reminder from sensitive screenshot (${entity.rawValue})"
        val cueLabel = if (entity.type == EntityType.DEADLINE) "Deadline" else "Upcoming event"
        if (!orgName.isNullOrBlank()) {
            return "$orgName — $cueLabel (${entity.rawValue})"
        }
        val blockLine = document.blocks
            .firstOrNull { it.id == entity.blockId }
            ?.text
            ?.lines()
            ?.firstOrNull { it.isNotBlank() }
            ?.trim()
        return if (!blockLine.isNullOrBlank() && blockLine.length <= MAX_TITLE_CHARS) {
            blockLine
        } else {
            "$cueLabel: ${entity.rawValue}"
        }
    }

    companion object {
        const val STATUS_PENDING = "PENDING"
        private const val PAST_GRACE_MS = 24L * 60 * 60 * 1000
        private const val ONE_DAY_MS = 24L * 60 * 60 * 1000
        private const val ONE_HOUR_MS = 60L * 60 * 1000
        private const val FIFTEEN_MIN_MS = 15L * 60 * 1000
        private const val MAX_SUGGESTIONS_PER_SCREENSHOT = 3
        private const val MAX_TITLE_CHARS = 56
        private val eventCueKeywords = listOf(
            "train", "flight", "pnr", "hotel", "check-in", "internship",
            "interview", "exam", "appointment", "ticket", "event", "concert", "bill",
        )
    }
}
