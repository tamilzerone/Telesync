package com.example.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.workDataOf
import com.example.data.local.ReminderScheduleEntity
import com.example.data.model.ScheduleUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

data class ScheduleWorkTelemetry(
    val state: WorkInfo.State,
    val nextRunTimeMillis: Long?
)

/**
 * Coordinates WorkManager PeriodicWorkRequests and OneTimeWorkRequests for
 * recurring office Telegram reminders so dispatches run reliably at user-defined
 * times even when the app is closed or in the background.
 */
class ReminderScheduler(context: Context) {
    private val workManager: WorkManager = WorkManager.getInstance(context.applicationContext)

    fun syncSchedule(
        schedule: ReminderScheduleEntity,
        isGlobalPaused: Boolean = false,
        holidayDatesIso: Set<String> = emptySet()
    ) {
        if (!isGlobalPaused && schedule.isEnabled) {
            scheduleRecurring(schedule, holidayDatesIso)
        } else {
            cancelSchedule(schedule.id)
        }
    }

    fun pauseAllSchedules() {
        workManager.cancelAllWorkByTag(TelegramReminderWorker.TAG_ALL_REMINDERS)
    }

    fun resumeAllSchedules(
        enabledSchedules: List<ReminderScheduleEntity>,
        holidayDatesIso: Set<String> = emptySet()
    ) {
        for (schedule in enabledSchedules) {
            if (schedule.isEnabled) {
                scheduleRecurring(schedule, holidayDatesIso)
            }
        }
    }

    fun scheduleRecurring(
        schedule: ReminderScheduleEntity,
        holidayDatesIso: Set<String> = emptySet()
    ) {
        val nowMillis = System.currentTimeMillis()
        val intervalMinutes = schedule.totalIntervalMinutes()
        val nextRunMillis = ScheduleUtils.computeNextRunTimestampMillis(
            startHour = schedule.startHour,
            startMinute = schedule.startMinute,
            intervalMinutes = intervalMinutes,
            activeDays = schedule.activeDaysSet(),
            holidayDatesIso = holidayDatesIso,
            skipNextRun = false,
            nowMillis = nowMillis
        )
        val initialDelayMs = (nextRunMillis - nowMillis).coerceAtLeast(0L)

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val inputData = workDataOf(
            TelegramReminderWorker.KEY_SCHEDULE_ID to schedule.id,
            TelegramReminderWorker.KEY_IS_MANUAL_TEST to false
        )

        val request = PeriodicWorkRequestBuilder<TelegramReminderWorker>(
            repeatInterval = intervalMinutes,
            repeatIntervalTimeUnit = TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .setInputData(inputData)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS
            )
            .addTag(TelegramReminderWorker.TAG_ALL_REMINDERS)
            .addTag(TelegramReminderWorker.scheduleTag(schedule.id))
            .build()

        workManager.enqueueUniquePeriodicWork(
            TelegramReminderWorker.uniqueWorkName(schedule.id),
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancelSchedule(scheduleId: Long) {
        workManager.cancelUniqueWork(TelegramReminderWorker.uniqueWorkName(scheduleId))
    }

    fun triggerImmediateDispatch(scheduleId: Long) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<TelegramReminderWorker>()
            .setConstraints(constraints)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(
                workDataOf(
                    TelegramReminderWorker.KEY_SCHEDULE_ID to scheduleId,
                    TelegramReminderWorker.KEY_IS_MANUAL_TEST to true
                )
            )
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS
            )
            .addTag(TelegramReminderWorker.scheduleTag(scheduleId))
            .build()

        workManager.enqueue(request)
    }

    fun scheduleReportFollowUp(
        scheduleId: Long,
        promptSentAt: Long,
        delayMinutes: Int
    ) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<ReportFollowUpWorker>()
            .setConstraints(constraints)
            .setInitialDelay(delayMinutes.coerceAtLeast(1).toLong(), TimeUnit.MINUTES)
            .setInputData(
                workDataOf(
                    ReportFollowUpWorker.KEY_SCHEDULE_ID to scheduleId,
                    ReportFollowUpWorker.KEY_PROMPT_SENT_AT to promptSentAt
                )
            )
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS
            )
            .addTag("telepulse_report_followup_$scheduleId")
            .build()

        workManager.enqueue(request)
    }

    fun observeWorkTelemetryByScheduleId(): Flow<Map<Long, ScheduleWorkTelemetry>> {
        return workManager.getWorkInfosByTagFlow(TelegramReminderWorker.TAG_ALL_REMINDERS)
            .map { infos ->
                val result = mutableMapOf<Long, ScheduleWorkTelemetry>()
                for (info in infos) {
                    val tag = info.tags.firstOrNull {
                        it.startsWith(TelegramReminderWorker.TAG_SCHEDULE_PREFIX)
                    } ?: continue
                    val scheduleId = tag.removePrefix(TelegramReminderWorker.TAG_SCHEDULE_PREFIX)
                        .toLongOrNull() ?: continue
                    val nextTime = info.nextScheduleTimeMillis.takeIf {
                        !info.state.isFinished && it > 0L && it < Long.MAX_VALUE
                    }
                    if (!info.state.isFinished || !result.containsKey(scheduleId)) {
                        result[scheduleId] = ScheduleWorkTelemetry(
                            state = info.state,
                            nextRunTimeMillis = nextTime
                        )
                    }
                }
                result
            }
    }
}
