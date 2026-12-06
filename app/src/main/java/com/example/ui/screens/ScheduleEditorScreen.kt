package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AssignmentTurnedIn
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Poll
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.MessageTemplateEntity
import com.example.data.local.TelegramGroupEntity
import com.example.data.model.IntervalUnit
import com.example.data.model.IsoWeekday
import com.example.data.model.OfficePollPresets
import com.example.data.model.ScheduleType
import com.example.data.model.ScheduleUtils
import com.example.data.model.TelegramParseMode
import com.example.ui.ScheduleDraft
import com.example.ui.theme.MonoFontFamily

private data class QuickIntervalOption(
    val label: String,
    val value: Long,
    val unit: IntervalUnit
)

private val QuickIntervals = listOf(
    QuickIntervalOption("15 min", 15L, IntervalUnit.MINUTES),
    QuickIntervalOption("30 min", 30L, IntervalUnit.MINUTES),
    QuickIntervalOption("1 hr", 1L, IntervalUnit.HOURS),
    QuickIntervalOption("2 hrs", 2L, IntervalUnit.HOURS),
    QuickIntervalOption("6 hrs", 6L, IntervalUnit.HOURS),
    QuickIntervalOption("Daily", 1L, IntervalUnit.DAYS),
    QuickIntervalOption("Weekly", 7L, IntervalUnit.DAYS)
)

