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

/**
 * Reschedules all user-confirmed reminders after device reboot, timezone changes,
 * clock adjustments, or app updates.
 */
@AndroidEntryPoint
class BootAndTimezoneReceiver : BroadcastReceiver() {

    @Inject
    lateinit var reminderScheduler: ReminderScheduler

    @Inject
    @IoDispatcher
    lateinit var ioDispatcher: CoroutineDispatcher

    @Inject
    lateinit var logger: RecallLogger

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action == null || action !in handledActions) return
        val pendingResult = goAsync()
        handleIntent(intent, pendingResult)
    }

    internal fun handleIntent(intent: Intent, pendingResult: PendingResult? = null) {
        val action = intent.action
        if (action == null || action !in handledActions) {
            pendingResult?.finish()
            return
        }

        val handler = CoroutineExceptionHandler { _, error ->
            logger.e(TAG, "Failed rescheduling reminders on $action", error)
        }
        CoroutineScope(SupervisorJob() + ioDispatcher + handler).launch {
            try {
                reminderScheduler.rescheduleAll()
            } finally {
                pendingResult?.finish()
            }
        }
    }

    companion object {
        private const val TAG = "BootTzReceiver"
        private val handledActions = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
        )
    }
}
