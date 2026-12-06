package com.example.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.TelePulseApplication
import com.example.widget.TelePulseWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Re-anchors all active WorkManager Telegram reminder schedules whenever the device
 * finishes booting, updates its system clock/timezone (e.g., Daylight Saving Time),
 * or upgrades the app package—ensuring background dispatches stay aligned to exact
 * user-defined wall-clock times.
 */
class ScheduleResyncReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in ALLOWED_ACTIONS) return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val container = (context.applicationContext as TelePulseApplication).container
                val config = container.botConfigStore.getConfig()
                if (config.isSchedulerPaused) {
                    container.reminderScheduler.pauseAllSchedules()
                } else {
                    val enabledSchedules = container.database.reminderScheduleDao().getAllEnabled()
                    val holidays = container.database.holidayDateDao()
                        .getAllSnapshot()
                        .map { it.dateIso }
                        .toSet()
                    container.reminderScheduler.resumeAllSchedules(enabledSchedules, holidays)
                }
                TelePulseWidgetProvider.requestUpdate(context)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private val ALLOWED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED
        )
    }
}
