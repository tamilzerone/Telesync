package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.example.TelePulseApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Non-exported internal BroadcastReceiver handling privileged home-screen widget actions
 * (Send Now and Skip Next). Because android:exported="false", external third-party apps
 * cannot spoof intents to trigger Telegram dispatches or alter schedules; only PendingIntents
 * minted by TelePulse itself can invoke this receiver.
 */
class TelePulseWidgetActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != TelePulseWidgetProvider.ACTION_SEND_NOW &&
            action != TelePulseWidgetProvider.ACTION_SKIP_NEXT
        ) {
            return
        }

        val scheduleId = intent.getLongExtra(TelePulseWidgetProvider.EXTRA_SCHEDULE_ID, -1L)
        if (scheduleId <= 0L) return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val container = (context.applicationContext as TelePulseApplication).container
                val current = container.database.reminderScheduleDao().getById(scheduleId)
                if (current != null) {
                    when (action) {
                        TelePulseWidgetProvider.ACTION_SEND_NOW -> {
                            container.reminderScheduler.triggerImmediateDispatch(scheduleId)
                        }
                        TelePulseWidgetProvider.ACTION_SKIP_NEXT -> {
                            container.database.reminderScheduleDao()
                                .setSkipNextRun(scheduleId, !current.skipNextRun)
                        }
                    }
                }
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(
                    ComponentName(context, TelePulseWidgetProvider::class.java)
                )
                TelePulseWidgetProvider.updateWidgetsDirectly(context, manager, ids)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
