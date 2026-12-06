package com.example.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.export.BackupExportManager
import com.example.data.export.ManualPdfBuilder
import com.example.data.local.AckRecordEntity
import com.example.data.local.CollectedReportEntity
import com.example.data.local.DeliveryLogEntity
import com.example.data.local.HolidayDateEntity
import com.example.data.local.MessageTemplateEntity
import com.example.data.local.PollRecordEntity
import com.example.data.local.ReminderScheduleEntity
import com.example.data.local.TeamMemberEntity
import com.example.data.local.TelegramGroupEntity
import com.example.data.model.BotConfig
import com.example.data.model.DeliveryStatus
import com.example.data.model.DetectedTelegramChat
import com.example.data.model.IntervalUnit
import com.example.data.model.IsoWeekday
import com.example.data.model.PollPreset
import com.example.data.model.ScheduleType
import com.example.data.model.ScheduleUtils
import com.example.data.model.TelegramParseMode
import com.example.data.repository.BroadcastOutcome
import com.example.data.repository.BroadcastTarget
import com.example.data.repository.TelegramApiResult
import com.example.webpanel.WebPanelState
import com.example.widget.TelePulseWidgetProvider
import com.example.worker.ScheduleWorkTelemetry
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ScheduleDraft(
    val id: Long? = null,
    val title: String = "",
    val message: String = "",
    val scheduleType: ScheduleType = ScheduleType.REMINDER,
    val chatIdOverride: String = "",
    val groupId: Long? = null,
    val messageThreadId: Int? = null,
    val intervalValue: Long = 1L,
    val intervalUnit: IntervalUnit = IntervalUnit.DAYS,
    val startHour: Int = 9,
    val startMinute: Int = 0,
    val activeDays: Set<Int> = IsoWeekday.WEEKDAYS,
    val parseMode: TelegramParseMode = TelegramParseMode.NONE,
    val silentNotification: Boolean = false,
    val autoPin: Boolean = false,
    val deletePreviousMessage: Boolean = false,
    val autoNudgeEnabled: Boolean = true,
    val nudgeDelayMinutes: Int = 60,
    val nudgeMessage: String = "Friendly reminder: Please reply with your update for {{schedule}} when you have a moment!",
    val managerSummaryChatId: String = "",
    val pollOptions: List<String> = listOf("In Office", "Work From Home", "On Leave"),
    val pollIsAnonymous: Boolean = false,
    val pollAllowsMultipleAnswers: Boolean = false,
    val actionButtons: List<String> = emptyList(),
    val extraRecipientIds: Set<Long> = emptySet(),
    val isEnabled: Boolean = true
)

data class BotActionState(
    val isVerifying: Boolean = false,
    val isTestingConnection: Boolean = false,
    val isDetectingGroups: Boolean = false,
    val detectedChats: List<DetectedTelegramChat> = emptyList(),
    val statusBanner: String? = null,
    val isStatusError: Boolean = false
)

data class OfficeOpsActionState(
    val isSyncingUpdates: Boolean = false,
    val isSendingNudges: Boolean = false,
    val isSendingSummary: Boolean = false,
    val lastSyncMessage: String? = null
)

data class NextScheduledRunInfo(
    val scheduleId: Long,
    val scheduleTitle: String,
    val timestampMillis: Long,
    val isSnoozed: Boolean = false
)

private data class LibraryBundle(
    val groups: List<TelegramGroupEntity>,
    val templates: List<MessageTemplateEntity>,
    val holidays: List<HolidayDateEntity>
)

private data class LogBundle(
    val logs: List<DeliveryLogEntity>,
    val lastSuccess: DeliveryLogEntity?
)

data class BroadcastUiState(
    val isSending: Boolean = false,
    val lastOutcome: BroadcastOutcome? = null
)

private data class OfficeOpsBundle(
    val teamMembers: List<TeamMemberEntity>,
    val collectedReports: List<CollectedReportEntity>,
    val pollRecords: List<PollRecordEntity>,
    val ackRecords: List<AckRecordEntity>,
    val opsAction: OfficeOpsActionState
)

data class TelePulseUiState(
    val botConfig: BotConfig = BotConfig(),
    val schedules: List<ReminderScheduleEntity> = emptyList(),
    val groups: List<TelegramGroupEntity> = emptyList(),
    val templates: List<MessageTemplateEntity> = emptyList(),
    val holidays: List<HolidayDateEntity> = emptyList(),
    val teamMembers: List<TeamMemberEntity> = emptyList(),
    val collectedReports: List<CollectedReportEntity> = emptyList(),
    val pollRecords: List<PollRecordEntity> = emptyList(),
    val ackRecords: List<AckRecordEntity> = emptyList(),
    val logs: List<DeliveryLogEntity> = emptyList(),
    val lastSuccessfulLog: DeliveryLogEntity? = null,
    val workTelemetry: Map<Long, ScheduleWorkTelemetry> = emptyMap(),
    val nextRunByScheduleId: Map<Long, Long> = emptyMap(),
    val nextScheduledRun: NextScheduledRunInfo? = null,
    val botAction: BotActionState = BotActionState(),
    val opsAction: OfficeOpsActionState = OfficeOpsActionState(),
    val webPanel: WebPanelState = WebPanelState(),
    val broadcast: BroadcastUiState = BroadcastUiState()
) {
    val activeScheduleCount: Int
        get() = if (botConfig.isSchedulerPaused) 0 else schedules.count { it.isEnabled }
    val enabledScheduleCount: Int get() = schedules.count { it.isEnabled }
    val totalSentCount: Int get() = schedules.sumOf { it.sentCount }
}

class TelePulseViewModel(private val container: AppContainer) : ViewModel() {

    private val appContext = container.application.applicationContext
    private val scheduleDao = container.database.reminderScheduleDao()
    private val logDao = container.database.deliveryLogDao()
    private val groupDao = container.database.telegramGroupDao()
    private val templateDao = container.database.messageTemplateDao()
    private val holidayDao = container.database.holidayDateDao()
    private val teamMemberDao = container.database.teamMemberDao()
    private val collectedReportDao = container.database.collectedReportDao()
    private val pollRecordDao = container.database.pollRecordDao()
    private val ackRecordDao = container.database.ackRecordDao()
    private val botConfigStore = container.botConfigStore
    private val telegramRepository = container.telegramRepository
    private val scheduler = container.reminderScheduler
    private val backupExportManager = container.backupExportManager
    private val officeOpsSyncManager = container.officeOpsSyncManager

    private val botActionFlow = MutableStateFlow(BotActionState())
    private val opsActionFlow = MutableStateFlow(OfficeOpsActionState())
    private val broadcastUiFlow = MutableStateFlow(BroadcastUiState())

