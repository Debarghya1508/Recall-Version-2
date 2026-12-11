package com.recall.app.core.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.recall.app.core.common.IoDispatcher
import com.recall.app.core.common.RecallLogger
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@AndroidEntryPoint
class ReminderNotificationReceiver : BroadcastReceiver() {

    @Inject
    lateinit var displayer: ReminderNotificationDisplayer

    @Inject
    @IoDispatcher
    lateinit var ioDispatcher: CoroutineDispatcher

    @Inject
    lateinit var logger: RecallLogger

    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getStringExtra(ReminderWorker.KEY_REMINDER_ID) ?: return
        val pendingResult = goAsync()
        val handler = CoroutineExceptionHandler { _, error ->
            logger.e(TAG, "Error handling reminder alarm $reminderId", error)
        }
        CoroutineScope(SupervisorJob() + ioDispatcher + handler).launch {
            try {
                displayer.fireReminder(reminderId)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ReminderNotifReceiver"
    }
}
