package com.recall.app.core.notifications

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.dao.ReminderDao
import com.recall.app.core.database.entity.ReminderEntity
import com.recall.app.core.database.entity.ReminderSuggestionEntity
import com.recall.app.core.model.AppResult
import com.recall.app.core.model.ReminderItem
import com.recall.app.core.model.ReminderSchedule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [33])
class ReminderNotificationsAndReceiverTest {

    private val noOpLogger = object : RecallLogger {
        override fun d(tag: String, message: String) = Unit
        override fun w(tag: String, message: String, throwable: Throwable?) = Unit
        override fun e(tag: String, message: String, throwable: Throwable?) = Unit
    }

    private class InMemoryReminderDao : ReminderDao {
        val reminders = LinkedHashMap<String, ReminderEntity>()
        val suggestions = LinkedHashMap<String, ReminderSuggestionEntity>()
        val sensitiveIds = HashSet<String>()

        override fun observeReminders(): Flow<List<ReminderEntity>> = MutableStateFlow(reminders.values.toList())
        override fun observePendingSuggestions(): Flow<List<ReminderSuggestionEntity>> =
            MutableStateFlow(suggestions.values.filter { it.status == "PENDING" })
        override suspend fun findScheduledReminders(): List<ReminderEntity> =
            reminders.values.filter { it.status == "SCHEDULED" }
        override suspend fun findReminderById(id: String): ReminderEntity? = reminders[id]
        override suspend fun findSuggestionById(id: String): ReminderSuggestionEntity? = suggestions[id]
        override suspend fun upsertReminder(reminder: ReminderEntity) {
            reminders[reminder.id] = reminder
        }
        override suspend fun insertSuggestions(suggestions: List<ReminderSuggestionEntity>) {
            suggestions.forEach { this.suggestions.putIfAbsent(it.id, it) }
        }
        override suspend fun updateSuggestionStatus(suggestionId: String, status: String) {
            suggestions[suggestionId]?.let { suggestions[suggestionId] = it.copy(status = status) }
        }
        override suspend fun updateReminderStatus(reminderId: String, status: String) {
            reminders[reminderId]?.let { reminders[reminderId] = it.copy(status = status) }
        }
        override suspend fun isScreenshotSensitive(screenshotId: String): Boolean = screenshotId in sensitiveIds
        override suspend fun deleteReminder(id: String) {
            reminders.remove(id)
        }
    }

    @Test
    fun `notification channel created and sensitive reminders redact lockscreen text`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        NotificationChannels.ensureCreated(app)
        val nm = app.getSystemService(NotificationManager::class.java)
        val channel = nm.getNotificationChannel(NotificationChannels.REMINDERS_CHANNEL_ID)
        assertThat(channel).isNotNull()
        assertThat(channel.importance).isEqualTo(NotificationManager.IMPORTANCE_HIGH)

        val dao = InMemoryReminderDao()
        dao.sensitiveIds.add("secret_shot")
        dao.reminders["r_secret"] = ReminderEntity(
            id = "r_secret",
            screenshotId = "secret_shot",
            title = "Pay OTP 918273",
            notes = "Sensitive account secret",
            triggerAtMs = 1_765_000_000_000L,
            timezoneId = "UTC",
            isExactRequested = false,
            status = ReminderNotificationDisplayer.STATUS_SCHEDULED,
            notificationId = 2001,
        )

        val displayer = ReminderNotificationDisplayer(app, dao, noOpLogger)
        val firedFirst = displayer.fireReminder("r_secret")
        assertThat(firedFirst).isTrue()
        assertThat(dao.reminders["r_secret"]?.status).isEqualTo(ReminderNotificationDisplayer.STATUS_FIRED)

        // Second duplicate trigger (e.g. WorkManager fallback after AlarmManager) is skipped.
        assertThat(displayer.fireReminder("r_secret")).isFalse()

        val posted = Shadows.shadowOf(nm).getNotification(2001)
        assertThat(posted).isNotNull()
        val extras = posted.extras
        assertThat(extras.getCharSequence("android.title")?.toString()).isEqualTo("Recall Reminder")
        assertThat(extras.getCharSequence("android.text")?.toString()).doesNotContain("OTP")
    }

    @Test
    fun `boot and timezone receiver triggers rescheduleAll only for handled broadcasts`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dispatcher = StandardTestDispatcher()
        var rescheduleCalls = 0
        val scheduler = object : ReminderScheduler {
            override suspend fun schedule(reminder: ReminderItem) = AppResult.Success(Unit)
            override suspend fun cancel(reminderId: String) = AppResult.Success(Unit)
            override suspend fun rescheduleAll(): AppResult<Int> {
                rescheduleCalls++
                return AppResult.Success(1)
            }
        }

        val receiver = BootAndTimezoneReceiver().apply {
            reminderScheduler = scheduler
            ioDispatcher = dispatcher
            logger = noOpLogger
        }

        receiver.handleIntent(Intent(Intent.ACTION_SCREEN_ON))
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(rescheduleCalls).isEqualTo(0)

        receiver.handleIntent(Intent(Intent.ACTION_BOOT_COMPLETED))
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(rescheduleCalls).isEqualTo(1)

        receiver.handleIntent(Intent(Intent.ACTION_TIMEZONE_CHANGED))
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(rescheduleCalls).isEqualTo(2)
    }

    @Test
    fun `confirmReminder updates suggestion status and schedules via ReminderScheduler`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dao = InMemoryReminderDao()
        dao.suggestions["sug_1"] = ReminderSuggestionEntity(
            id = "sug_1",
            screenshotId = "s1",
            entityId = "e1",
            suggestedTitle = "Submit Internship Form",
            triggerAtMs = 1_765_500_000_000L,
            status = "PENDING",
        )
        val scheduledIds = mutableListOf<String>()
        val cancelledIds = mutableListOf<String>()
        val scheduler = object : ReminderScheduler {
            override suspend fun schedule(reminder: ReminderItem): AppResult<Unit> {
                scheduledIds.add(reminder.id)
                return AppResult.Success(Unit)
            }
            override suspend fun cancel(reminderId: String): AppResult<Unit> {
                cancelledIds.add(reminderId)
                return AppResult.Success(Unit)
            }
            override suspend fun rescheduleAll() = AppResult.Success(0)
        }

        val repo = ReminderRepositoryImpl(dao, scheduler, noOpLogger, dispatcher)
        val schedule = ReminderSchedule("Submit Form", "Checklist", 1_765_500_000_000L, "UTC", exactRequested = false)
        assertThat(repo.confirmReminder("sug_1", schedule)).isInstanceOf(AppResult.Success::class.java)
        assertThat(dao.suggestions["sug_1"]?.status).isEqualTo(ReminderRepositoryImpl.STATUS_CONFIRMED)
        assertThat(scheduledIds).hasSize(1)

        repo.deleteReminder(scheduledIds.first())
        assertThat(cancelledIds).containsExactly(scheduledIds.first())
        assertThat(dao.reminders).isEmpty()
    }
}
