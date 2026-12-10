package com.recall.app.core.notifications

import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ReminderItem

/**
 * Reminder scheduling contract implemented in Phase 8 (WorkManager / inexact AlarmManager;
 * never declares USE_EXACT_ALARM per ADR-010).
 */
interface ReminderScheduler {
    suspend fun schedule(reminder: ReminderItem): AppResult<Unit>

    suspend fun cancel(reminderId: String): AppResult<Unit>

    suspend fun rescheduleAll(): AppResult<Int>
}