private val MessagePlaceholders = listOf("{{date}}", "{{time}}", "{{day}}")
private val ActionButtonPresets = listOf("Mark Done", "Acknowledged", "Need 15m", "In Progress", "Need Help")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScheduleEditorScreen(
    initialDraft: ScheduleDraft,
    defaultChatId: String,
    savedGroups: List<TelegramGroupEntity>,
    savedTemplates: List<MessageTemplateEntity>,
    onDismiss: () -> Unit,
    onSave: (ScheduleDraft) -> Unit,
    onSaveAsTemplate: (String, String, TelegramParseMode) -> Unit
) {
    BackHandler(onBack = onDismiss)

    var title by rememberSaveable { mutableStateOf(initialDraft.title) }
    var message by rememberSaveable { mutableStateOf(initialDraft.message) }
    var scheduleType by rememberSaveable { mutableStateOf(initialDraft.scheduleType) }
    var chatIdOverride by rememberSaveable { mutableStateOf(initialDraft.chatIdOverride) }
    var selectedGroupId by rememberSaveable { mutableStateOf(initialDraft.groupId) }
    var topicIdText by rememberSaveable { mutableStateOf(initialDraft.messageThreadId?.toString().orEmpty()) }
    var intervalValueText by rememberSaveable { mutableStateOf(initialDraft.intervalValue.toString()) }
    var intervalUnit by rememberSaveable { mutableStateOf(initialDraft.intervalUnit) }
    var startHour by rememberSaveable { mutableIntStateOf(initialDraft.startHour) }
    var startMinute by rememberSaveable { mutableIntStateOf(initialDraft.startMinute) }
    var activeDays by remember { mutableStateOf(initialDraft.activeDays) }
    var parseMode by rememberSaveable { mutableStateOf(initialDraft.parseMode) }
    var silentNotification by rememberSaveable { mutableStateOf(initialDraft.silentNotification) }
    var autoPin by rememberSaveable { mutableStateOf(initialDraft.autoPin) }
    var deletePreviousMessage by rememberSaveable { mutableStateOf(initialDraft.deletePreviousMessage) }
    var autoNudgeEnabled by rememberSaveable { mutableStateOf(initialDraft.autoNudgeEnabled) }
    var nudgeDelayMinutes by rememberSaveable { mutableIntStateOf(initialDraft.nudgeDelayMinutes) }
    var nudgeMessage by rememberSaveable { mutableStateOf(initialDraft.nudgeMessage) }
    var managerSummaryChatId by rememberSaveable { mutableStateOf(initialDraft.managerSummaryChatId) }
    val pollOptions = remember {
        mutableStateListOf<String>().apply {
            val seed = initialDraft.pollOptions.ifEmpty { listOf("In Office", "Work From Home", "On Leave") }
            addAll(seed)
            while (size < 2) add("")
        }
    }
    var pollIsAnonymous by rememberSaveable { mutableStateOf(initialDraft.pollIsAnonymous) }
    var pollAllowsMultipleAnswers by rememberSaveable { mutableStateOf(initialDraft.pollAllowsMultipleAnswers) }
    val actionButtons = remember {
        mutableStateListOf<String>().apply { addAll(initialDraft.actionButtons) }
    }
    var customActionButtonText by rememberSaveable { mutableStateOf("") }
    var extraRecipientIds by remember { mutableStateOf(initialDraft.extraRecipientIds) }
    var isEnabled by rememberSaveable { mutableStateOf(initialDraft.isEnabled) }
    var showTimePicker by remember { mutableStateOf(false) }

    val parsedInterval = intervalValueText.toLongOrNull() ?: 0L
    val totalMinutes = if (parsedInterval > 0L) intervalUnit.toTotalMinutes(parsedInterval) else 0L
    val intervalValid = totalMinutes >= ScheduleUtils.MIN_WORKMANAGER_MINUTES
    val chatOverrideValid = chatIdOverride.isBlank() || ScheduleUtils.isValidChatIdFormat(chatIdOverride)
    val summaryChatValid = managerSummaryChatId.isBlank() || ScheduleUtils.isValidChatIdFormat(managerSummaryChatId)
    val validPollOptionsCount = pollOptions.count { it.isNotBlank() }
    val pollOptionsValid = scheduleType != ScheduleType.POLL || validPollOptionsCount in 2..10
    val selectedRecipient = savedGroups.firstOrNull { it.id == selectedGroupId }
    val isTargetingIndividual = selectedRecipient?.targetType == "INDIVIDUAL" ||
        (chatIdOverride.trim().isNotEmpty() && chatIdOverride.trim().all { it.isDigit() })
    val canSave = title.isNotBlank() &&
        message.isNotBlank() &&
        intervalValid &&
        chatOverrideValid &&
        summaryChatValid &&
        pollOptionsValid &&
        activeDays.isNotEmpty()

    fun submit() {
        if (!canSave) return
        val cleanedPollOptions = pollOptions.map { it.trim() }.filter { it.isNotEmpty() }.take(10)
        onSave(
            ScheduleDraft(
                id = initialDraft.id,
                title = title.trim(),
                message = message.trim(),
                scheduleType = scheduleType,
                chatIdOverride = chatIdOverride.trim(),
                groupId = selectedGroupId,
                messageThreadId = if (isTargetingIndividual) null else topicIdText.toIntOrNull(),
                intervalValue = parsedInterval,
                intervalUnit = intervalUnit,
                startHour = startHour,
                startMinute = startMinute,
                activeDays = activeDays,
                parseMode = if (scheduleType == ScheduleType.POLL) TelegramParseMode.NONE else parseMode,
                silentNotification = silentNotification,
                autoPin = if (isTargetingIndividual) false else autoPin,
                deletePreviousMessage = deletePreviousMessage,
                autoNudgeEnabled = autoNudgeEnabled,
                nudgeDelayMinutes = nudgeDelayMinutes.coerceAtLeast(15),
                nudgeMessage = nudgeMessage.trim().ifBlank {
                    "Friendly reminder: Please reply with your update for {{schedule}} when you have a moment!"
                },
                managerSummaryChatId = managerSummaryChatId.trim(),
                pollOptions = cleanedPollOptions.ifEmpty { listOf("In Office", "Work From Home", "On Leave") },
                pollIsAnonymous = pollIsAnonymous,
                pollAllowsMultipleAnswers = pollAllowsMultipleAnswers,
                actionButtons = if (scheduleType == ScheduleType.POLL) emptyList() else actionButtons.toList(),
                extraRecipientIds = extraRecipientIds.filter { it != selectedGroupId }.toSet(),
                isEnabled = isEnabled
            )
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (initialDraft.id == null) {
                            stringResource(R.string.editor_create_title)
                        } else {
                            stringResource(R.string.editor_edit_title)
                        }
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("editor_close_button")
                    ) {
                        Icon(imageVector = Icons.Filled.Close, contentDescription = "Close editor")
                    }
                },
                actions = {
                    TextButton(
                        onClick = ::submit,
                        enabled = canSave,
                        modifier = Modifier.testTag("editor_top_save_button")
                    ) {
                        Text("Save")
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Button(
                        onClick = ::submit,
                        enabled = canSave,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("save_schedule_button")
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.save_and_schedule))
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 0. Schedule Type Selector (Reminder / Report Collector / Check-In Poll)
            item(key = "schedule_type_selector") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Automation Mode",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val types = listOf(
                            ScheduleType.REMINDER to "Reminder",
                            ScheduleType.REPORT_COLLECTOR to "Report",
                            ScheduleType.POLL to "Poll"
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            types.forEachIndexed { idx, (type, shortLabel) ->
                                SegmentedButton(
                                    selected = scheduleType == type,
                                    onClick = { scheduleType = type },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = types.size),
                                    modifier = Modifier.testTag("editor_type_${type.name}")
                                ) {
                                    Text(shortLabel, maxLines = 1)
                                }
                            }
                        }
                        Text(
                            text = when (scheduleType) {
                                ScheduleType.REMINDER -> "Sends a recurring office reminder message to your group, topic, or individual user ID."
                                ScheduleType.REPORT_COLLECTOR -> "Sends a status prompt, collects team replies via getUpdates, and optionally nudges missing team members after a cutoff."
                                ScheduleType.POLL -> "Posts an interactive Telegram native check-in poll (sendPoll) and tracks participation votes."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 0b. Poll Presets Picker (when Poll mode selected)
            if (scheduleType == ScheduleType.POLL) {
                item(key = "poll_presets_picker") {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Poll,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Office Check-In Poll Presets",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(OfficePollPresets.defaults, key = { it.title }) { preset ->
                                    AssistChip(
                                        onClick = {
                                            title = preset.title
                                            message = preset.question
                                            pollOptions.clear()
                                            pollOptions.addAll(preset.options)
                                        },
                                        label = { Text(preset.title) },
                                        modifier = Modifier.testTag("editor_poll_preset_${preset.title}")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 1. Saved Room Message Template Picker
            if (scheduleType != ScheduleType.POLL && savedTemplates.isNotEmpty()) {
                item(key = "template_picker") {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Select Saved Message Template",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(savedTemplates, key = { it.id }) { tpl ->
                                    AssistChip(
                                        onClick = {
                                            if (title.isBlank()) title = tpl.name
                                            message = tpl.body
                                            parseMode = TelegramParseMode.fromName(tpl.parseMode)
                                        },
                                        label = { Text(tpl.name) },
                                        modifier = Modifier.testTag("editor_load_template_${tpl.id}")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Message Content Section
            item(key = "message_section") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text(stringResource(R.string.field_schedule_title)) },
                            placeholder = { Text(stringResource(R.string.field_schedule_title_hint)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("schedule_title_input")
                        )

                        OutlinedTextField(
                            value = message,
                            onValueChange = { message = it },
                            label = {
                                Text(
                                    text = when (scheduleType) {
                                        ScheduleType.POLL -> "Poll Question"
                                        ScheduleType.REPORT_COLLECTOR -> "Report Prompt Message"
                                        ScheduleType.REMINDER -> stringResource(R.string.field_message_body)
                                    }
                                )
                            },
                            placeholder = {
                                Text(
                                    text = when (scheduleType) {
                                        ScheduleType.POLL -> "Good morning! Where are you working from today ({{date}})?"
                                        ScheduleType.REPORT_COLLECTOR -> "EOD Check-In ({{date}}): Please reply with your tasks and blockers."
                                        ScheduleType.REMINDER -> stringResource(R.string.field_message_hint)
                                    }
                                )
                            },
                            minLines = if (scheduleType == ScheduleType.POLL) 2 else 3,
                            maxLines = 6,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("schedule_message_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LazyRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(MessagePlaceholders) { placeholder ->
                                    AssistChip(
                                        onClick = {
                                            val sep = if (message.isNotEmpty() && !message.endsWith(" ")) " " else ""
                                            message = "$message$sep$placeholder"
                                        },
                                        label = { Text(placeholder, fontFamily = MonoFontFamily) }
                                    )
                                }
                            }

                            if (scheduleType != ScheduleType.POLL) {
                                TextButton(
                                    onClick = {
                                        if (title.isNotBlank() && message.isNotBlank()) {
                                            onSaveAsTemplate(title.trim(), message.trim(), parseMode)
                                        }
                                    },
                                    enabled = title.isNotBlank() && message.isNotBlank(),
                                    modifier = Modifier.testTag("save_as_template_button")
                                ) {
                                    Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Save Template")
                                }
                            }
                        }
                    }
                }
            }

            // 2b. Poll Options Builder (when Poll mode selected)
            if (scheduleType == ScheduleType.POLL) {
                item(key = "poll_options_section") {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Filled.Poll, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = "Poll Options (2–10)",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = "$validPollOptionsCount active",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (pollOptionsValid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                            }

                            pollOptions.forEachIndexed { index, optionText ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = optionText,
                                        onValueChange = { updated ->
                                            pollOptions[index] = updated.take(100)
                                        },
                                        label = { Text("Option ${index + 1}") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("poll_option_input_$index")
                                    )
                                    if (pollOptions.size > 2) {
                                        IconButton(
                                            onClick = { pollOptions.removeAt(index) },
                                            modifier = Modifier.testTag("poll_option_remove_$index")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.DeleteOutline,
                                                contentDescription = "Remove poll option ${index + 1}",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }

                            if (!pollOptionsValid) {
                                Text(
                                    text = "Telegram polls require at least 2 non-empty answer options.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            if (pollOptions.size < 10) {
                                OutlinedButton(
                                    onClick = { pollOptions.add("") },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("poll_add_option_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add Answer Option")
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            ToggleOptionRow(
                                icon = Icons.Filled.Person,
                                title = "Anonymous Voting",
                                description = "Hide voter identities in Telegram (turn off for named attendance tracking)",
                                checked = pollIsAnonymous,
                                onCheckedChange = { pollIsAnonymous = it },
                                testTagName = "poll_anonymous_switch"
                            )

                            ToggleOptionRow(
                                icon = Icons.Filled.AssignmentTurnedIn,
                                title = "Allow Multiple Answers",
                                description = "Let team members select more than one option",
                                checked = pollAllowsMultipleAnswers,
                                onCheckedChange = { pollAllowsMultipleAnswers = it },
                                testTagName = "poll_multi_answer_switch"
                            )
                        }
                    }
                }
            }

            // 2c. Report Collector Auto-Nudge & Manager Summary Settings
            if (scheduleType == ScheduleType.REPORT_COLLECTOR) {
                item(key = "report_collector_section") {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = "Cutoff Follow-Up & Manager Summary",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            ToggleOptionRow(
                                icon = Icons.Filled.NotificationsActive,
                                title = "Auto-Nudge Missing Team Members",
                                description = "After the cutoff window, check replies and privately DM only Roster members who haven't submitted",
                                checked = autoNudgeEnabled,
                                onCheckedChange = { autoNudgeEnabled = it },
                                testTagName = "auto_nudge_switch"
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Cutoff Delay After Prompt",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val cutoffChoices = listOf(30 to "30 min", 60 to "1 hr", 120 to "2 hrs", 180 to "3 hrs")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    cutoffChoices.forEach { (mins, label) ->
                                        FilterChip(
                                            selected = nudgeDelayMinutes == mins,
                                            onClick = { nudgeDelayMinutes = mins },
                                            label = { Text(label) },
                                            modifier = Modifier.testTag("nudge_delay_$mins")
                                        )
                                    }
                                }
                            }

                            if (autoNudgeEnabled) {
                                OutlinedTextField(
                                    value = nudgeMessage,
                                    onValueChange = { nudgeMessage = it },
                                    label = { Text("Private Follow-Up Nudge Message") },
                                    supportingText = { Text("Supports {{name}} and {{schedule}} placeholders.") },
                                    minLines = 2,
                                    maxLines = 4,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("nudge_message_input")
                                )
                            }

                            OutlinedTextField(
                                value = managerSummaryChatId,
                                onValueChange = { managerSummaryChatId = it },
                                label = { Text("Auto-Send Manager Summary Chat ID (Optional)") },
                                placeholder = { Text("Individual Manager User ID or Group ID") },
                                leadingIcon = { Icon(Icons.Filled.Summarize, contentDescription = null) },
                                singleLine = true,
                                isError = !summaryChatValid,
                                supportingText = {
                                    Text(
                                        text = if (!summaryChatValid) {
                                            "Enter a valid numeric Telegram ID or @username"
                                        } else {
                                            "When set, TelePulse automatically compiles & sends all collected replies here at cutoff."
                                        }
                                    )
                                },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("manager_summary_chat_input")
                            )
                        }
                    }
                }
            }

            // 3. Target Destination (Groups, Forum Topics, & Individual Telegram ID)
            item(key = "destination_section") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (isTargetingIndividual) Icons.Filled.Person else Icons.Filled.Forum,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Recipient (Group, Topic, or Individual ID)",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        if (savedGroups.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item {
                                    FilterChip(
                                        selected = selectedGroupId == null && chatIdOverride.isBlank(),
                                        onClick = {
                                            selectedGroupId = null
                                            chatIdOverride = ""
                                            topicIdText = ""
                                        },
                                        label = { Text("Default Chat") }
                                    )
                                }
                                items(savedGroups, key = { it.id }) { recipient ->
                                    val isIndiv = recipient.targetType == "INDIVIDUAL"
                                    FilterChip(
                                        selected = selectedGroupId == recipient.id,
                                        onClick = {
                                            selectedGroupId = recipient.id
                                            chatIdOverride = recipient.chatId
                                            topicIdText = if (isIndiv) "" else recipient.topicId?.toString().orEmpty()
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (isIndiv) Icons.Filled.Person else Icons.Filled.Forum,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        label = {
                                            val suffix = if (!isIndiv && recipient.topicId != null) " #${recipient.topicId}" else ""
                                            Text("${recipient.name}$suffix")
                                        },
                                        modifier = Modifier.testTag("pick_recipient_${recipient.id}")
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = chatIdOverride,
                            onValueChange = {
                                chatIdOverride = it
                                selectedGroupId = null
                            },
                            label = { Text("Group Chat ID or Individual User ID") },
                            placeholder = {
                                Text(
                                    text = defaultChatId.ifBlank { "-1001234567890 or 548291034" },
                                    fontFamily = MonoFontFamily
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isTargetingIndividual) Icons.Filled.Person else Icons.Filled.Forum,
                                    contentDescription = null
                                )
                            },
                            singleLine = true,
                            isError = !chatOverrideValid,
                            supportingText = {
                                Text(
                                    text = when {
                                        !chatOverrideValid -> "Use a Group ID (-100...), Individual User ID (digits), or @username"
                                        isTargetingIndividual -> "Individual Telegram User ID detected (Direct Message)."
                                        defaultChatId.isNotBlank() && chatIdOverride.isBlank() -> "Blank uses Default Chat ID: $defaultChatId"
                                        else -> "Supports Group IDs (-100...), Individual User IDs (e.g. 548291034), or @username"
                                    }
                                )
                            },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("schedule_chat_override_input")
                        )

                        if (!isTargetingIndividual) {
                            OutlinedTextField(
                                value = topicIdText,
                                onValueChange = { raw ->
                                    if (raw.all { it.isDigit() } && raw.length <= 10) topicIdText = raw
                                },
                                label = { Text("Forum Topic ID (message_thread_id, optional)") },
                                placeholder = { Text("e.g., 42 for a specific supergroup topic") },
                                leadingIcon = { Icon(Icons.Filled.Tag, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("schedule_topic_id_input")
                            )
                        }

                        // Multi-Group & Multi-User Broadcast Fan-Out
                        val extraCandidates = savedGroups.filter { it.id != selectedGroupId }
                        if (extraCandidates.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Also Broadcast To (Multi-Target)",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    val selectedExtraCount = extraRecipientIds.count { id -> extraCandidates.any { it.id == id } }
                                    if (selectedExtraCount > 0) {
                                        Text(
                                            text = "+$selectedExtraCount target(s)",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                Text(
                                    text = "Deliver this recurring schedule simultaneously to additional saved groups or individual user IDs.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    extraCandidates.forEach { target ->
                                        val checked = target.id in extraRecipientIds
                                        val isIndiv = target.targetType == "INDIVIDUAL"
                                        FilterChip(
                                            selected = checked,
                                            onClick = {
                                                extraRecipientIds = if (checked) {
                                                    extraRecipientIds - target.id
                                                } else {
                                                    extraRecipientIds + target.id
                                                }
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (isIndiv) Icons.Filled.Person else Icons.Filled.Forum,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            label = { Text(target.name) },
                                            modifier = Modifier.testTag("extra_recipient_chip_${target.id}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3b. Interactive Acknowledge / "Done" Buttons (for Reminders & Report Collectors)
            if (scheduleType != ScheduleType.POLL) {
                item(key = "action_buttons_section") {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.TouchApp, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column {
                                        Text(
                                            text = "Interactive Acknowledge / Done Buttons",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Attach clickable Telegram buttons and track who clicked them in Reports -> Acks.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (actionButtons.isNotEmpty()) {
                                    Text(
                                        text = "${actionButtons.size}/6",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ActionButtonPresets.forEach { preset ->
                                    val selected = preset in actionButtons
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            if (selected) actionButtons.remove(preset)
                                            else if (actionButtons.size < 6) actionButtons.add(preset)
                                        },
                                        label = { Text(preset) },
                                        modifier = Modifier.testTag("action_button_preset_$preset")
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = customActionButtonText,
                                    onValueChange = { customActionButtonText = it.take(44) },
                                    label = { Text("Custom button label") },
                                    placeholder = { Text("e.g., Reviewed, Escalate") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("custom_action_button_input")
                                )
                                OutlinedButton(
                                    onClick = {
                                        val clean = customActionButtonText.trim().replace(":", " ")
                                        if (clean.isNotEmpty() && actionButtons.size < 6 && clean !in actionButtons) {
                                            actionButtons.add(clean)
                                            customActionButtonText = ""
                                        }
                                    },
                                    enabled = customActionButtonText.isNotBlank() && actionButtons.size < 6,
                                    modifier = Modifier
                                        .height(52.dp)
                                        .testTag("add_custom_action_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = "Add custom button")
                                }
                            }

                            if (actionButtons.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    actionButtons.forEach { lbl ->
                                        InputChip(
                                            selected = true,
                                            onClick = { actionButtons.remove(lbl) },
                                            label = { Text(lbl) },
                                            trailingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.Close,
                                                    contentDescription = "Remove button $lbl",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Custom Recurring Interval & Day-of-Week Schedule
            item(key = "interval_section") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Repeat, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = stringResource(R.string.section_interval),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(QuickIntervals) { option ->
                                val selected = parsedInterval == option.value && intervalUnit == option.unit
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        intervalValueText = option.value.toString()
                                        intervalUnit = option.unit
                                    },
                                    label = { Text(option.label) },
                                    modifier = Modifier.testTag("quick_interval_${option.label}")
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            OutlinedTextField(
                                value = intervalValueText,
                                onValueChange = { raw ->
                                    if (raw.all { it.isDigit() } && raw.length <= 4) intervalValueText = raw
                                },
                                label = { Text("Every") },
                                singleLine = true,
                                isError = !intervalValid,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                                modifier = Modifier
                                    .width(104.dp)
                                    .testTag("custom_interval_value_input")
                            )

                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                IntervalUnit.entries.forEach { unit ->
                                    FilterChip(
                                        selected = intervalUnit == unit,
                                        onClick = { intervalUnit = unit },
                                        label = { Text(unit.shortLabel) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("interval_unit_${unit.name}")
                                    )
                                }
                            }
                        }

                        Text(
                            text = if (!intervalValid) {
                                "Interval must be at least 15 minutes (Android WorkManager periodic minimum)."
                            } else {
                                stringResource(R.string.interval_min_note)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (!intervalValid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        // Custom Day-of-Week Selector
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CalendarMonth,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Active Days of Week",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                }
                                Text(
                                    text = IsoWeekday.formatSummary(activeDays),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                IsoWeekday.entries.forEach { day ->
                                    val isSelected = day.isoNumber in activeDays
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        },
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                val updated = if (isSelected) {
                                                    if (activeDays.size > 1) activeDays - day.isoNumber else activeDays
                                                } else {
                                                    activeDays + day.isoNumber
                                                }
                                                activeDays = updated
                                            }
                                            .testTag("weekday_toggle_${day.shortName}")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = day.shortLetter,
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AssistChip(
                                    onClick = { activeDays = IsoWeekday.WEEKDAYS },
                                    label = { Text("Mon–Fri") }
                                )
                                AssistChip(
                                    onClick = { activeDays = IsoWeekday.MWF },
                                    label = { Text("M / W / F") }
                                )
                                AssistChip(
                                    onClick = { activeDays = IsoWeekday.ALL_DAYS },
                                    label = { Text("Every Day") }
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        // Clock Anchor Picker
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showTimePicker = true }
                                .testTag("clock_anchor_picker_row")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Filled.AccessTime, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column {
                                        Text(
                                            text = stringResource(R.string.field_start_time),
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = "Company holidays in Library are skipped automatically",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    text = ScheduleUtils.formatClockTime(startHour, startMinute),
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            // 5. Auto-Pin, Auto-Cleanup & Delivery Options
            item(key = "delivery_options") {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (scheduleType != ScheduleType.POLL) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Telegram Message Parse Mode",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TelegramParseMode.entries.forEach { mode ->
                                        FilterChip(
                                            selected = parseMode == mode,
                                            onClick = { parseMode = mode },
                                            label = { Text(mode.label) },
                                            modifier = Modifier.testTag("parse_mode_${mode.name}")
                                        )
                                    }
                                }
                            }
                        }

                        if (!isTargetingIndividual) {
                            ToggleOptionRow(
                                icon = Icons.Filled.PushPin,
                                title = "Auto-Pin Latest Announcement",
                                description = "Calls pinChatMessage on the latest reminder (requires bot admin pin right)",
                                checked = autoPin,
                                onCheckedChange = { autoPin = it },
                                testTagName = "auto_pin_switch"
                            )
                        }

                        ToggleOptionRow(
                            icon = Icons.Filled.AutoDelete,
                            title = "Auto-Delete Previous Reminder",
                            description = "Calls deleteMessage on the prior interval's message to keep chat clutter-free",
                            checked = deletePreviousMessage,
                            onCheckedChange = { deletePreviousMessage = it },
                            testTagName = "auto_delete_prev_switch"
                        )

                        ToggleOptionRow(
                            icon = Icons.Filled.NotificationsOff,
                            title = stringResource(R.string.silent_mode_title),
                            description = stringResource(R.string.silent_mode_desc),
                            checked = silentNotification,
                            onCheckedChange = { silentNotification = it },
                            testTagName = "silent_mode_switch"
                        )
                    }
                }
            }
        }
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = startHour,
            initialMinute = startMinute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text(stringResource(R.string.field_start_time)) },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        startHour = timePickerState.hour
                        startMinute = timePickerState.minute
                        showTimePicker = false
                    },
                    modifier = Modifier.testTag("confirm_time_picker_button")
                ) {
                    Text("Set Time")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ToggleOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTagName: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTagName)
        )
    }
}
