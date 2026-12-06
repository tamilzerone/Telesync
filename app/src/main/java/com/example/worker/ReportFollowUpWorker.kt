package com.example.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.TelePulseApplication

/**
 * Delayed background worker triggered after a Report Collector cutoff window.
 * Polls incoming Telegram replies, identifies team members who have not yet
 * submitted, sends polite private reminders to their Individual Telegram IDs,
 * and optionally dispatches a compiled Manager Summary.
 */
class ReportFollowUpWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val scheduleId = inputData.getLong(KEY_SCHEDULE_ID, -1L)
        val promptSentAt = inputData.getLong(KEY_PROMPT_SENT_AT, 0L)
        if (scheduleId <= 0L || promptSentAt <= 0L) return Result.failure()

        val container = (applicationContext as TelePulseApplication).container
        val config = container.botConfigStore.getConfig()
        if (config.isSchedulerPaused || config.botToken.isBlank()) {
            return Result.success()
        }

        val schedule = container.database.reminderScheduleDao().getById(scheduleId)
            ?: return Result.failure()

        // 1. Poll latest incoming replies & poll updates from Telegram
        val syncOutcome = container.officeOpsSyncManager.syncRepliesAndPolls()
        if (syncOutcome.error != null && runAttemptCount < 2) {
            return Result.retry()
        }

        // 2. Find active team members missing a reply since this prompt was sent
        val missing = container.officeOpsSyncManager.findMissingMembers(
            sinceMillis = promptSentAt - 60_000L,
            scheduleId = schedule.id
        )

        // 3. Privately nudge missing team members
        if (schedule.autoNudgeEnabled && missing.isNotEmpty()) {
            val nudgeResult = container.officeOpsSyncManager.nudgeMissingMembers(
                missingMembers = missing,
                scheduleTitle = schedule.title,
                nudgeTemplate = schedule.nudgeMessage.ifBlank {
                    "Please reply with your update for {{schedule}} when you have a moment."
                }
            )
            if (config.notifyOnSend && nudgeResult.sentCount > 0) {
                NotificationHelper.showDeliveryNotification(
                    context = applicationContext,
                    notificationId = schedule.id.toInt() + 20_000,
                    title = "Follow-Up Nudges Sent",
                    body = "Reminded ${nudgeResult.sentCount} missing team member(s) for ${schedule.title}"
                )
            }
        }

        // 4. Send compiled Manager Summary if configured
        if (schedule.managerSummaryChatId.isNotBlank()) {
            val reports = container.database.collectedReportDao()
                .getReportsSince(promptSentAt - 60_000L)
                .filter { it.scheduleId == schedule.id || it.scheduleId == null }
            container.officeOpsSyncManager.sendManagerSummary(
                targetChatId = schedule.managerSummaryChatId,
                scheduleTitle = schedule.title,
                reports = reports,
                missingMembers = missing
            )
        }

        return Result.success()
    }

    companion object {
        const val KEY_SCHEDULE_ID = "followup_schedule_id"
        const val KEY_PROMPT_SENT_AT = "followup_prompt_sent_at"
    }
}
