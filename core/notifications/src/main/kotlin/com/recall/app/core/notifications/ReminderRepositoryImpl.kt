package com.recall.app.core.notifications

import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.dao.ReminderDao
import com.recall.app.core.database.entity.ReminderEntity
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ReminderItem
import com.recall.app.core.model.ReminderRepository
import com.recall.app.core.model.ReminderSchedule
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

@Singleton
class ReminderRepositoryImpl @Inject constructor(
    private val reminderDao: ReminderDao,
    private val reminderScheduler: ReminderScheduler,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ReminderRepository {

    override fun observeReminders(): Flow<List<ReminderItem>> = combine(
        reminderDao.observeReminders(),
        reminderDao.observePendingSuggestions(),
    ) { reminders, suggestions ->
        val scheduledItems = reminders.map { row ->
            ReminderItem(
                id = row.id,
                screenshotId = row.screenshotId,
                schedule = ReminderSchedule(
                    title = row.title,
                    notes = row.notes,
                    triggerAtMs = row.triggerAtMs,
                    timezoneId = row.timezoneId,
                    exactRequested = row.isExactRequested,
                ),
                isSuggestion = false,
            )
        }
        val suggestionItems = suggestions.map { sug ->
            ReminderItem(
                id = sug.id,
                screenshotId = sug.screenshotId,
                schedule = ReminderSchedule(
                    title = sug.suggestedTitle,
                    notes = null,
                    triggerAtMs = sug.triggerAtMs,
                    timezoneId = java.util.TimeZone.getDefault().id,
                    exactRequested = false,
                ),
                isSuggestion = true,
            )
        }
        suggestionItems + scheduledItems
    }

    override suspend fun confirmReminder(suggestionId: String, schedule: ReminderSchedule): AppResult<Unit> =
        withContext(ioDispatcher) {
            if (schedule.title.isBlank()) {
                return@withContext AppResult.Failure(AppError.Validation("Reminder title cannot be empty"))
            }
            runCatching {
                val suggestion = reminderDao.findSuggestionById(suggestionId)
                persistAndScheduleNew(suggestion?.screenshotId, schedule)
                reminderDao.updateSuggestionStatus(suggestionId, STATUS_CONFIRMED)
                AppResult.Success(Unit)
            }.getOrElse { error ->
                logger.e(TAG, "confirmReminder failed", error)
                AppResult.Failure(AppError.StorageIo("Unable to confirm reminder"))
            }
        }

    override suspend fun createReminder(screenshotId: String?, schedule: ReminderSchedule): AppResult<String> =
        withContext(ioDispatcher) {
            if (schedule.title.isBlank()) {
                return@withContext AppResult.Failure(AppError.Validation("Reminder title cannot be empty"))
            }
            runCatching {
                AppResult.Success(persistAndScheduleNew(screenshotId, schedule))
            }.getOrElse { error ->
                logger.e(TAG, "createReminder failed", error)
                AppResult.Failure(AppError.StorageIo("Unable to schedule reminder"))
            }
        }

    private suspend fun persistAndScheduleNew(screenshotId: String?, schedule: ReminderSchedule): String {
        val reminderId = "rem_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val entity = ReminderEntity(
            id = reminderId,
            screenshotId = screenshotId,
            title = schedule.title.trim(),
            notes = schedule.notes?.trim()?.ifEmpty { null },
            triggerAtMs = schedule.triggerAtMs,
            timezoneId = schedule.timezoneId,
            isExactRequested = schedule.exactRequested,
            status = ReminderNotificationDisplayer.STATUS_SCHEDULED,
            notificationId = ReminderSchedulerImpl.notificationIdFor(reminderId),
        )
        reminderDao.upsertReminder(entity)
        reminderScheduler.schedule(
            ReminderItem(
                id = reminderId,
                screenshotId = screenshotId,
                schedule = schedule,
                isSuggestion = false,
            ),
        )
        return reminderId
    }

    override suspend fun rescheduleReminder(reminderId: String, schedule: ReminderSchedule): AppResult<Unit> =
        withContext(ioDispatcher) {
            if (schedule.title.isBlank()) {
                return@withContext AppResult.Failure(AppError.Validation("Reminder title cannot be empty"))
            }
            runCatching {
                val existing = reminderDao.findReminderById(reminderId)
                    ?: return@withContext AppResult.Failure(AppError.Validation("Reminder no longer exists"))
                val updated = existing.copy(
                    title = schedule.title.trim(),
                    notes = schedule.notes?.trim()?.ifEmpty { null },
                    triggerAtMs = schedule.triggerAtMs,
                    timezoneId = schedule.timezoneId,
                    isExactRequested = schedule.exactRequested,
                    status = ReminderNotificationDisplayer.STATUS_SCHEDULED,
                )
                reminderDao.upsertReminder(updated)
                reminderScheduler.schedule(
                    ReminderItem(
                        id = updated.id,
                        screenshotId = updated.screenshotId,
                        schedule = schedule,
                        isSuggestion = false,
                    ),
                )
                AppResult.Success(Unit)
            }.getOrElse { error ->
                logger.e(TAG, "rescheduleReminder failed", error)
                AppResult.Failure(AppError.StorageIo("Unable to reschedule reminder"))
            }
        }

    override suspend fun dismissSuggestion(suggestionId: String): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            reminderDao.updateSuggestionStatus(suggestionId, STATUS_DISMISSED)
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "dismissSuggestion failed", error)
            AppResult.Failure(AppError.StorageIo("Unable to dismiss suggestion"))
        }
    }

    override suspend fun deleteReminder(reminderId: String): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            reminderScheduler.cancel(reminderId)
            reminderDao.deleteReminder(reminderId)
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "deleteReminder failed", error)
            AppResult.Failure(AppError.StorageIo("Unable to delete reminder"))
        }
    }

    companion object {
        const val STATUS_CONFIRMED = "CONFIRMED"
        const val STATUS_DISMISSED = "DISMISSED"
        private const val TAG = "ReminderRepo"
    }
}
