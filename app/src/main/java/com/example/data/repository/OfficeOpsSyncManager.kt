package com.example.data.repository

import com.example.data.local.AckRecordEntity
import com.example.data.local.AppDatabase
import com.example.data.local.BotConfigStore
import com.example.data.local.CollectedReportEntity
import com.example.data.local.DeliveryLogEntity
import com.example.data.local.TeamMemberEntity
import com.example.data.model.DeliveryStatus
import com.example.data.model.ScheduleType
import com.example.data.model.ScheduleUtils

data class SyncOutcome(
    val newReportsCount: Int = 0,
    val updatedPollsCount: Int = 0,
    val newAcksCount: Int = 0,
    val error: String? = null
)

data class NudgeOutcome(
    val sentCount: Int = 0,
    val failedCount: Int = 0,
    val error: String? = null
)

data class BroadcastTarget(
    val name: String,
    val chatId: String,
    val targetType: String = "GROUP",
    val topicId: Int? = null
)

data class BroadcastDeliveryItem(
    val recipientName: String,
    val chatId: String,
    val targetType: String,
    val topicId: Int? = null,
    val success: Boolean,
    val telegramMessageId: Long? = null,
    val detail: String
)

data class BroadcastOutcome(
    val title: String,
    val total: Int = 0,
    val sent: Int = 0,
    val failed: Int = 0,
    val items: List<BroadcastDeliveryItem> = emptyList(),
    val error: String? = null
)

/**
 * Coordinates Telegram `getUpdates` polling and multi-recipient operations for:
 * 1. Collecting team replies to Report Collector prompts into Room
 * 2. Updating live Poll participation counts (`PollRecordEntity`)
 * 3. Recording interactive inline button clicks (`AckRecordEntity`) and answering callback queries
 * 4. Detecting missing team members and dispatching private follow-up nudges
 * 5. Compiling and sending Manager Summary digests
 * 6. Dispatching multi-group & multi-user broadcasts with a per-recipient delivery checklist
 */
