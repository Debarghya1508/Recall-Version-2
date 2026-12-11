package com.recall.app.core.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.common.TimeProvider
import com.recall.app.core.database.dao.ReminderDao
import com.recall.app.core.model.AppError
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ReminderItem
import com.recall.app.core.model.ReminderSchedule
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Singleton
class ReminderSchedulerImpl @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val reminderDao: ReminderDao,
    private val displayer: ReminderNotificationDisplayer,
    private val timeProvider: TimeProvider,
    private val logger: RecallLogger,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ReminderScheduler {

    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    override suspend fun schedule(reminder: ReminderItem): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            NotificationChannels.ensureCreated(context)
            val nowMs = timeProvider.nowEpochMs()
            val triggerAtMs = reminder.schedule.triggerAtMs
            val delayMs = (triggerAtMs - nowMs).coerceAtLeast(1_000L)

            scheduleAlarm(reminder.id, triggerAtMs, reminder.schedule.exactRequested)
            enqueueWorkFallback(reminder.id, delayMs)
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "Failed scheduling reminder ${reminder.id}", error)
            AppResult.Failure(AppError.Unexpected("Unable to schedule reminder"))
        }
    }

    override suspend fun cancel(reminderId: String): AppResult<Unit> = withContext(ioDispatcher) {
        runCatching {
            val alarmManager = context.getSystemService(AlarmManager::class.java)
            alarmManager?.cancel(buildAlarmPendingIntent(reminderId))
            workManager.cancelUniqueWork(workName(reminderId))
            displayer.cancelDisplayedNotification(notificationIdFor(reminderId))
            AppResult.Success(Unit)
        }.getOrElse { error ->
            logger.e(TAG, "Failed cancelling reminder $reminderId", error)
            AppResult.Failure(AppError.Unexpected("Unable to cancel reminder"))
        }
    }

    override suspend fun rescheduleAll(): AppResult<Int> = withContext(ioDispatcher) {
        runCatching {
            val active = reminderDao.findScheduledReminders()
            var rescheduled = 0
            for (entity in active) {
                val item = ReminderItem(
                    id = entity.id,
                    screenshotId = entity.screenshotId,
                    schedule = ReminderSchedule(
                        title = entity.title,
                        notes = entity.notes,
                        triggerAtMs = entity.triggerAtMs,
                        timezoneId = entity.timezoneId,
                        exactRequested = entity.isExactRequested,
                    ),
                    isSuggestion = false,
                )
                if (schedule(item) is AppResult.Success) {
                    rescheduled++
                }
            }
            rescheduled
        }.fold(
            onSuccess = { AppResult.Success(it) },
            onFailure = { error ->
                logger.e(TAG, "Failed rescheduling active reminders", error)
                AppResult.Failure(AppError.StorageIo("Unable to reschedule reminders"))
            },
        )
    }

    private fun scheduleAlarm(reminderId: String, triggerAtMs: Long, exactRequested: Boolean) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pendingIntent = buildAlarmPendingIntent(reminderId)
        val canExact = exactRequested &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            alarmManager.canScheduleExactAlarms()
        if (canExact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
        }
    }

    private fun enqueueWorkFallback(reminderId: String, delayMs: Long) {
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ReminderWorker.KEY_REMINDER_ID to reminderId))
            .addTag(ReminderWorker.WORK_TAG_REMINDERS)
            .build()
        workManager.enqueueUniqueWork(
            workName(reminderId),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    private fun buildAlarmPendingIntent(reminderId: String): PendingIntent {
        val intent = Intent(context, ReminderNotificationReceiver::class.java).apply {
            action = ACTION_TRIGGER_REMINDER
            putExtra(ReminderWorker.KEY_REMINDER_ID, reminderId)
        }
        return PendingIntent.getBroadcast(
            context,
            notificationIdFor(reminderId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun workName(reminderId: String): String = "reminder_$reminderId"

    companion object {
        const val ACTION_TRIGGER_REMINDER = "com.recall.app.ACTION_TRIGGER_REMINDER"
        private const val TAG = "ReminderSchedulerImpl"

        fun notificationIdFor(reminderId: String): Int = (reminderId.hashCode() and 0x7fffffff).coerceAtLeast(1000)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class NotificationsModule {
    @Binds
    @Singleton
    abstract fun bindReminderScheduler(impl: ReminderSchedulerImpl): ReminderScheduler

    @Binds
    @Singleton
    abstract fun bindReminderRepository(impl: ReminderRepositoryImpl): com.recall.app.core.model.ReminderRepository
}
