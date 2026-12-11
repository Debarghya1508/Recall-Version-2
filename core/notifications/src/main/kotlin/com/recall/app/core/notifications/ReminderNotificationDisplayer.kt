package com.recall.app.core.notifications

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.recall.app.core.common.RecallLogger
import com.recall.app.core.database.dao.ReminderDao
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Displays reminder notifications cleanly while enforcing privacy masking for sensitive screenshots.
 */
@Singleton
class ReminderNotificationDisplayer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val reminderDao: ReminderDao,
    private val logger: RecallLogger,
) {
    suspend fun fireReminder(reminderId: String): Boolean {
        val reminder = reminderDao.findReminderById(reminderId)
        if (reminder == null || reminder.status != STATUS_SCHEDULED) return false

        reminderDao.updateReminderStatus(reminderId, STATUS_FIRED)
        NotificationChannels.ensureCreated(context)

        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            logger.w(TAG, "POST_NOTIFICATIONS not granted; marked reminder $reminderId as fired in-app")
            return false
        }

        val isSensitive = reminder.screenshotId?.let { reminderDao.isScreenshotSensitive(it) } == true
        val displayTitle = if (isSensitive) "Recall Reminder" else reminder.title
        val displayBody = if (isSensitive) {
            "Open Recall to view your reminder details"
        } else {
            reminder.notes?.takeIf { it.isNotBlank() } ?: "Scheduled reminder in Recall"
        }

        val publicFallback = NotificationCompat.Builder(context, NotificationChannels.REMINDERS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Recall Reminder")
            .setContentText("You have a scheduled reminder")
            .build()

        val contentIntent = buildLaunchPendingIntent(reminder.notificationId, reminder.screenshotId)
        val notification = NotificationCompat.Builder(context, NotificationChannels.REMINDERS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(displayTitle)
            .setContentText(displayBody)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicFallback)
            .setAutoCancel(true)
            .apply {
                if (contentIntent != null) setContentIntent(contentIntent)
            }
            .build()

        try {
            NotificationManagerCompat.from(context).notify(reminder.notificationId, notification)
        } catch (error: SecurityException) {
            logger.w(TAG, "Missing notification permission for $reminderId", error)
            return false
        }
        return true
    }

    fun cancelDisplayedNotification(notificationId: Int) {
        NotificationManagerCompat.from(context).cancel(notificationId)
    }

    private fun buildLaunchPendingIntent(notificationId: Int, screenshotId: String?): PendingIntent? {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        launchIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        screenshotId?.let { launchIntent.putExtra(EXTRA_SCREENSHOT_ID, it) }
        return PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val STATUS_SCHEDULED = "SCHEDULED"
        const val STATUS_FIRED = "FIRED"
        const val EXTRA_SCREENSHOT_ID = "recall_extra_screenshot_id"
        private const val TAG = "ReminderDisplayer"
    }
}