class OfficeOpsSyncManager(
    private val database: AppDatabase,
    private val botConfigStore: BotConfigStore,
    private val telegramRepository: TelegramRepository
) {
    suspend fun syncRepliesAndPolls(): SyncOutcome {
        val config = botConfigStore.getConfig()
        if (config.botToken.isBlank()) {
            return SyncOutcome(error = "Configure your Bot Token in Setup before syncing.")
        }

        val lastOffset = botConfigStore.getLastUpdateOffset()
        val requestOffset = if (lastOffset > 0L) lastOffset + 1L else null

        val result = telegramRepository.fetchUpdates(config.botToken, offset = requestOffset)
        if (result is TelegramApiResult.Error) {
            return SyncOutcome(error = result.message)
        }

        val updates = (result as TelegramApiResult.Success).data
        if (updates.isEmpty()) {
            return SyncOutcome(newReportsCount = 0, updatedPollsCount = 0, newAcksCount = 0)
        }

        val scheduleDao = database.reminderScheduleDao()
        val reportDao = database.collectedReportDao()
        val pollDao = database.pollRecordDao()
        val teamDao = database.teamMemberDao()
        val ackDao = database.ackRecordDao()

        val allSchedules = scheduleDao.getAllSnapshot()
        val schedulesById = allSchedules.associateBy { it.id }
        val collectorSchedules = allSchedules.filter {
            it.scheduleTypeEnum() == ScheduleType.REPORT_COLLECTOR
        }
        val activeMembers = teamDao.getActiveMembers()
        val activeMemberIds = activeMembers.map { it.telegramUserId.trim() }.toSet()

        var maxUpdateId = lastOffset
        var newReports = 0
        var updatedPolls = 0
        var newAcks = 0

        for (update in updates) {
            if (update.updateId > maxUpdateId) {
                maxUpdateId = update.updateId
            }

            // 1. Update Poll participation counts
            val pollUpdate = update.poll
            if (pollUpdate != null) {
                val existing = pollDao.getById(pollUpdate.id)
                if (existing != null) {
                    pollDao.upsert(
                        existing.copy(
                            question = pollUpdate.question.ifBlank { existing.question },
                            optionsSerialized = pollUpdate.options.joinToString("||") { it.text },
                            voteCountsSerialized = pollUpdate.options.joinToString(",") { it.voterCount.toString() },
                            totalVoters = pollUpdate.totalVoterCount,
                            isClosed = pollUpdate.isClosed,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    updatedPolls++
                }
            }

            // 2. Capture interactive inline button clicks (`callback_query`)
            val cb = update.callbackQuery
            if (cb != null && cb.id.isNotBlank()) {
                val rawData = cb.data.orEmpty().trim()
                val (parsedScheduleId, actionLabel) = parseAckCallbackData(rawData)
                val sender = cb.from
                val senderIdStr = sender?.id?.toString().orEmpty()
                val rosterMember = if (senderIdStr.isNotEmpty()) teamDao.findByTelegramUserId(senderIdStr) else null
                val senderName = rosterMember?.name ?: sender?.displayName() ?: "Telegram User"
                val chatIdStr = cb.message?.chat?.id?.toString() ?: senderIdStr.ifBlank { "Unknown" }
                val matchedSchedule = parsedScheduleId?.takeIf { it > 0L }?.let { schedulesById[it] }
                val scheduleTitle = matchedSchedule?.title
                    ?: cb.message?.text?.lineSequence()?.firstOrNull()?.take(48)?.ifBlank { null }
                    ?: "Broadcast / Reminder"

                if (ackDao.countByCallbackId(cb.id) == 0) {
                    ackDao.insert(
                        AckRecordEntity(
                            callbackQueryId = cb.id,
                            scheduleId = matchedSchedule?.id,
                            scheduleTitle = scheduleTitle,
                            userId = senderIdStr,
                            userName = senderName,
                            userUsername = sender?.username.orEmpty(),
                            actionLabel = actionLabel,
                            chatId = chatIdStr,
                            telegramMessageId = cb.message?.messageId,
                            clickedAt = System.currentTimeMillis()
                        )
                    )
                    newAcks++
                }

                // Acknowledge the Telegram callback query to stop the loading indicator in Telegram
                telegramRepository.answerCallbackQuery(
                    rawToken = config.botToken,
                    callbackQueryId = cb.id,
                    text = "Recorded: $actionLabel"
                )
            }

            // 3. Collect incoming human text replies
            val msg = update.message ?: continue
            val text = msg.text?.trim().orEmpty()
            val sender = msg.from ?: continue
            val chat = msg.chat ?: continue
            if (sender.isBot || text.isBlank() || text.startsWith("/")) continue

            val chatIdStr = chat.id.toString()
            val senderIdStr = sender.id.toString()
            val replyToId = msg.replyToMessage?.messageId
            val msgTimestampMs = if (msg.date > 0L) msg.date * 1000L else System.currentTimeMillis()

            val matchedSchedule = collectorSchedules.firstOrNull { s ->
                replyToId != null && s.lastTelegramMessageId == replyToId
            } ?: collectorSchedules.firstOrNull { s ->
                val target = s.chatIdOverride.ifBlank { config.defaultChatId }.trim()
                target == chatIdStr && s.lastSentAt != null && msgTimestampMs >= (s.lastSentAt - 60_000L)
            } ?: if (chat.type.equals("private", ignoreCase = true) && senderIdStr in activeMemberIds) {
                collectorSchedules.maxByOrNull { it.lastSentAt ?: 0L }
            } else {
                null
            }

            val fallbackSchedule = matchedSchedule ?: allSchedules.firstOrNull { s ->
                replyToId != null && s.lastTelegramMessageId == replyToId
            }

            if (fallbackSchedule != null || senderIdStr in activeMemberIds) {
                val alreadySaved = reportDao.countByMessage(chatIdStr, msg.messageId) > 0
                if (!alreadySaved) {
                    val rosterMember = teamDao.findByTelegramUserId(senderIdStr)
                    reportDao.insert(
                        CollectedReportEntity(
                            scheduleId = fallbackSchedule?.id,
                            scheduleTitle = fallbackSchedule?.title ?: "Direct Team Update",
                            senderUserId = senderIdStr,
                            senderName = rosterMember?.name ?: sender.displayName(),
                            senderUsername = sender.username.orEmpty(),
                            chatId = chatIdStr,
                            telegramMessageId = msg.messageId,
                            responseText = text,
                            receivedAt = msgTimestampMs
                        )
                    )
                    newReports++
                }
            }
        }

        if (maxUpdateId > lastOffset) {
            botConfigStore.saveLastUpdateOffset(maxUpdateId)
        }

        return SyncOutcome(
            newReportsCount = newReports,
            updatedPollsCount = updatedPolls,
            newAcksCount = newAcks
        )
    }

    private fun parseAckCallbackData(rawData: String): Pair<Long?, String> {
        if (rawData.startsWith("ack:")) {
            val parts = rawData.split(":", limit = 3)
            if (parts.size == 3) {
                val sid = parts[1].toLongOrNull()
                val label = parts[2].trim().ifBlank { "Acknowledged" }
                return sid to label
            }
        }
        return null to rawData.ifBlank { "Acknowledged" }.take(40)
    }

    suspend fun sendMultiTargetBroadcast(
        title: String,
        message: String,
        targets: List<BroadcastTarget>,
        actionButtons: List<String> = emptyList(),
        silentNotification: Boolean = false,
        autoPin: Boolean = false
    ): BroadcastOutcome {
        val cleanTitle = title.trim().ifBlank { "Office Broadcast" }
        val config = botConfigStore.getConfig()
        if (config.botToken.isBlank()) {
            return BroadcastOutcome(
                title = cleanTitle,
                error = "Configure your Bot Token in Setup before sending a broadcast."
            )
        }

        val uniqueTargets = targets
            .map { it.copy(chatId = ScheduleUtils.sanitizeChatId(it.chatId)) }
            .filter { it.chatId.isNotBlank() }
            .distinctBy { "${it.chatId}#${it.topicId ?: 0}" }

        if (uniqueTargets.isEmpty()) {
            return BroadcastOutcome(
                title = cleanTitle,
                error = "Select at least one Telegram group or individual recipient."
            )
        }

        val now = System.currentTimeMillis()
        val expandedText = ScheduleUtils.expandMessageTemplate(
            template = message.trim(),
            scheduleTitle = cleanTitle,
            nowMillis = now
        )
        if (expandedText.isBlank()) {
            return BroadcastOutcome(
                title = cleanTitle,
                error = "Broadcast message cannot be empty."
            )
        }

        val logDao = database.deliveryLogDao()
        val results = mutableListOf<BroadcastDeliveryItem>()
        var sentCount = 0
        var failedCount = 0

        for (target in uniqueTargets) {
            val isIndividual = target.targetType == "INDIVIDUAL" || target.chatId.all { it.isDigit() }
            val threadId = if (isIndividual) null else target.topicId?.takeIf { it > 0 }
            when (
                val res = telegramRepository.sendMessage(
                    rawToken = config.botToken,
                    rawChatId = target.chatId,
                    text = expandedText,
                    messageThreadId = threadId,
                    disableNotification = silentNotification,
                    actionButtons = actionButtons,
                    callbackScheduleId = 0L
                )
            ) {
                is TelegramApiResult.Success -> {
                    sentCount++
                    val msgId = res.data
                    val notes = mutableListOf("Broadcast delivered (msg #$msgId)")
                    if (actionButtons.isNotEmpty()) {
                        notes.add("${actionButtons.size} button(s)")
                    }
                    if (autoPin && !isIndividual) {
                        when (
                            telegramRepository.pinChatMessage(
                                rawToken = config.botToken,
                                rawChatId = target.chatId,
                                messageId = msgId,
                                disableNotification = silentNotification
                            )
                        ) {
                            is TelegramApiResult.Success -> notes.add("pinned")
                            is TelegramApiResult.Error -> notes.add("pin skipped")
                        }
                    }
                    val detail = notes.joinToString(" • ")
                    logDao.insert(
                        DeliveryLogEntity(
                            scheduleId = null,
                            scheduleTitle = "Broadcast • $cleanTitle (${target.name})",
                            chatId = target.chatId,
                            messagePreview = expandedText.take(140),
                            status = DeliveryStatus.SENT.name,
                            telegramMessageId = msgId,
                            detail = detail,
                            timestamp = System.currentTimeMillis()
                        )
                    )
                    results.add(
                        BroadcastDeliveryItem(
                            recipientName = target.name,
                            chatId = target.chatId,
                            targetType = if (isIndividual) "INDIVIDUAL" else "GROUP",
                            topicId = threadId,
                            success = true,
                            telegramMessageId = msgId,
                            detail = detail
                        )
                    )
                }

                is TelegramApiResult.Error -> {
                    failedCount++
                    logDao.insert(
                        DeliveryLogEntity(
                            scheduleId = null,
                            scheduleTitle = "Broadcast • $cleanTitle (${target.name})",
                            chatId = target.chatId,
                            messagePreview = expandedText.take(140),
                            status = DeliveryStatus.FAILED.name,
                            detail = res.message,
                            timestamp = System.currentTimeMillis()
                        )
                    )
                    results.add(
                        BroadcastDeliveryItem(
                            recipientName = target.name,
                            chatId = target.chatId,
                            targetType = if (isIndividual) "INDIVIDUAL" else "GROUP",
                            topicId = threadId,
                            success = false,
                            telegramMessageId = null,
                            detail = res.message
                        )
                    )
                }
            }
        }

        return BroadcastOutcome(
            title = cleanTitle,
            total = uniqueTargets.size,
            sent = sentCount,
            failed = failedCount,
            items = results
        )
    }

    suspend fun findMissingMembers(
        sinceMillis: Long,
        scheduleId: Long? = null
    ): List<TeamMemberEntity> {
        val activeMembers = database.teamMemberDao().getActiveMembers()
        if (activeMembers.isEmpty()) return emptyList()

        val recentReports = database.collectedReportDao().getReportsSince(sinceMillis)
            .let { list -> if (scheduleId != null) list.filter { it.scheduleId == scheduleId || it.scheduleId == null } else list }

        val submittedUserIds = recentReports.map { it.senderUserId.trim() }.toSet()
        val submittedUsernames = recentReports
            .map { it.senderUsername.trim().removePrefix("@").lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        return activeMembers.filter { member ->
            val idMatch = member.telegramUserId.trim() in submittedUserIds
            val cleanUser = member.username.trim().removePrefix("@").lowercase()
            val usernameMatch = cleanUser.isNotEmpty() && cleanUser in submittedUsernames
            !idMatch && !usernameMatch
        }
    }

    suspend fun nudgeMissingMembers(
        missingMembers: List<TeamMemberEntity>,
        scheduleTitle: String,
        nudgeTemplate: String
    ): NudgeOutcome {
        val config = botConfigStore.getConfig()
        if (config.botToken.isBlank()) {
            return NudgeOutcome(error = "Configure your Bot Token in Setup first.")
        }
        if (missingMembers.isEmpty()) {
            return NudgeOutcome(sentCount = 0, failedCount = 0)
        }

        val logDao = database.deliveryLogDao()
        var sent = 0
        var failed = 0
        val now = System.currentTimeMillis()

        for (member in missingMembers) {
            val personalized = ScheduleUtils.expandMessageTemplate(
                template = "Hi ${member.name}, $nudgeTemplate",
                scheduleTitle = scheduleTitle,
                nowMillis = now
            )
            when (
                val res = telegramRepository.sendMessage(
                    rawToken = config.botToken,
                    rawChatId = member.telegramUserId,
                    text = personalized
                )
            ) {
                is TelegramApiResult.Success -> {
                    sent++
                    logDao.insert(
                        DeliveryLogEntity(
                            scheduleId = null,
                            scheduleTitle = "Follow-Up Nudge • ${member.name}",
                            chatId = member.telegramUserId,
                            messagePreview = personalized.take(140),
                            status = DeliveryStatus.SENT.name,
                            telegramMessageId = res.data,
                            detail = "Private follow-up nudge sent (msg #${res.data})",
                            timestamp = System.currentTimeMillis()
                        )
                    )
                }

                is TelegramApiResult.Error -> {
                    failed++
                    logDao.insert(
                        DeliveryLogEntity(
                            scheduleId = null,
                            scheduleTitle = "Follow-Up Nudge • ${member.name}",
                            chatId = member.telegramUserId,
                            messagePreview = personalized.take(140),
                            status = DeliveryStatus.FAILED.name,
                            detail = res.message,
                            timestamp = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
        return NudgeOutcome(sentCount = sent, failedCount = failed)
    }

    suspend fun sendManagerSummary(
        targetChatId: String,
        scheduleTitle: String,
        reports: List<CollectedReportEntity>,
        missingMembers: List<TeamMemberEntity>
    ): TelegramApiResult<Long> {
        val config = botConfigStore.getConfig()
        val destination = ScheduleUtils.sanitizeChatId(targetChatId).ifBlank { config.defaultChatId.trim() }
        val now = System.currentTimeMillis()
        val dateHeader = ScheduleUtils.formatTimestamp(now)

        val summaryText = buildString {
            appendLine("Manager Report Summary — $scheduleTitle")
            appendLine("Compiled: $dateHeader")
            appendLine("Submitted: ${reports.size} | Missing: ${missingMembers.size}")
            appendLine()
            if (reports.isEmpty()) {
                appendLine("No team submissions received yet.")
            } else {
                reports.take(30).forEachIndexed { idx, r ->
                    appendLine("${idx + 1}. ${r.senderName} (${ScheduleUtils.formatTimestamp(r.receivedAt)}):")
                    appendLine("   ${r.responseText}")
                }
            }
            if (missingMembers.isNotEmpty()) {
                appendLine()
                append("Pending submission: ")
                append(missingMembers.joinToString(", ") { it.name })
            }
        }.trim().take(4000)

        val res = telegramRepository.sendMessage(
            rawToken = config.botToken,
            rawChatId = destination,
            text = summaryText
        )

        val logDao = database.deliveryLogDao()
        when (res) {
            is TelegramApiResult.Success -> {
                logDao.insert(
                    DeliveryLogEntity(
                        scheduleId = null,
                        scheduleTitle = "Manager Summary • $scheduleTitle",
                        chatId = destination,
                        messagePreview = summaryText.take(140),
                        status = DeliveryStatus.SENT.name,
                        telegramMessageId = res.data,
                        detail = "Compiled ${reports.size} report(s) into summary (msg #${res.data})",
                        timestamp = now
                    )
                )
            }
            is TelegramApiResult.Error -> {
                logDao.insert(
                    DeliveryLogEntity(
                        scheduleId = null,
                        scheduleTitle = "Manager Summary • $scheduleTitle",
                        chatId = destination.ifBlank { "Missing" },
                        messagePreview = summaryText.take(140),
                        status = DeliveryStatus.FAILED.name,
                        detail = res.message,
                        timestamp = now
                    )
                )
            }
        }
        return res
    }
}
