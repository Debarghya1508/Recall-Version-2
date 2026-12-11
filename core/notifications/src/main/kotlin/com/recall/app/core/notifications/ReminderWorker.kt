package com.recall.app.core.notifications

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.recall.app.core.common.IoDispatcher
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * WorkManager fallback ensuring confirmed reminders still fire cleanly across OEM background limits.
 */
@HiltWorker
class ReminderWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val displayer: ReminderNotificationDisplayer,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(ioDispatcher) {
        val reminderId = inputData.getString(KEY_REMINDER_ID) ?: return@withContext Result.failure()
        displayer.fireReminder(reminderId)
        Result.success()
    }

    companion object {
        const val KEY_REMINDER_ID = "reminder_id"
        const val WORK_TAG_REMINDERS = "recall_reminders_work"
    }
}
