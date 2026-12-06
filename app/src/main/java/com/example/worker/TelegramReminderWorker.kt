package com.example.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.TelePulseApplication
import com.example.data.local.DeliveryLogEntity
import com.example.data.local.PollRecordEntity
import com.example.data.model.DeliveryStatus
import com.example.data.model.IsoWeekday
import com.example.data.model.ScheduleType
import com.example.data.model.ScheduleUtils
import com.example.data.model.TelegramParseMode
import com.example.data.repository.TelegramApiResult
import com.example.widget.TelePulseWidgetProvider

private data class ResolvedDispatchTarget(
    val label: String,
    val chatId: String,
    val messageThreadId: Int?,
    val isIndividual: Boolean,
    val isPrimary: Boolean
)

/**
 * Background WorkManager CoroutineWorker that dispatches:
 * - Standard recurring Text Reminders (`sendMessage`, with optional interactive inline buttons & multi-target fan-out)
 * - Report Collector Prompts (`sendMessage` + optional delayed `ReportFollowUpWorker` for nudges & summary)
 * - Attendance & Leave Check-In Polls (`sendPoll` + Room `PollRecordEntity` tracking)
 */
class TelegramReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val scheduleId = inputData.getLong(KEY_SCHEDULE_ID, -1L)
        val isManualTest = inputData.getBoolean(KEY_IS_MANUAL_TEST, false)
        if (scheduleId <= 0L) return Result.failure()

        val container = (applicationContext as TelePulseApplication).container
        val scheduleDao = container.database.reminderScheduleDao()
        val logDao = container.database.deliveryLogDao()
        val holidayDao = container.database.holidayDateDao()
        val pollDao = container.database.pollRecordDao()
        val groupDao = container.database.telegramGroupDao()
        val config = container.botConfigStore.getConfig()

        val schedule = scheduleDao.getById(scheduleId) ?: return Result.failure()

        if (!isManualTest && (config.isSchedulerPaused || !schedule.isEnabled)) {
            return Result.success()
        }

        val now = System.currentTimeMillis()
        val primaryChatId = ScheduleUtils.sanitizeChatId(
            schedule.chatIdOverride.ifBlank { config.defaultChatId }
        )

        // Build complete target list (primary target + any extra selected multi-broadcast recipients)
        val targets = mutableListOf<ResolvedDispatchTarget>()
        if (primaryChatId.isNotBlank()) {
            val primaryGroup = schedule.groupId?.let { groupDao.getById(it) }
            val isIndiv = primaryGroup?.targetType == "INDIVIDUAL" || primaryChatId.all { it.isDigit() }
            targets.add(
                ResolvedDispatchTarget(
                    label = primaryGroup?.name ?: primaryChatId,
                    chatId = primaryChatId,
                    messageThreadId = if (isIndiv) null else schedule.messageThreadId?.takeIf { it > 0 },
                    isIndividual = isIndiv,
                    isPrimary = true
                )
            )
        }
        val extraIds = schedule.extraRecipientIdsSet()
        if (extraIds.isNotEmpty()) {
            val allGroups = groupDao.getAllSnapshot().associateBy { it.id }
            for (extraId in extraIds) {
                val grp = allGroups[extraId] ?: continue
                val cleanChat = ScheduleUtils.sanitizeChatId(grp.chatId)
                if (cleanChat.isBlank()) continue
                val isIndiv = grp.targetType == "INDIVIDUAL" || cleanChat.all { it.isDigit() }
                val threadId = if (isIndiv) null else grp.topicId?.takeIf { it > 0 }
                val duplicate = targets.any { it.chatId == cleanChat && it.messageThreadId == threadId }
                if (!duplicate) {
                    targets.add(
                        ResolvedDispatchTarget(
                            label = grp.name,
                            chatId = cleanChat,
                            messageThreadId = threadId,
                            isIndividual = isIndiv,
                            isPrimary = false
                        )
                    )
                }
            }
        }

        val displayChatSummary = targets.firstOrNull()?.chatId ?: "Unset"

        if (!isManualTest) {
            if (schedule.skipNextRun) {
                scheduleDao.setSkipNextRun(schedule.id, false)
                recordSkipped(
                    scheduleDao, logDao, schedule.id, schedule.title,
                    displayChatSummary, schedule.message.take(120),
                    "Skipped once (Skip Next Run snooze)", now,
                )
                TelePulseWidgetProvider.requestUpdate(applicationContext)
                return Result.success()
            }

            val activeDays = schedule.activeDaysSet()
            if (ScheduleUtils.isoWeekdayOf(now) !in activeDays) {
                recordSkipped(
                    scheduleDao, logDao, schedule.id, schedule.title,
                    displayChatSummary, schedule.message.take(120),
                    "Skipped (active days: ${IsoWeekday.formatSummary(activeDays)})", now,
                )
                TelePulseWidgetProvider.requestUpdate(applicationContext)
                return Result.success()
            }

            val holiday = holidayDao.findByDate(ScheduleUtils.toIsoDate(now))
            if (holiday != null) {
                recordSkipped(
                    scheduleDao, logDao, schedule.id, schedule.title,
                    displayChatSummary, schedule.message.take(120),
                    "Skipped (Company Holiday: ${holiday.label})", now,
                )
                TelePulseWidgetProvider.requestUpdate(applicationContext)
                return Result.success()
            }
        }

        if (config.botToken.isBlank() || targets.isEmpty()) {
            val errorMsg = if (config.botToken.isBlank()) {
                "Bot token not configured. Open Setup to enter your @BotFather token."
            } else {
                "Target Chat ID not configured. Enter a Group or Individual Chat ID."
            }
            recordFailure(
                scheduleDao, logDao, schedule.id, schedule.title,
                "Missing", schedule.message.take(120),
                errorMsg, now,
            )
            TelePulseWidgetProvider.requestUpdate(applicationContext)
            return Result.failure()
        }

        val expandedText = ScheduleUtils.expandMessageTemplate(
            template = schedule.message,
            scheduleTitle = schedule.title,
            nowMillis = now
        )
        val scheduleType = schedule.scheduleTypeEnum()

        // Branch 1: Attendance & Leave Check-In Poll (`sendPoll`)
        if (scheduleType == ScheduleType.POLL) {
            val options = schedule.pollOptionsList().ifEmpty { listOf("In Office", "Work From Home", "On Leave") }
            var sentCount = 0
            var primaryMessageId: Long? = null
            var lastError: String? = null
            var anyRetryable = false

            for (target in targets) {
                when (
                    val pollResult = container.telegramRepository.sendPoll(
                        rawToken = config.botToken,
                        rawChatId = target.chatId,
                        question = expandedText,
                        options = options,
                        isAnonymous = schedule.pollIsAnonymous,
                        allowsMultipleAnswers = schedule.pollAllowsMultipleAnswers,
                        messageThreadId = target.messageThreadId,
                        disableNotification = schedule.silentNotification
                    )
                ) {
                    is TelegramApiResult.Success -> {
                        sentCount++
                        val sentMsg = pollResult.data
                        val newMessageId = sentMsg.messageId
                        if (target.isPrimary || primaryMessageId == null) {
                            primaryMessageId = newMessageId
                        }
                        val telegramPoll = sentMsg.poll
                        val pollId = telegramPoll?.id ?: "poll_${schedule.id}_$newMessageId"

                        pollDao.upsert(
                            PollRecordEntity(
                                pollId = pollId,
                                scheduleId = schedule.id,
                                scheduleTitle = schedule.title,
                                chatId = target.chatId,
                                telegramMessageId = newMessageId,
                                question = expandedText,
                                optionsSerialized = options.joinToString("||"),
                                voteCountsSerialized = options.joinToString(",") { "0" },
                                totalVoters = telegramPoll?.totalVoterCount ?: 0,
                                isClosed = telegramPoll?.isClosed ?: false,
                                createdAt = now,
                                updatedAt = now
                            )
                        )

                        val notes = mutableListOf("Check-in poll posted (msg #$newMessageId • ${options.size} options)")
                        if (targets.size > 1) notes.add("target: ${target.label}")
                        handlePostSendActions(container, config.botToken, target, schedule, newMessageId, notes)

                        logDao.insert(
                            DeliveryLogEntity(
                                scheduleId = schedule.id,
                                scheduleTitle = if (targets.size > 1) "${schedule.title} (${target.label})" else schedule.title,
                                chatId = target.chatId,
                                messagePreview = "[Poll] $expandedText".take(140),
                                status = DeliveryStatus.SENT.name,
                                telegramMessageId = newMessageId,
                                detail = notes.joinToString(" • "),
                                timestamp = System.currentTimeMillis()
                            )
                        )
                    }

                    is TelegramApiResult.Error -> {
                        lastError = pollResult.message
                        if (pollResult.isRetryable) anyRetryable = true
                        logDao.insert(
                            DeliveryLogEntity(
                                scheduleId = schedule.id,
                                scheduleTitle = if (targets.size > 1) "${schedule.title} (${target.label})" else schedule.title,
                                chatId = target.chatId,
                                messagePreview = "[Poll] $expandedText".take(140),
                                status = DeliveryStatus.FAILED.name,
                                detail = pollResult.message,
                                timestamp = System.currentTimeMillis()
                            )
                        )
                    }
                }
            }

            if (sentCount > 0) {
                scheduleDao.recordDispatchResult(
                    id = schedule.id,
                    sentAt = now,
                    incrementCount = sentCount,
                    status = DeliveryStatus.SENT.name,
                    error = if (sentCount < targets.size) "Delivered to $sentCount/${targets.size} targets" else null,
                    newMessageId = primaryMessageId
                )
                if (config.notifyOnSend) {
                    NotificationHelper.showDeliveryNotification(
                        context = applicationContext,
                        notificationId = schedule.id.toInt(),
                        title = "Poll Posted: ${schedule.title}",
                        body = "Posted to $sentCount/${targets.size} target(s)"
                    )
                }
                TelePulseWidgetProvider.requestUpdate(applicationContext)
                return Result.success()
            } else {
                scheduleDao.recordDispatchResult(schedule.id, now, 0, DeliveryStatus.FAILED.name, lastError)
                TelePulseWidgetProvider.requestUpdate(applicationContext)
                return if (anyRetryable && runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
            }
        }

        // Branch 2: Standard Reminder OR Report Collector Prompt (`sendMessage` + optional inline buttons + multi-target)
        val parseModeApi = TelegramParseMode.fromName(schedule.parseMode).apiValue
        val actionButtons = schedule.actionButtonsList()
        var sentCount = 0
        var primaryMessageId: Long? = null
        var lastError: String? = null
        var anyRetryable = false
        var followUpScheduled = false

        for (target in targets) {
            when (
                val apiResult = container.telegramRepository.sendMessage(
                    rawToken = config.botToken,
                    rawChatId = target.chatId,
                    text = expandedText,
                    messageThreadId = target.messageThreadId,
                    parseMode = parseModeApi,
                    disableNotification = schedule.silentNotification,
                    actionButtons = actionButtons,
                    callbackScheduleId = schedule.id
                )
            ) {
                is TelegramApiResult.Success -> {
                    sentCount++
                    val newMessageId = apiResult.data
                    if (target.isPrimary || primaryMessageId == null) {
                        primaryMessageId = newMessageId
                    }
                    val notes = mutableListOf(
                        if (scheduleType == ScheduleType.REPORT_COLLECTOR) {
                            "Report prompt sent (msg #$newMessageId)"
                        } else {
                            "Delivered via Telegram API (msg #$newMessageId)"
                        }
                    )
                    if (target.messageThreadId != null && target.messageThreadId > 0) {
                        notes.add("topic #${target.messageThreadId}")
                    }
                    if (actionButtons.isNotEmpty()) {
                        notes.add("${actionButtons.size} action button(s)")
                    }
                    if (targets.size > 1) {
                        notes.add("recipient: ${target.label}")
                    }

                    handlePostSendActions(container, config.botToken, target, schedule, newMessageId, notes)

                    if (!followUpScheduled &&
                        scheduleType == ScheduleType.REPORT_COLLECTOR &&
                        (schedule.autoNudgeEnabled || schedule.managerSummaryChatId.isNotBlank())
                    ) {
                        val delayMin = schedule.nudgeDelayMinutes.coerceAtLeast(1)
                        container.reminderScheduler.scheduleReportFollowUp(
                            scheduleId = schedule.id,
                            promptSentAt = now,
                            delayMinutes = delayMin
                        )
                        notes.add("follow-up in ${delayMin}m")
                        followUpScheduled = true
                    }

                    logDao.insert(
                        DeliveryLogEntity(
                            scheduleId = schedule.id,
                            scheduleTitle = if (targets.size > 1) "${schedule.title} (${target.label})" else schedule.title,
                            chatId = target.chatId,
                            messagePreview = expandedText.take(140),
                            status = DeliveryStatus.SENT.name,
                            telegramMessageId = newMessageId,
                            detail = notes.joinToString(" • "),
                            timestamp = System.currentTimeMillis()
                        )
                    )
                }

                is TelegramApiResult.Error -> {
                    lastError = apiResult.message
                    if (apiResult.isRetryable) anyRetryable = true
                    logDao.insert(
                        DeliveryLogEntity(
                            scheduleId = schedule.id,
                            scheduleTitle = if (targets.size > 1) "${schedule.title} (${target.label})" else schedule.title,
                            chatId = target.chatId,
                            messagePreview = expandedText.take(140),
                            status = DeliveryStatus.FAILED.name,
                            detail = apiResult.message,
                            timestamp = System.currentTimeMillis()
                        )
                    )
                }
            }
        }

        return if (sentCount > 0) {
            scheduleDao.recordDispatchResult(
                id = schedule.id,
                sentAt = now,
                incrementCount = sentCount,
                status = DeliveryStatus.SENT.name,
                error = if (sentCount < targets.size) "Delivered to $sentCount/${targets.size} targets" else null,
                newMessageId = primaryMessageId
            )
            if (config.notifyOnSend) {
                val summaryBody = if (targets.size > 1) {
                    "Broadcast delivered to $sentCount/${targets.size} recipients"
                } else {
                    "Delivered to ${targets.first().label}"
                }
                NotificationHelper.showDeliveryNotification(
                    context = applicationContext,
                    notificationId = schedule.id.toInt(),
                    title = "Sent: ${schedule.title}",
                    body = summaryBody
                )
            }
            TelePulseWidgetProvider.requestUpdate(applicationContext)
            Result.success()
        } else {
            scheduleDao.recordDispatchResult(schedule.id, now, 0, DeliveryStatus.FAILED.name, lastError)
            if (config.notifyOnSend && !anyRetryable) {
                NotificationHelper.showDeliveryNotification(
                    context = applicationContext,
                    notificationId = schedule.id.toInt() + 10_000,
                    title = "Delivery Failed: ${schedule.title}",
                    body = lastError ?: "Delivery failed"
                )
            }
            TelePulseWidgetProvider.requestUpdate(applicationContext)
            if (anyRetryable && runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    private suspend fun handlePostSendActions(
        container: com.example.AppContainer,
        token: String,
        target: ResolvedDispatchTarget,
        schedule: com.example.data.local.ReminderScheduleEntity,
        newMessageId: Long,
        notes: MutableList<String>
    ) {
        if (target.isPrimary && schedule.deletePreviousMessage && schedule.lastTelegramMessageId != null) {
            when (container.telegramRepository.deleteMessage(token, target.chatId, schedule.lastTelegramMessageId)) {
                is TelegramApiResult.Success -> notes.add("deleted prev #${schedule.lastTelegramMessageId}")
                is TelegramApiResult.Error -> notes.add("prev cleanup skipped")
            }
        }
        if (schedule.autoPin && !target.isIndividual) {
            when (
                container.telegramRepository.pinChatMessage(
                    rawToken = token,
                    rawChatId = target.chatId,
                    messageId = newMessageId,
                    disableNotification = schedule.silentNotification
                )
            ) {
                is TelegramApiResult.Success -> notes.add("pinned")
                is TelegramApiResult.Error -> notes.add("pin requires admin")
            }
        }
    }

    private suspend fun recordSkipped(
        scheduleDao: com.example.data.local.ReminderScheduleDao,
        logDao: com.example.data.local.DeliveryLogDao,
        scheduleId: Long,
        scheduleTitle: String,
        chatId: String,
        messagePreview: String,
        reason: String,
        now: Long
    ) {
        scheduleDao.recordDispatchResult(scheduleId, now, 0, DeliveryStatus.SKIPPED.name, null)
        logDao.insert(
            DeliveryLogEntity(
                scheduleId = scheduleId,
                scheduleTitle = scheduleTitle,
                chatId = chatId,
                messagePreview = messagePreview,
                status = DeliveryStatus.SKIPPED.name,
                detail = reason,
                timestamp = now
            )
        )
    }

    private suspend fun recordFailure(
        scheduleDao: com.example.data.local.ReminderScheduleDao,
        logDao: com.example.data.local.DeliveryLogDao,
        scheduleId: Long,
        scheduleTitle: String,
        chatId: String,
        messagePreview: String,
        error: String,
        now: Long
    ) {
        scheduleDao.recordDispatchResult(scheduleId, now, 0, DeliveryStatus.FAILED.name, error)
        logDao.insert(
            DeliveryLogEntity(
                scheduleId = scheduleId,
                scheduleTitle = scheduleTitle,
                chatId = chatId,
                messagePreview = messagePreview,
                status = DeliveryStatus.FAILED.name,
                detail = error,
                timestamp = now
            )
        )
    }

    companion object {
        const val KEY_SCHEDULE_ID = "schedule_id"
        const val KEY_IS_MANUAL_TEST = "is_manual_test"
        const val TAG_ALL_REMINDERS = "telepulse_periodic_reminder"
        const val TAG_SCHEDULE_PREFIX = "telepulse_schedule_"
        private const val MAX_RETRY_ATTEMPTS = 3

        fun uniqueWorkName(scheduleId: Long): String = "telegram_reminder_$scheduleId"
        fun scheduleTag(scheduleId: Long): String = "$TAG_SCHEDULE_PREFIX$scheduleId"
    }
}
