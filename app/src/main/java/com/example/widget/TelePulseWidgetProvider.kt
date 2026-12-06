package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.TelePulseApplication
import com.example.data.model.ScheduleUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Android Home Screen Widget displaying the next scheduled Telegram run
 * and last successful delivery with one-tap "Skip Next" (snooze) and "Send Now" actions.
 */
class TelePulseWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                updateWidgetsDirectly(context, appWidgetManager, appWidgetIds)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_SEND_NOW = "com.example.widget.ACTION_SEND_NOW"
        const val ACTION_SKIP_NEXT = "com.example.widget.ACTION_SKIP_NEXT"
        const val EXTRA_SCHEDULE_ID = "extra_schedule_id"

        fun requestUpdate(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val component = ComponentName(appContext, TelePulseWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isNotEmpty()) {
                val intent = Intent(appContext, TelePulseWidgetProvider::class.java).apply {
                    action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                }
                appContext.sendBroadcast(intent)
            }
        }

        internal suspend fun updateWidgetsDirectly(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            if (appWidgetIds.isEmpty()) return

            val container = (context.applicationContext as TelePulseApplication).container
            val config = container.botConfigStore.getConfig()
            val schedules = container.database.reminderScheduleDao().getAllSnapshot()
            val holidays = container.database.holidayDateDao().getAllSnapshot().map { it.dateIso }.toSet()
            val lastSuccess = container.database.deliveryLogDao().getLastSuccessfulSnapshot()
            val now = System.currentTimeMillis()

            var nextScheduleId: Long = -1L
            var nextTitle = ""
            var nextTimeMillis: Long = Long.MAX_VALUE
            var isNextSnoozed = false

            if (!config.isSchedulerPaused) {
                for (schedule in schedules) {
                    if (!schedule.isEnabled) continue
                    val candidate = ScheduleUtils.computeNextRunTimestampMillis(
                        startHour = schedule.startHour,
                        startMinute = schedule.startMinute,
                        intervalMinutes = schedule.totalIntervalMinutes(),
                        activeDays = schedule.activeDaysSet(),
                        holidayDatesIso = holidays,
                        skipNextRun = schedule.skipNextRun,
                        nowMillis = now
                    )
                    if (candidate < nextTimeMillis) {
                        nextTimeMillis = candidate
                        nextScheduleId = schedule.id
                        nextTitle = schedule.title
                        isNextSnoozed = schedule.skipNextRun
                    }
                }
            }

            for (widgetId in appWidgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_telepulse)

                val openAppIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val openPending = PendingIntent.getActivity(
                    context,
                    widgetId,
                    openAppIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_root, openPending)

                when {
                    config.isSchedulerPaused -> {
                        views.setTextViewText(R.id.widget_status_badge, "PAUSED")
                        views.setTextColor(R.id.widget_status_badge, Color.parseColor("#FBBF24"))
                        views.setTextViewText(R.id.widget_next_time, "Scheduler Paused")
                        views.setTextViewText(R.id.widget_next_title, "Resume background work in TelePulse")
                    }
                    nextScheduleId > 0L -> {
                        views.setTextViewText(
                            R.id.widget_status_badge,
                            if (isNextSnoozed) "SNOOZED" else "ACTIVE"
                        )
                        views.setTextColor(
                            R.id.widget_status_badge,
                            Color.parseColor(if (isNextSnoozed) "#FBBF24" else "#34D399")
                        )
                        views.setTextViewText(
                            R.id.widget_next_time,
                            ScheduleUtils.formatStatusTimestamp(nextTimeMillis, now)
                        )
                        val subtitle = "${ScheduleUtils.formatRelativeTime(nextTimeMillis, now)} • $nextTitle"
                        views.setTextViewText(R.id.widget_next_title, subtitle)
                    }
                    else -> {
                        views.setTextViewText(R.id.widget_status_badge, "IDLE")
                        views.setTextColor(R.id.widget_status_badge, Color.parseColor("#9BB9D6"))
                        views.setTextViewText(R.id.widget_next_time, "No active schedule")
                        views.setTextViewText(R.id.widget_next_title, "Tap to add an office reminder")
                    }
                }

                val lastSentText = if (lastSuccess != null) {
                    "Last sent: ${ScheduleUtils.formatStatusTimestamp(lastSuccess.timestamp, now)} • ${lastSuccess.scheduleTitle}"
                } else {
                    "Last sent: No dispatches yet"
                }
                views.setTextViewText(R.id.widget_last_sent, lastSentText)

                views.setTextViewText(
                    R.id.widget_btn_skip_next,
                    if (isNextSnoozed) "Undo Skip" else "Skip Next"
                )

                if (nextScheduleId > 0L) {
                    // Target non-exported internal TelePulseWidgetActionReceiver so external apps cannot spoof actions
                    val skipIntent = Intent(context, TelePulseWidgetActionReceiver::class.java).apply {
                        action = ACTION_SKIP_NEXT
                        putExtra(EXTRA_SCHEDULE_ID, nextScheduleId)
                    }
                    val skipPending = PendingIntent.getBroadcast(
                        context,
                        widgetId * 10 + 1,
                        skipIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_btn_skip_next, skipPending)

                    val sendIntent = Intent(context, TelePulseWidgetActionReceiver::class.java).apply {
                        action = ACTION_SEND_NOW
                        putExtra(EXTRA_SCHEDULE_ID, nextScheduleId)
                    }
                    val sendPending = PendingIntent.getBroadcast(
                        context,
                        widgetId * 10 + 2,
                        sendIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_btn_send_now, sendPending)
                } else {
                    views.setOnClickPendingIntent(R.id.widget_btn_skip_next, openPending)
                    views.setOnClickPendingIntent(R.id.widget_btn_send_now, openPending)
                }

                appWidgetManager.updateAppWidget(widgetId, views)
            }
        }
    }
}
