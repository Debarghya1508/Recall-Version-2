package com.recall.app.core.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

object NotificationChannels {
    const val REMINDERS_CHANNEL_ID = "recall_reminders"

    fun ensureCreated(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(REMINDERS_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            REMINDERS_CHANNEL_ID,
            "Recall Reminders",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Notifications for deadlines and events confirmed in Recall"
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }
}