    private var realtimeCloudSyncJob: Job? = null
    private val knownCloudSyncedLocalIds = mutableSetOf<Long>()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 6)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val libraryBundleFlow = combine(
        groupDao.observeAll(),
        templateDao.observeAll(),
        holidayDao.observeAll()
    ) { groups, templates, holidays ->
        LibraryBundle(groups, templates, holidays)
    }

    private val logBundleFlow = combine(
        logDao.observeRecentLogs(),
        logDao.observeLastSuccessfulLog()
    ) { recentLogs, lastSuccess ->
        LogBundle(recentLogs, lastSuccess)
    }

    private val officeOpsBundleFlow = combine(
        teamMemberDao.observeAll(),
        collectedReportDao.observeRecentReports(),
        pollRecordDao.observeRecentPolls(),
        ackRecordDao.observeRecentAcks(),
        opsActionFlow
    ) { members, reports, polls, acks, action ->
        OfficeOpsBundle(members, reports, polls, acks, action)
    }

    private val coreBundleFlow = combine(
        botConfigStore.configFlow,
        scheduleDao.observeAll(),
        scheduler.observeWorkTelemetryByScheduleId()
    ) { config, schedules, telemetry ->
        Triple(config, schedules, telemetry)
    }

    private val actionAndWebFlow = combine(
        botActionFlow,
        container.webPanelServer.state,
        broadcastUiFlow
    ) { botAction, webPanel, broadcast ->
        Triple(botAction, webPanel, broadcast)
    }

    val uiState: StateFlow<TelePulseUiState> = combine(
        coreBundleFlow,
        libraryBundleFlow,
        logBundleFlow,
        officeOpsBundleFlow,
        actionAndWebFlow
    ) { (config, schedules, telemetry), library, logBundle, opsBundle, (botAction, webPanel, broadcast) ->
        val now = System.currentTimeMillis()
        val holidayIsoSet = library.holidays.map { it.dateIso }.toSet()
        val nextRuns = mutableMapOf<Long, Long>()
        var earliestNext: NextScheduledRunInfo? = null

        if (!config.isSchedulerPaused) {
            for (schedule in schedules) {
                if (!schedule.isEnabled) continue
                val activeDays = schedule.activeDaysSet()
                val wmNext = telemetry[schedule.id]?.nextRunTimeMillis
                val resolvedNext = if (
                    !schedule.skipNextRun &&
                    wmNext != null &&
                    wmNext > now &&
                    ScheduleUtils.isDateAllowed(wmNext, activeDays, holidayIsoSet)
                ) {
                    wmNext
                } else {
                    ScheduleUtils.computeNextRunTimestampMillis(
                        startHour = schedule.startHour,
                        startMinute = schedule.startMinute,
                        intervalMinutes = schedule.totalIntervalMinutes(),
                        activeDays = activeDays,
                        holidayDatesIso = holidayIsoSet,
                        skipNextRun = schedule.skipNextRun,
                        nowMillis = now
                    )
                }
                nextRuns[schedule.id] = resolvedNext
                if (earliestNext == null || resolvedNext < earliestNext.timestampMillis) {
                    earliestNext = NextScheduledRunInfo(
                        scheduleId = schedule.id,
                        scheduleTitle = schedule.title,
                        timestampMillis = resolvedNext,
                        isSnoozed = schedule.skipNextRun
                    )
                }
            }
        }

        TelePulseUiState(
            botConfig = config,
            schedules = schedules,
            groups = library.groups,
            templates = library.templates,
            holidays = library.holidays,
            teamMembers = opsBundle.teamMembers,
            collectedReports = opsBundle.collectedReports,
            pollRecords = opsBundle.pollRecords,
            ackRecords = opsBundle.ackRecords,
            logs = logBundle.logs,
            lastSuccessfulLog = logBundle.lastSuccess,
            workTelemetry = telemetry,
            nextRunByScheduleId = nextRuns,
            nextScheduledRun = earliestNext,
            botAction = botAction,
            opsAction = opsBundle.opsAction,
            webPanel = webPanel,
            broadcast = broadcast
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TelePulseUiState()
    )

    // --- PC Web Panel Control ---

    fun startWebPanel() {
        viewModelScope.launch(Dispatchers.IO) {
            val state = container.webPanelServer.start()
            if (state.isRunning) {
                _snackbarEvents.tryEmit("PC Web Panel online at ${state.url}")
            } else {
                _snackbarEvents.tryEmit(state.errorMessage ?: "Unable to start PC Web Panel")
            }
        }
    }

    fun stopWebPanel() {
        viewModelScope.launch(Dispatchers.IO) {
            container.webPanelServer.stop()
            _snackbarEvents.tryEmit("PC Web Panel stopped")
        }
    }

    fun regenerateWebPanelPin() {
        viewModelScope.launch(Dispatchers.IO) {
            container.webPanelServer.regeneratePin()
            _snackbarEvents.tryEmit("Rotated 6-digit Access PIN & disconnected active PCs")
        }
    }

    fun regenerateWebPanelAdminPin() {
        viewModelScope.launch(Dispatchers.IO) {
            container.webPanelServer.regenerateAdminPin()
            _snackbarEvents.tryEmit("Rotated 6-digit Admin Portal PIN & disconnected active admin browsers")
        }
    }

    fun disconnectAllWebPanelSessions() {
        viewModelScope.launch(Dispatchers.IO) {
            container.webPanelServer.disconnectAllSessions()
            _snackbarEvents.tryEmit("Disconnected all active PC browser sessions")
        }
    }

    // --- Global Scheduler Pause / Resume ---

    fun setGlobalSchedulerPaused(paused: Boolean) {
        viewModelScope.launch {
            botConfigStore.setSchedulerPaused(paused)
            if (paused) {
                scheduler.pauseAllSchedules()
                _snackbarEvents.tryEmit("Background schedules paused (saved settings kept)")
            } else {
                val enabled = scheduleDao.getAllEnabled()
                scheduler.resumeAllSchedules(enabled)
                _snackbarEvents.tryEmit("Resumed ${enabled.size} background schedule(s)")
            }
            TelePulseWidgetProvider.requestUpdate(appContext)
        }
    }

    // --- Bot Credentials & Test Connection ---

    fun saveBotCredentials(token: String, defaultChatId: String) {
        viewModelScope.launch {
            val cleanToken = ScheduleUtils.sanitizeBotToken(token)
            val cleanChatId = ScheduleUtils.sanitizeChatId(defaultChatId)
            botConfigStore.saveCredentials(cleanToken, cleanChatId)
            Firebase.auth.currentUser?.uid?.let { uid ->
                if (cleanToken.isNotBlank()) {
                    container.subscriptionRepository.saveCloudTelegramConfig(uid, cleanToken, cleanChatId)
                }
            }
            botActionFlow.value = botActionFlow.value.copy(
                statusBanner = "Credentials saved privately on device & synced to your Cloud account.",
                isStatusError = false
            )
            _snackbarEvents.tryEmit("Bot credentials saved & synced")
        }
    }

    fun verifyBotConnection(token: String, defaultChatId: String) {
        viewModelScope.launch {
            val cleanToken = ScheduleUtils.sanitizeBotToken(token)
            val cleanChatId = ScheduleUtils.sanitizeChatId(defaultChatId)
            botConfigStore.saveCredentials(cleanToken, cleanChatId)
            botActionFlow.value = botActionFlow.value.copy(isVerifying = true, statusBanner = null)
            when (val result = telegramRepository.verifyBot(cleanToken)) {
                is TelegramApiResult.Success -> {
                    val bot = result.data
                    val username = bot.username.orEmpty()
                    botConfigStore.updateVerifiedBotProfile(username, bot.firstName)
                    val label = if (username.isNotBlank()) "@$username" else bot.firstName
                    botActionFlow.value = botActionFlow.value.copy(
                        isVerifying = false,
                        statusBanner = "Verified official bot $label (ID ${bot.id}).",
                        isStatusError = false
                    )
                    _snackbarEvents.tryEmit("Connected to $label")
                }

                is TelegramApiResult.Error -> {
                    botActionFlow.value = botActionFlow.value.copy(
                        isVerifying = false,
                        statusBanner = result.message,
                        isStatusError = true
                    )
                }
            }
        }
    }

    fun testConnection(token: String, chatId: String) {
        viewModelScope.launch {
            val cleanToken = ScheduleUtils.sanitizeBotToken(token)
            val cleanChatId = ScheduleUtils.sanitizeChatId(chatId)
            botConfigStore.saveCredentials(cleanToken, cleanChatId)
            botActionFlow.value = botActionFlow.value.copy(isTestingConnection = true, statusBanner = null)
            val verifyResult = telegramRepository.verifyBot(cleanToken)
            if (verifyResult is TelegramApiResult.Error) {
                botActionFlow.value = botActionFlow.value.copy(
                    isTestingConnection = false,
                    statusBanner = "Token check failed: ${verifyResult.message}",
                    isStatusError = true
                )
                return@launch
            }
            val bot = (verifyResult as TelegramApiResult.Success).data
            val username = bot.username.orEmpty()
            botConfigStore.updateVerifiedBotProfile(username, bot.firstName)
            val botLabel = if (username.isNotBlank()) "@$username" else bot.firstName

            val now = System.currentTimeMillis()
            val text = ScheduleUtils.expandMessageTemplate(
                template = "TelePulse connection test ({{day}}, {{date}} at {{time}}): Bot $botLabel is verified and ready to deliver scheduled reminders!",
                scheduleTitle = "Test Connection",
                nowMillis = now
            )
            when (val sendResult = telegramRepository.sendMessage(cleanToken, cleanChatId, text)) {
                is TelegramApiResult.Success -> {
                    val msgId = sendResult.data
                    logDao.insert(
                        DeliveryLogEntity(
                            scheduleId = null,
                            scheduleTitle = "Test Connection",
                            chatId = cleanChatId,
                            messagePreview = text.take(140),
                            status = DeliveryStatus.SENT.name,
                            telegramMessageId = msgId,
                            detail = "Verified $botLabel & delivered test message (msg #$msgId)",
                            timestamp = now
                        )
                    )
                    botActionFlow.value = botActionFlow.value.copy(
                        isTestingConnection = false,
                        statusBanner = "Connection verified ($botLabel) • Test message delivered to $cleanChatId (msg #$msgId).",
                        isStatusError = false
                    )
                    _snackbarEvents.tryEmit("Test Connection succeeded (msg #$msgId)")
                    TelePulseWidgetProvider.requestUpdate(appContext)
                }

                is TelegramApiResult.Error -> {
                    logDao.insert(
                        DeliveryLogEntity(
                            scheduleId = null,
                            scheduleTitle = "Test Connection",
                            chatId = cleanChatId.ifBlank { "Missing" },
                            messagePreview = text.take(140),
                            status = DeliveryStatus.FAILED.name,
                            detail = sendResult.message,
                            timestamp = now
                        )
                    )
                    botActionFlow.value = botActionFlow.value.copy(
                        isTestingConnection = false,
                        statusBanner = "Bot $botLabel verified, but sending to $cleanChatId failed: ${sendResult.message}",
                        isStatusError = true
                    )
                }
            }
        }
    }

    fun detectRecentChats(token: String) {
        viewModelScope.launch {
            val cleanToken = ScheduleUtils.sanitizeBotToken(token)
            botActionFlow.value = botActionFlow.value.copy(isDetectingGroups = true, statusBanner = null)
            when (val result = telegramRepository.detectRecentChats(cleanToken)) {
                is TelegramApiResult.Success -> {
                    val chats = result.data
                    val msg = if (chats.isEmpty()) {
                        "No recent chats found. Send a message in your group or send /start directly to your bot, then retry."
                    } else {
                        "Found ${chats.size} recent chat(s) (groups & individuals). Tap to use or save to Directory."
                    }
                    botActionFlow.value = botActionFlow.value.copy(
                        isDetectingGroups = false,
                        detectedChats = chats,
                        statusBanner = msg,
                        isStatusError = chats.isEmpty()
                    )
                }

                is TelegramApiResult.Error -> {
                    botActionFlow.value = botActionFlow.value.copy(
                        isDetectingGroups = false,
                        statusBanner = result.message,
                        isStatusError = true
                    )
                }
            }
        }
    }

    fun setNotifyOnSend(enabled: Boolean) {
        viewModelScope.launch { botConfigStore.setNotifyOnSend(enabled) }
    }

    // --- Office Reports Collector, Missing-Submission Nudge, Polls & Team Roster ---

    fun syncRepliesAndPolls() {
        viewModelScope.launch {
            opsActionFlow.value = opsActionFlow.value.copy(isSyncingUpdates = true, lastSyncMessage = null)
            val outcome = officeOpsSyncManager.syncRepliesAndPolls()
            val message = if (outcome.error != null) {
                outcome.error
            } else {
                "Synced: ${outcome.newReportsCount} report(s), ${outcome.updatedPollsCount} poll update(s), ${outcome.newAcksCount} button click(s)."
            }
            opsActionFlow.value = opsActionFlow.value.copy(
                isSyncingUpdates = false,
                lastSyncMessage = message
            )
            _snackbarEvents.tryEmit(message)
        }
    }

    fun clearAckRecords() {
        viewModelScope.launch {
            ackRecordDao.clearAll()
            _snackbarEvents.tryEmit("Cleared recorded button acknowledgements")
        }
    }

    fun sendBroadcast(
        title: String,
        message: String,
        targets: List<BroadcastTarget>,
        actionButtons: List<String>,
        silentNotification: Boolean,
        autoPin: Boolean
    ) {
        viewModelScope.launch {
            broadcastUiFlow.value = broadcastUiFlow.value.copy(isSending = true)
            val outcome = officeOpsSyncManager.sendMultiTargetBroadcast(
                title = title,
                message = message,
                targets = targets,
                actionButtons = actionButtons,
                silentNotification = silentNotification,
                autoPin = autoPin
            )
            broadcastUiFlow.value = BroadcastUiState(
                isSending = false,
                lastOutcome = outcome
            )
            val feedback = outcome.error
                ?: "Broadcast delivered to ${outcome.sent}/${outcome.total} recipient(s)"
            _snackbarEvents.tryEmit(feedback)
        }
    }

    fun clearBroadcastOutcome() {
        broadcastUiFlow.value = broadcastUiFlow.value.copy(lastOutcome = null)
    }

    fun nudgeMissingMembersNow(
        missingMembers: List<TeamMemberEntity>,
        scheduleTitle: String,
        nudgeMessage: String
    ) {
        viewModelScope.launch {
            if (missingMembers.isEmpty()) {
                _snackbarEvents.tryEmit("All active team members have already submitted!")
                return@launch
            }
            opsActionFlow.value = opsActionFlow.value.copy(isSendingNudges = true)
            val outcome = officeOpsSyncManager.nudgeMissingMembers(
                missingMembers = missingMembers,
                scheduleTitle = scheduleTitle,
                nudgeTemplate = nudgeMessage
            )
            opsActionFlow.value = opsActionFlow.value.copy(isSendingNudges = false)
            val feedback = when {
                outcome.error != null -> outcome.error
                outcome.failedCount == 0 -> "Sent private nudge to ${outcome.sentCount} missing team member(s)"
                else -> "Nudged ${outcome.sentCount}, failed ${outcome.failedCount} (check Logs)"
            }
            _snackbarEvents.tryEmit(feedback)
        }
    }

    fun sendManagerSummaryNow(
        targetChatId: String,
        scheduleTitle: String,
        reports: List<CollectedReportEntity>,
        missingMembers: List<TeamMemberEntity>
    ) {
        viewModelScope.launch {
            opsActionFlow.value = opsActionFlow.value.copy(isSendingSummary = true)
            val res = officeOpsSyncManager.sendManagerSummary(
                targetChatId = targetChatId,
                scheduleTitle = scheduleTitle,
                reports = reports,
                missingMembers = missingMembers
            )
            opsActionFlow.value = opsActionFlow.value.copy(isSendingSummary = false)
            when (res) {
                is TelegramApiResult.Success -> _snackbarEvents.tryEmit("Manager summary delivered (msg #${res.data})")
                is TelegramApiResult.Error -> _snackbarEvents.tryEmit("Summary failed: ${res.message}")
            }
        }
    }

    fun exportCollectedReportsCsv(uri: Uri) {
        viewModelScope.launch {
            try {
                val csv = withContext(Dispatchers.IO) {
                    backupExportManager.serializeCollectedReportsCsv(collectedReportDao.getAllSnapshot())
                }
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(csv.toByteArray(Charsets.UTF_8))
                    } ?: error("Unable to open output stream")
                }
                _snackbarEvents.tryEmit("Exported collected team reports as CSV")
            } catch (e: Exception) {
                _snackbarEvents.tryEmit("Report CSV export failed: ${e.localizedMessage ?: "I/O error"}")
            }
        }
    }

    fun clearCollectedReports() {
        viewModelScope.launch {
            collectedReportDao.clearAll()
            _snackbarEvents.tryEmit("Cleared collected reports")
        }
    }

    fun saveTeamMember(
        id: Long?,
        name: String,
        telegramUserId: String,
        username: String,
        department: String
    ) {
        viewModelScope.launch {
            val entity = TeamMemberEntity(
                id = id ?: 0L,
                name = name.trim(),
                telegramUserId = telegramUserId.trim(),
                username = username.trim().removePrefix("@"),
                department = department.trim().ifBlank { "Office" },
                isActive = true
            )
            if (id != null && id > 0L) teamMemberDao.update(entity) else teamMemberDao.insert(entity)
            Firebase.auth.currentUser?.uid?.let { uid ->
                container.subscriptionRepository.upsertCloudTeamMember(uid, entity)
            }
            _snackbarEvents.tryEmit("Saved ${entity.name} to Team Roster & synced")
        }
    }

    fun importIndividualsToTeamRoster() {
        viewModelScope.launch {
            val individuals = groupDao.getAllSnapshot().filter { it.targetType == "INDIVIDUAL" }
            var added = 0
            for (indiv in individuals) {
                if (teamMemberDao.findByTelegramUserId(indiv.chatId.trim()) == null) {
                    val member = TeamMemberEntity(
                        name = indiv.name,
                        telegramUserId = indiv.chatId.trim(),
                        department = "Office"
                    )
                    teamMemberDao.insert(member)
                    Firebase.auth.currentUser?.uid?.let { uid ->
                        container.subscriptionRepository.upsertCloudTeamMember(uid, member)
                    }
                    added++
                }
            }
            _snackbarEvents.tryEmit(
                if (added > 0) "Imported $added individual(s) into Team Roster"
                else "No new individual IDs found in Recipients Directory"
            )
        }
    }

    fun toggleTeamMemberActive(member: TeamMemberEntity, active: Boolean) {
        viewModelScope.launch {
            teamMemberDao.setActive(member.id, active)
            Firebase.auth.currentUser?.uid?.let { uid ->
                container.subscriptionRepository.upsertCloudTeamMember(uid, member.copy(isActive = active))
            }
        }
    }

    fun deleteTeamMember(member: TeamMemberEntity) {
        viewModelScope.launch {
            teamMemberDao.deleteById(member.id)
            Firebase.auth.currentUser?.uid?.let { uid ->
                container.subscriptionRepository.deleteCloudTeamMember(uid, member.telegramUserId)
            }
            _snackbarEvents.tryEmit("Removed ${member.name} from roster")
        }
    }

    fun deletePollRecord(pollId: String) {
        viewModelScope.launch {
            pollRecordDao.deleteById(pollId)
            _snackbarEvents.tryEmit("Removed poll record")
        }
    }

    // --- Schedules CRUD ---

    fun saveSchedule(draft: ScheduleDraft) {
        viewModelScope.launch {
            val config = botConfigStore.getConfig()
            val existing = draft.id?.let { scheduleDao.getById(it) }
            val activeCsv = IsoWeekday.toCsv(draft.activeDays)
            val serializedPollOptions = draft.pollOptions
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .ifEmpty { listOf("In Office", "Work From Home", "On Leave") }
                .joinToString("||")
            val serializedActionButtons = draft.actionButtons
                .map { it.trim().replace(":", " ").take(44) }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(6)
                .joinToString("||")
            val serializedExtraRecipients = draft.extraRecipientIds
                .filter { it > 0L && it != draft.groupId }
                .sorted()
                .joinToString(",")

            val entity = if (existing != null) {
                existing.copy(
                    title = draft.title.trim(),
                    message = draft.message.trim(),
                    scheduleType = draft.scheduleType.name,
                    chatIdOverride = draft.chatIdOverride.trim(),
                    groupId = draft.groupId,
                    messageThreadId = draft.messageThreadId?.takeIf { it > 0 },
                    intervalValue = draft.intervalValue.coerceAtLeast(1L),
                    intervalUnit = draft.intervalUnit.name,
                    startHour = draft.startHour.coerceIn(0, 23),
                    startMinute = draft.startMinute.coerceIn(0, 59),
                    activeDaysCsv = activeCsv,
                    parseMode = draft.parseMode.name,
                    silentNotification = draft.silentNotification,
                    autoPin = draft.autoPin,
                    deletePreviousMessage = draft.deletePreviousMessage,
                    autoNudgeEnabled = draft.autoNudgeEnabled,
                    nudgeDelayMinutes = draft.nudgeDelayMinutes.coerceIn(5, 720),
                    nudgeMessage = draft.nudgeMessage.trim(),
                    managerSummaryChatId = draft.managerSummaryChatId.trim(),
                    pollOptionsSerialized = serializedPollOptions,
                    pollIsAnonymous = draft.pollIsAnonymous,
                    pollAllowsMultipleAnswers = draft.pollAllowsMultipleAnswers,
                    actionButtonsSerialized = serializedActionButtons,
                    extraRecipientIdsCsv = serializedExtraRecipients,
                    isEnabled = draft.isEnabled
                )
            } else {
                ReminderScheduleEntity(
                    title = draft.title.trim(),
                    message = draft.message.trim(),
                    scheduleType = draft.scheduleType.name,
                    chatIdOverride = draft.chatIdOverride.trim(),
                    groupId = draft.groupId,
                    messageThreadId = draft.messageThreadId?.takeIf { it > 0 },
                    intervalValue = draft.intervalValue.coerceAtLeast(1L),
                    intervalUnit = draft.intervalUnit.name,
                    startHour = draft.startHour.coerceIn(0, 23),
                    startMinute = draft.startMinute.coerceIn(0, 59),
                    activeDaysCsv = activeCsv,
                    parseMode = draft.parseMode.name,
                    silentNotification = draft.silentNotification,
                    autoPin = draft.autoPin,
                    deletePreviousMessage = draft.deletePreviousMessage,
                    autoNudgeEnabled = draft.autoNudgeEnabled,
                    nudgeDelayMinutes = draft.nudgeDelayMinutes.coerceIn(5, 720),
                    nudgeMessage = draft.nudgeMessage.trim(),
                    managerSummaryChatId = draft.managerSummaryChatId.trim(),
                    pollOptionsSerialized = serializedPollOptions,
                    pollIsAnonymous = draft.pollIsAnonymous,
                    pollAllowsMultipleAnswers = draft.pollAllowsMultipleAnswers,
                    actionButtonsSerialized = serializedActionButtons,
                    extraRecipientIdsCsv = serializedExtraRecipients,
                    isEnabled = draft.isEnabled
                )
            }

            val savedId = if (existing != null) {
                scheduleDao.update(entity)
                entity.id
            } else {
                scheduleDao.insert(entity)
            }

            val persisted = entity.copy(id = savedId)
            scheduler.syncSchedule(persisted, isGlobalPaused = config.isSchedulerPaused)
            TelePulseWidgetProvider.requestUpdate(appContext)
            Firebase.auth.currentUser?.uid?.let { uid ->
                container.subscriptionRepository.upsertCloudSchedule(uid, persisted)
            }

            val cadence = ScheduleUtils.formatCadence(persisted.intervalValue, persisted.intervalUnitEnum())
            _snackbarEvents.tryEmit(
                when {
                    config.isSchedulerPaused -> "Saved \"${persisted.title}\" & synced to cloud (scheduler paused)"
                    persisted.isEnabled -> "Scheduled \"${persisted.title}\" ($cadence) & synced to cloud"
                    else -> "Saved \"${persisted.title}\" (paused, synced to cloud)"
                }
            )
        }
    }

    fun toggleSchedule(schedule: ReminderScheduleEntity, enabled: Boolean) {
        viewModelScope.launch {
            val config = botConfigStore.getConfig()
            val updated = schedule.copy(isEnabled = enabled)
            scheduleDao.setEnabled(schedule.id, enabled)
            scheduler.syncSchedule(updated, isGlobalPaused = config.isSchedulerPaused)
            TelePulseWidgetProvider.requestUpdate(appContext)
            Firebase.auth.currentUser?.uid?.let { uid ->
                container.subscriptionRepository.upsertCloudSchedule(uid, updated)
            }
            _snackbarEvents.tryEmit(if (enabled) "Enabled ${schedule.title}" else "Paused ${schedule.title}")
        }
    }

    fun toggleSkipNextRun(schedule: ReminderScheduleEntity) {
        viewModelScope.launch {
            val newSkip = !schedule.skipNextRun
            scheduleDao.setSkipNextRun(schedule.id, newSkip)
            TelePulseWidgetProvider.requestUpdate(appContext)
            _snackbarEvents.tryEmit(
                if (newSkip) "Next run will be skipped once for \"${schedule.title}\""
                else "Restored next scheduled run for \"${schedule.title}\""
            )
        }
    }

    fun deleteSchedule(schedule: ReminderScheduleEntity) {
        viewModelScope.launch {
            scheduler.cancelSchedule(schedule.id)
            scheduleDao.deleteById(schedule.id)
            TelePulseWidgetProvider.requestUpdate(appContext)
            Firebase.auth.currentUser?.uid?.let { uid ->
                container.subscriptionRepository.deleteCloudSchedule(uid, schedule.id)
            }
            _snackbarEvents.tryEmit("Deleted \"${schedule.title}\" from device & cloud")
        }
    }

    /**
     * Starts real-time Firestore listener + initial bidirectional workspace sync for the signed-in Google user
     * so changes made on the Cloud Web Panel appear immediately in the Android app (and vice versa).
     */
    fun startRealtimeCloudSync(uid: String) {
        if (uid.isBlank()) return
        realtimeCloudSyncJob?.cancel()
        knownCloudSyncedLocalIds.clear()
        realtimeCloudSyncJob = viewModelScope.launch {
            syncWorkspaceWithCloud(uid, showToast = false)
            container.subscriptionRepository.observeCloudSchedules(uid)
                .catch { /* keep existing local state on transient offline errors */ }
                .collect { cloudList ->
                    reconcileCloudSchedulesIntoLocal(uid, cloudList, pushMissingLocals = false)
                }
        }
    }

    fun stopRealtimeCloudSync() {
        realtimeCloudSyncJob?.cancel()
        realtimeCloudSyncJob = null
        knownCloudSyncedLocalIds.clear()
    }

    /**
     * Manual or sign-in full bidirectional Cloud Sync (Schedules + Bot Config + Groups + Templates + Holidays + Roster).
     */
    fun syncSchedulesFromCloud(showToast: Boolean = false) {
        viewModelScope.launch {
            val uid = Firebase.auth.currentUser?.uid ?: return@launch
            syncWorkspaceWithCloud(uid, showToast = showToast)
        }
    }

    private suspend fun syncWorkspaceWithCloud(uid: String, showToast: Boolean) {
        val sub = container.subscriptionRepository.getUserSubscriptionSnapshot(uid)
        if (sub != null && !sub.cloudSyncEnabled) {
            if (showToast) {
                _snackbarEvents.tryEmit("Cloud Schedule Sync is disabled for your User Group.")
            }
            return
        }

        // 1. Sync Telegram Bot Config (push local if cloud empty; pull cloud if local empty)
        val localBot = botConfigStore.getConfig()
        val cloudBot = container.subscriptionRepository.getCloudTelegramConfig(uid)
        if (localBot.botToken.isBlank() && !cloudBot?.botToken.isNullOrBlank()) {
            botConfigStore.saveCredentials(cloudBot!!.botToken, cloudBot.defaultChatId)
        } else if (localBot.botToken.isNotBlank() && cloudBot?.botToken.isNullOrBlank()) {
            container.subscriptionRepository.saveCloudTelegramConfig(uid, localBot.botToken, localBot.defaultChatId)
        }

        // 2. Sync Saved Groups / Recipients
        val cloudGroups = container.subscriptionRepository.getAllCloudGroupsSnapshot(uid)
        val localGroups = groupDao.getAllSnapshot()
        val localGroupChatIds = localGroups.map { it.chatId.trim() }.toSet()
        for (cg in cloudGroups) {
            if (cg.chatId.isNotBlank() && cg.chatId.trim() !in localGroupChatIds) {
                groupDao.insert(
                    TelegramGroupEntity(
                        name = cg.name,
                        chatId = cg.chatId.trim(),
                        targetType = cg.targetType,
                        topicId = cg.topicId.takeIf { it > 0 },
                        topicName = cg.topicName
                    )
                )
            }
        }
        val cloudGroupChatIds = cloudGroups.map { it.chatId.trim() }.toSet()
        for (lg in localGroups) {
            if (lg.chatId.isNotBlank() && lg.chatId.trim() !in cloudGroupChatIds) {
                container.subscriptionRepository.upsertCloudGroup(uid, lg)
            }
        }

        // 3. Sync Message Templates
        val cloudTemplates = container.subscriptionRepository.getAllCloudTemplatesSnapshot(uid)
        val localTemplates = templateDao.getAllSnapshot()
        val localTemplateNames = localTemplates.map { it.name.trim().lowercase() }.toSet()
        for (ct in cloudTemplates) {
            if (ct.name.isNotBlank() && ct.name.trim().lowercase() !in localTemplateNames) {
                templateDao.insert(
                    MessageTemplateEntity(
                        name = ct.name,
                        category = ct.category,
                        body = ct.body,
                        parseMode = ct.parseMode
                    )
                )
            }
        }
        val cloudTemplateNames = cloudTemplates.map { it.name.trim().lowercase() }.toSet()
        for (lt in localTemplates) {
            if (lt.name.isNotBlank() && lt.name.trim().lowercase() !in cloudTemplateNames) {
                container.subscriptionRepository.upsertCloudTemplate(uid, lt)
            }
        }

        // 4. Sync Company Holidays
        val cloudHolidays = container.subscriptionRepository.getAllCloudHolidaysSnapshot(uid)
        val localHolidays = holidayDao.getAllSnapshot()
        val localHolidayDates = localHolidays.map { it.dateIso.trim() }.toSet()
        for (ch in cloudHolidays) {
            if (ch.dateIso.isNotBlank() && ch.dateIso.trim() !in localHolidayDates) {
                holidayDao.insert(HolidayDateEntity(dateIso = ch.dateIso.trim(), label = ch.label))
            }
        }
        val cloudHolidayDates = cloudHolidays.map { it.dateIso.trim() }.toSet()
        for (lh in localHolidays) {
            if (lh.dateIso.isNotBlank() && lh.dateIso.trim() !in cloudHolidayDates) {
                container.subscriptionRepository.upsertCloudHoliday(uid, lh)
            }
        }

        // 5. Sync Team Roster
        val cloudMembers = container.subscriptionRepository.getAllCloudTeamMembersSnapshot(uid)
        val localMembers = teamMemberDao.getAllSnapshot()
        val localMemberIds = localMembers.map { it.telegramUserId.trim() }.toSet()
        for (cm in cloudMembers) {
            if (cm.telegramUserId.isNotBlank() && cm.telegramUserId.trim() !in localMemberIds) {
                teamMemberDao.insert(
                    TeamMemberEntity(
                        name = cm.name,
                        telegramUserId = cm.telegramUserId.trim(),
                        username = cm.username,
                        department = cm.department,
                        isActive = cm.isActive
                    )
                )
            }
        }
        val cloudMemberIds = cloudMembers.map { it.telegramUserId.trim() }.toSet()
        for (lm in localMembers) {
            if (lm.telegramUserId.isNotBlank() && lm.telegramUserId.trim() !in cloudMemberIds) {
                container.subscriptionRepository.upsertCloudTeamMember(uid, lm)
            }
        }

        // 6. Bidirectional Schedules Sync
        val cloudList = container.subscriptionRepository.getAllCloudSchedulesSnapshot(uid)
        val (pulled, pushed) = reconcileCloudSchedulesIntoLocal(uid, cloudList, pushMissingLocals = true)
        if (showToast || pulled > 0) {
            _snackbarEvents.tryEmit("Cloud Sync complete ($pulled updated from Web, $pushed backed up)")
        }
    }

    private suspend fun reconcileCloudSchedulesIntoLocal(
        uid: String,
        cloudList: List<com.example.data.cloud.CloudScheduleRecord>,
        pushMissingLocals: Boolean
    ): Pair<Int, Int> {
        val config = botConfigStore.getConfig()
        val localList = scheduleDao.getAllSnapshot()
        val localById = localList.associateBy { it.id }
        val localByKey = localList.associateBy { "${it.title.trim().lowercase()}|${it.startHour}|${it.startMinute}" }

        var pulled = 0
        val currentCloudLocalIds = mutableSetOf<Long>()

        for (c in cloudList) {
            val match = localById[c.localId]
                ?: localByKey["${c.title.trim().lowercase()}|${c.startHour}|${c.startMinute}"]
            val safeIntervalUnit = c.intervalUnit.uppercase().takeIf { it in listOf("MINUTES", "HOURS", "DAYS") } ?: "DAYS"
            val safeParseMode = c.parseMode.uppercase().takeIf { it in listOf("NONE", "HTML", "MARKDOWN_V2") } ?: "NONE"
            val normalizedPoll = c.pollOptionsSerialized.replace("|", "||")

            if (match == null) {
                val entity = ReminderScheduleEntity(
                    title = c.title,
                    message = c.message,
                    scheduleType = c.scheduleType,
                    chatIdOverride = c.chatIdOverride,
                    intervalValue = c.intervalValue.coerceAtLeast(1L),
                    intervalUnit = safeIntervalUnit,
                    startHour = c.startHour.coerceIn(0, 23),
                    startMinute = c.startMinute.coerceIn(0, 59),
                    activeDaysCsv = c.activeDaysCsv,
                    parseMode = safeParseMode,
                    silentNotification = c.silentNotification,
                    autoPin = c.autoPin,
                    deletePreviousMessage = c.deletePreviousMessage,
                    actionButtonsSerialized = c.actionButtonsSerialized,
                    pollOptionsSerialized = normalizedPoll.ifBlank { "In Office||Work From Home||On Leave" },
                    pollIsAnonymous = c.pollIsAnonymous,
                    pollAllowsMultipleAnswers = c.pollAllowsMultipleAnswers,
                    isEnabled = c.enabled
                )
                val insertedId = scheduleDao.insert(entity)
                currentCloudLocalIds.add(insertedId)
                scheduler.syncSchedule(entity.copy(id = insertedId), isGlobalPaused = config.isSchedulerPaused)
                pulled++
            } else {
                currentCloudLocalIds.add(match.id)
                val changed = match.title != c.title ||
                    match.message != c.message ||
                    match.isEnabled != c.enabled ||
                    match.startHour != c.startHour.coerceIn(0, 23) ||
                    match.startMinute != c.startMinute.coerceIn(0, 59) ||
                    match.chatIdOverride != c.chatIdOverride ||
                    match.activeDaysCsv != c.activeDaysCsv ||
                    match.silentNotification != c.silentNotification ||
                    match.autoPin != c.autoPin ||
                    match.actionButtonsSerialized != c.actionButtonsSerialized
                if (changed) {
                    val updated = match.copy(
                        title = c.title,
                        message = c.message,
                        scheduleType = c.scheduleType,
                        chatIdOverride = c.chatIdOverride,
                        intervalValue = c.intervalValue.coerceAtLeast(1L),
                        intervalUnit = safeIntervalUnit,
                        startHour = c.startHour.coerceIn(0, 23),
                        startMinute = c.startMinute.coerceIn(0, 59),
                        activeDaysCsv = c.activeDaysCsv,
                        parseMode = safeParseMode,
                        silentNotification = c.silentNotification,
                        autoPin = c.autoPin,
                        deletePreviousMessage = c.deletePreviousMessage,
                        actionButtonsSerialized = c.actionButtonsSerialized,
                        isEnabled = c.enabled
                    )
                    scheduleDao.update(updated)
                    scheduler.syncSchedule(updated, isGlobalPaused = config.isSchedulerPaused)
                    pulled++
                }
            }
        }

        // Remove local schedules that were previously synced from cloud and deleted on the Web Panel
        if (!pushMissingLocals && knownCloudSyncedLocalIds.isNotEmpty()) {
            val deletedOnWeb = knownCloudSyncedLocalIds - currentCloudLocalIds
            for (removedId in deletedOnWeb) {
                scheduler.cancelSchedule(removedId)
                scheduleDao.deleteById(removedId)
            }
        }

        var pushed = 0
        if (pushMissingLocals) {
            val cloudLocalIds = cloudList.map { it.localId }.toSet()
            for (local in localList) {
                if (local.id !in cloudLocalIds && local.id !in currentCloudLocalIds) {
                    container.subscriptionRepository.upsertCloudSchedule(uid, local)
                    currentCloudLocalIds.add(local.id)
                    pushed++
                }
            }
        }

        knownCloudSyncedLocalIds.clear()
        knownCloudSyncedLocalIds.addAll(currentCloudLocalIds)

        if (pulled > 0) {
            TelePulseWidgetProvider.requestUpdate(appContext)
        }
        return pulled to pushed
    }

    fun triggerNow(schedule: ReminderScheduleEntity) {
        viewModelScope.launch {
            val config = botConfigStore.getConfig()
            val targetChat = schedule.chatIdOverride.ifBlank { config.defaultChatId }
            if (config.botToken.isBlank() || targetChat.isBlank()) {
                _snackbarEvents.tryEmit("Configure Bot Token & Target Chat ID in Setup first")
                return@launch
            }
            scheduler.triggerImmediateDispatch(schedule.id)
            _snackbarEvents.tryEmit("Queued immediate dispatch for \"${schedule.title}\"")
        }
    }

    // --- Recipients, Templates, Holidays, Backup/Export ---

    fun saveRecipient(
        id: Long?,
        name: String,
        chatId: String,
        targetType: String,
        topicId: Int?,
        topicName: String
    ) {
        viewModelScope.launch {
            val cleanTopicId = if (targetType == "INDIVIDUAL") null else topicId?.takeIf { it > 0 }
            val cleanTopicName = if (targetType == "INDIVIDUAL") "" else topicName.trim()
            val entity = TelegramGroupEntity(
                id = id ?: 0L,
                name = name.trim(),
                chatId = chatId.trim(),
                targetType = targetType,
                topicId = cleanTopicId,
                topicName = cleanTopicName
            )
            if (id != null && id > 0L) groupDao.update(entity) else groupDao.insert(entity)
            Firebase.auth.currentUser?.uid?.let { uid ->
                container.subscriptionRepository.upsertCloudGroup(uid, entity)
            }
            _snackbarEvents.tryEmit("Saved \"${entity.name}\" to Recipients Directory & synced")
        }
    }

    fun saveDetectedChatToDirectory(chat: DetectedTelegramChat) {
        val targetType = if (chat.type.equals("private", ignoreCase = true)) "INDIVIDUAL" else "GROUP"
        saveRecipient(null, chat.title, chat.chatId, targetType, null, "")
    }

    fun deleteRecipient(group: TelegramGroupEntity) {
        viewModelScope.launch {
            groupDao.deleteById(group.id)
            Firebase.auth.currentUser?.uid?.let { uid ->
                container.subscriptionRepository.deleteCloudGroup(uid, group.chatId)
            }
            _snackbarEvents.tryEmit("Removed \"${group.name}\"")
        }
    }

    fun saveTemplate(
        id: Long?,
        name: String,
        category: String,
        body: String,
        parseMode: TelegramParseMode
    ) {
        viewModelScope.launch {
            val entity = MessageTemplateEntity(
                id = id ?: 0L,
                name = name.trim(),
                category = category.trim().ifBlank { "Office" },
                body = body.trim(),
                parseMode = parseMode.name
            )
            if (id != null && id > 0L) templateDao.update(entity) else templateDao.insert(entity)
            Firebase.auth.currentUser?.uid?.let { uid ->
                container.subscriptionRepository.upsertCloudTemplate(uid, entity)
            }
            _snackbarEvents.tryEmit("Saved template \"${entity.name}\" & synced")
        }
    }

    fun deleteTemplate(template: MessageTemplateEntity) {
        viewModelScope.launch {
            templateDao.deleteById(template.id)
            Firebase.auth.currentUser?.uid?.let { uid ->
                container.subscriptionRepository.deleteCloudTemplate(uid, template.name)
            }
            _snackbarEvents.tryEmit("Deleted template \"${template.name}\"")
        }
    }

    fun addHoliday(dateIso: String, label: String) {
        viewModelScope.launch {
            val cleanLabel = label.trim().ifBlank { "Company Holiday" }
            val existing = holidayDao.findByDate(dateIso)
            val saved = if (existing != null) existing.copy(label = cleanLabel)
            else HolidayDateEntity(dateIso = dateIso, label = cleanLabel)
            holidayDao.insert(saved)
            Firebase.auth.currentUser?.uid?.let { uid ->
                container.subscriptionRepository.upsertCloudHoliday(uid, saved)
            }
            TelePulseWidgetProvider.requestUpdate(appContext)
            _snackbarEvents.tryEmit("Added holiday: $cleanLabel ($dateIso) & synced")
        }
    }

    fun deleteHoliday(holiday: HolidayDateEntity) {
        viewModelScope.launch {
            holidayDao.deleteById(holiday.id)
            Firebase.auth.currentUser?.uid?.let { uid ->
                container.subscriptionRepository.deleteCloudHoliday(uid, holiday.dateIso)
            }
            TelePulseWidgetProvider.requestUpdate(appContext)
            _snackbarEvents.tryEmit("Removed holiday ${holiday.label}")
        }
    }

    fun exportBackupJson(uri: Uri) {
        viewModelScope.launch {
            try {
                val json = withContext(Dispatchers.IO) {
                    backupExportManager.serializeBackupJson(
                        schedules = scheduleDao.getAllSnapshot(),
                        groups = groupDao.getAllSnapshot(),
                        templates = templateDao.getAllSnapshot(),
                        holidays = holidayDao.getAllSnapshot()
                    )
                }
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("Unable to open output stream")
                }
                _snackbarEvents.tryEmit("Exported schedules & workspace backup (JSON)")
            } catch (e: Exception) {
                _snackbarEvents.tryEmit("Export failed: ${e.localizedMessage ?: "I/O error"}")
            }
        }
    }

    fun clearBotCredentials() {
        viewModelScope.launch {
            botConfigStore.clearCredentials()
            botActionFlow.value = BotActionState(
                statusBanner = "Stored Bot Token and Default Chat ID have been permanently wiped from this device.",
                isStatusError = false
            )
            TelePulseWidgetProvider.requestUpdate(appContext)
            _snackbarEvents.tryEmit("Bot credentials cleared")
        }
    }

    fun importBackupJson(uri: Uri) {
        viewModelScope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.use { stream ->
                        val maxBytes = BackupExportManager.MAX_BACKUP_BYTES
                        val buffer = ByteArray(8192)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) {
                                return@withContext null
                            }
                            out.write(buffer, 0, read)
                        }
                        out.toString(Charsets.UTF_8.name())
                    }
                }
                if (raw == null) {
                    _snackbarEvents.tryEmit("Backup file is unreadable or exceeds the 2 MB safety limit")
                    return@launch
                }
                val payload = backupExportManager.parseBackupJson(raw)
                if (payload == null) {
                    _snackbarEvents.tryEmit("Invalid TelePulse JSON backup file")
                    return@launch
                }
                val config = botConfigStore.getConfig()
                withContext(Dispatchers.IO) {
                    payload.groups.forEach { g ->
                        groupDao.insert(TelegramGroupEntity(name = g.name, chatId = g.chatId, targetType = g.targetType, topicId = g.topicId, topicName = g.topicName))
                    }
                    payload.templates.forEach { t ->
                        templateDao.insert(MessageTemplateEntity(name = t.name, category = t.category, body = t.body, parseMode = t.parseMode))
                    }
                    payload.holidays.forEach { h ->
                        if (holidayDao.findByDate(h.dateIso) == null) {
                            holidayDao.insert(HolidayDateEntity(dateIso = h.dateIso, label = h.label))
                        }
                    }
                    payload.schedules.forEach { s ->
                        val newEntity = ReminderScheduleEntity(
                            title = s.title,
                            message = s.message,
                            chatIdOverride = s.chatIdOverride,
                            messageThreadId = s.messageThreadId,
                            intervalValue = s.intervalValue.coerceAtLeast(1L),
                            intervalUnit = s.intervalUnit,
                            startHour = s.startHour.coerceIn(0, 23),
                            startMinute = s.startMinute.coerceIn(0, 59),
                            activeDaysCsv = s.activeDaysCsv,
                            parseMode = s.parseMode,
                            silentNotification = s.silentNotification,
                            autoPin = s.autoPin,
                            deletePreviousMessage = s.deletePreviousMessage,
                            isEnabled = s.isEnabled
                        )
                        val insertedId = scheduleDao.insert(newEntity)
                        scheduler.syncSchedule(newEntity.copy(id = insertedId), isGlobalPaused = config.isSchedulerPaused)
                    }
                }
                TelePulseWidgetProvider.requestUpdate(appContext)
                _snackbarEvents.tryEmit("Imported ${payload.schedules.size} schedules & ${payload.groups.size} recipients")
            } catch (e: Exception) {
                _snackbarEvents.tryEmit("Import failed: ${e.localizedMessage ?: "parse error"}")
            }
        }
    }

    fun exportLogsCsv(uri: Uri) {
        viewModelScope.launch {
            try {
                val csv = withContext(Dispatchers.IO) {
                    backupExportManager.serializeLogsCsv(logDao.getAllSnapshot())
                }
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(csv.toByteArray(Charsets.UTF_8))
                    } ?: error("Unable to open output stream")
                }
                _snackbarEvents.tryEmit("Exported delivery logs as CSV")
            } catch (e: Exception) {
                _snackbarEvents.tryEmit("CSV export failed: ${e.localizedMessage ?: "I/O error"}")
            }
        }
    }

    fun exportUserManualPdf(uri: Uri) {
        viewModelScope.launch {
            try {
                val pdfBytes = withContext(Dispatchers.IO) {
                    val images = ManualPdfBuilder.loadImagesFromResources(appContext)
                    ManualPdfBuilder.buildManualPdf(images)
                }
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(pdfBytes)
                    } ?: error("Unable to open output stream")
                }
                _snackbarEvents.tryEmit("Exported TelePulse Illustrated User Manual (PDF)")
            } catch (e: Exception) {
                _snackbarEvents.tryEmit("PDF export failed: ${e.localizedMessage ?: "I/O error"}")
            }
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            logDao.clearAll()
            TelePulseWidgetProvider.requestUpdate(appContext)
            _snackbarEvents.tryEmit("Delivery logs cleared")
        }
    }

    // --- Draft Builders ---

    fun draftFromTemplate(template: MessageTemplateEntity): ScheduleDraft = ScheduleDraft(
        title = template.name,
        message = template.body,
        parseMode = TelegramParseMode.fromName(template.parseMode),
        intervalValue = 1L,
        intervalUnit = IntervalUnit.DAYS,
        startHour = 9,
        startMinute = 20,
        activeDays = IsoWeekday.WEEKDAYS,
        isEnabled = true
    )

    fun draftReportCollector(): ScheduleDraft = ScheduleDraft(
        title = "Daily EOD Report Collector",
        message = "EOD Check-In ({{day}}, {{date}}): Please reply to this message with your completed tasks, blockers, and tomorrow's plan.",
        scheduleType = ScheduleType.REPORT_COLLECTOR,
        intervalValue = 1L,
        intervalUnit = IntervalUnit.DAYS,
        startHour = 17,
        startMinute = 0,
        activeDays = IsoWeekday.WEEKDAYS,
        autoNudgeEnabled = true,
        nudgeDelayMinutes = 60,
        isEnabled = true
    )

    fun draftFromPollPreset(preset: PollPreset): ScheduleDraft = ScheduleDraft(
        title = preset.title,
        message = preset.question,
        scheduleType = ScheduleType.POLL,
        pollOptions = preset.options,
        pollIsAnonymous = false,
        pollAllowsMultipleAnswers = false,
        intervalValue = 1L,
        intervalUnit = IntervalUnit.DAYS,
        startHour = 9,
        startMinute = 0,
        activeDays = IsoWeekday.WEEKDAYS,
        isEnabled = true
    )

    fun draftFromEntity(entity: ReminderScheduleEntity): ScheduleDraft = ScheduleDraft(
        id = entity.id,
        title = entity.title,
        message = entity.message,
        scheduleType = entity.scheduleTypeEnum(),
        chatIdOverride = entity.chatIdOverride,
        groupId = entity.groupId,
        messageThreadId = entity.messageThreadId,
        intervalValue = entity.intervalValue,
        intervalUnit = entity.intervalUnitEnum(),
        startHour = entity.startHour,
        startMinute = entity.startMinute,
        activeDays = entity.activeDaysSet(),
        parseMode = TelegramParseMode.fromName(entity.parseMode),
        silentNotification = entity.silentNotification,
        autoPin = entity.autoPin,
        deletePreviousMessage = entity.deletePreviousMessage,
        autoNudgeEnabled = entity.autoNudgeEnabled,
        nudgeDelayMinutes = entity.nudgeDelayMinutes,
        nudgeMessage = entity.nudgeMessage,
        managerSummaryChatId = entity.managerSummaryChatId,
        pollOptions = entity.pollOptionsList().ifEmpty { listOf("In Office", "Work From Home", "On Leave") },
        pollIsAnonymous = entity.pollIsAnonymous,
        pollAllowsMultipleAnswers = entity.pollAllowsMultipleAnswers,
        actionButtons = entity.actionButtonsList(),
        extraRecipientIds = entity.extraRecipientIdsSet(),
        isEnabled = entity.isEnabled
    )

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return TelePulseViewModel(container) as T
        }
    }
}
