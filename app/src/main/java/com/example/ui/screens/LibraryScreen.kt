package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.HolidayDateEntity
import com.example.data.local.MessageTemplateEntity
import com.example.data.local.TelegramGroupEntity
import com.example.data.model.ScheduleUtils
import com.example.data.model.TelegramParseMode
import com.example.ui.TelePulseUiState
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.MonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    uiState: TelePulseUiState,
    onSaveRecipient: (Long?, String, String, String, Int?, String) -> Unit,
    onDeleteRecipient: (TelegramGroupEntity) -> Unit,
    onSaveTemplate: (Long?, String, String, String, TelegramParseMode) -> Unit,
    onDeleteTemplate: (MessageTemplateEntity) -> Unit,
    onUseTemplateInSchedule: (MessageTemplateEntity) -> Unit,
    onAddHoliday: (String, String) -> Unit,
    onDeleteHoliday: (HolidayDateEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSection by rememberSaveable { mutableIntStateOf(0) }
    var editingRecipient by remember { mutableStateOf<TelegramGroupEntity?>(null) }
    var showRecipientDialog by remember { mutableStateOf(false) }

    var editingTemplate by remember { mutableStateOf<MessageTemplateEntity?>(null) }
    var showTemplateDialog by remember { mutableStateOf(false) }

    var showHolidayDialog by remember { mutableStateOf(false) }

    val sectionLabels = listOf(
        "Recipients (${uiState.groups.size})",
        "Templates (${uiState.templates.size})",
        "Holidays (${uiState.holidays.size})"
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "library_header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.library_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = stringResource(R.string.library_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item(key = "library_segment") {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                sectionLabels.forEachIndexed { index, label ->
                    SegmentedButton(
                        selected = selectedSection == index,
                        onClick = { selectedSection = index },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = sectionLabels.size
                        ),
                        modifier = Modifier.testTag("library_tab_$index")
                    ) {
                        Text(
                            text = label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        when (selectedSection) {
            // SECTION 0: Multi-Group, Forum Topic & Individual Telegram ID Directory
            0 -> {
                item(key = "add_recipient_btn") {
                    Button(
                        onClick = {
                            editingRecipient = null
                            showRecipientDialog = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("add_recipient_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Add Group, Topic, or Individual ID")
                    }
                }

                if (uiState.groups.isEmpty()) {
                    item(key = "empty_recipients") {
                        LibraryEmptyCard(
                            icon = Icons.Filled.Forum,
                            title = "No Saved Recipients Yet",
                            body = "Save named office groups (like Engineering, HR, Ops) with optional Forum Topic IDs, or individual Telegram User IDs for direct reminders."
                        )
                    }
                } else {
                    items(uiState.groups, key = { "grp_${it.id}" }) { recipient ->
                        RecipientDirectoryCard(
                            recipient = recipient,
                            onEdit = {
                                editingRecipient = recipient
                                showRecipientDialog = true
                            },
                            onDelete = { onDeleteRecipient(recipient) }
                        )
                    }
                }
            }

            // SECTION 1: Room-Saved Message Templates
            1 -> {
                item(key = "add_template_btn") {
                    Button(
                        onClick = {
                            editingTemplate = null
                            showTemplateDialog = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("add_template_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Create Message Template")
                    }
                }

                if (uiState.templates.isEmpty()) {
                    item(key = "empty_templates") {
                        LibraryEmptyCard(
                            icon = Icons.Filled.Description,
                            title = "No Saved Message Templates",
                            body = "Save reusable office announcements like Standup Reminder or Weekly Report in Room and pick them inside any schedule."
                        )
                    }
                } else {
                    items(uiState.templates, key = { "tpl_${it.id}" }) { template ->
                        SavedTemplateCard(
                            template = template,
                            onUse = { onUseTemplateInSchedule(template) },
                            onEdit = {
                                editingTemplate = template
                                showTemplateDialog = true
                            },
                            onDelete = { onDeleteTemplate(template) }
                        )
                    }
                }
            }

            // SECTION 2: Company Holiday Skip Calendar
            2 -> {
                item(key = "add_holiday_btn") {
                    Button(
                        onClick = { showHolidayDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("add_holiday_button")
                    ) {
                        Icon(Icons.Filled.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Add Company Holiday Date")
                    }
                }

                if (uiState.holidays.isEmpty()) {
                    item(key = "empty_holidays") {
                        LibraryEmptyCard(
                            icon = Icons.Filled.EventBusy,
                            title = "No Company Holidays Defined",
                            body = "Add public holidays or company days off so WorkManager automatically skips automated office reminders on those dates."
                        )
                    }
                } else {
                    items(uiState.holidays, key = { "hol_${it.id}" }) { holiday ->
                        HolidayCard(
                            holiday = holiday,
                            onDelete = { onDeleteHoliday(holiday) }
                        )
                    }
                }
            }
        }
    }

    if (showRecipientDialog) {
        RecipientEditorDialog(
            initial = editingRecipient,
            onDismiss = { showRecipientDialog = false },
            onSave = { name, chatId, targetType, topicId, topicName ->
                onSaveRecipient(editingRecipient?.id, name, chatId, targetType, topicId, topicName)
                showRecipientDialog = false
            }
        )
    }

    if (showTemplateDialog) {
        TemplateEditorDialog(
            initial = editingTemplate,
            onDismiss = { showTemplateDialog = false },
            onSave = { name, category, body, parseMode ->
                onSaveTemplate(editingTemplate?.id, name, category, body, parseMode)
                showTemplateDialog = false
            }
        )
    }

    if (showHolidayDialog) {
        AddHolidayDialog(
            onDismiss = { showHolidayDialog = false },
            onAdd = { dateIso, label ->
                onAddHoliday(dateIso, label)
                showHolidayDialog = false
            }
        )
    }
}

@Composable
private fun LibraryEmptyCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RecipientDirectoryCard(
    recipient: TelegramGroupEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val isIndividual = recipient.targetType == "INDIVIDUAL"
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("recipient_card_${recipient.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Icon(
                    imageVector = if (isIndividual) Icons.Filled.Person else Icons.Filled.Forum,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = recipient.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = if (isIndividual) "INDIVIDUAL" else "GROUP",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = recipient.chatId,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.primary
                )
                if (!isIndividual && recipient.topicId != null && recipient.topicId > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tag,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        val topicSuffix = if (recipient.topicName.isNotBlank()) " (${recipient.topicName})" else ""
                        Text(
                            text = "Topic #${recipient.topicId}$topicSuffix",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Filled.Edit, contentDescription = "Edit recipient")
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.DeleteOutline,
                    contentDescription = "Delete recipient",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun SavedTemplateCard(
    template: MessageTemplateEntity,
    onUse: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("template_card_${template.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = template.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${template.category} • ${TelegramParseMode.fromName(template.parseMode).label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Row {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Filled.Edit, contentDescription = "Edit template")
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Filled.DeleteOutline,
                            contentDescription = "Delete template",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            Text(
                text = template.body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            FilledTonalButton(
                onClick = onUse,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("use_template_${template.id}")
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Schedule with Template")
            }
        }
    }
}

@Composable
private fun HolidayCard(
    holiday: HolidayDateEntity,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("holiday_card_${holiday.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CautionAmber.copy(alpha = 0.16f)
            ) {
                Icon(
                    imageVector = Icons.Filled.EventBusy,
                    contentDescription = null,
                    tint = CautionAmber,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = holiday.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${ScheduleUtils.formatIsoDatePretty(holiday.dateIso)} (${holiday.dateIso})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.DeleteOutline,
                    contentDescription = "Remove holiday",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun RecipientEditorDialog(
    initial: TelegramGroupEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Int?, String) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var chatId by remember { mutableStateOf(initial?.chatId.orEmpty()) }
    var targetType by remember { mutableStateOf(initial?.targetType ?: "GROUP") }
    var topicIdText by remember { mutableStateOf(initial?.topicId?.toString().orEmpty()) }
    var topicName by remember { mutableStateOf(initial?.topicName.orEmpty()) }

    val chatValid = chatId.isNotBlank() && ScheduleUtils.isValidChatIdFormat(chatId)
    val canSave = name.isNotBlank() && chatValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (initial == null) "Add Telegram Recipient" else "Edit Recipient")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = targetType == "GROUP",
                        onClick = { targetType = "GROUP" },
                        label = { Text("Group / Topic") },
                        leadingIcon = { Icon(Icons.Filled.Forum, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("recipient_type_group")
                    )
                    FilterChip(
                        selected = targetType == "INDIVIDUAL",
                        onClick = { targetType = "INDIVIDUAL" },
                        label = { Text("Individual ID") },
                        leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("recipient_type_individual")
                    )
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(if (targetType == "INDIVIDUAL") "Person Name" else "Group Label") },
                    placeholder = { Text(if (targetType == "INDIVIDUAL") "e.g., Alex (Manager)" else "e.g., Engineering") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("recipient_name_input")
                )

                OutlinedTextField(
                    value = chatId,
                    onValueChange = { chatId = it },
                    label = { Text(if (targetType == "INDIVIDUAL") "Individual Telegram User ID" else "Group Chat ID") },
                    placeholder = { Text(if (targetType == "INDIVIDUAL") "e.g., 548291034" else "e.g., -1001234567890") },
                    singleLine = true,
                    isError = chatId.isNotBlank() && !chatValid,
                    supportingText = {
                        Text(
                            if (targetType == "INDIVIDUAL") {
                                "Positive numeric User ID (recipient must send /start to your bot once)."
                            } else {
                                "Negative group ID (-100...) or @group_username."
                            }
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier.fillMaxWidth().testTag("recipient_chat_id_input")
                )

                if (targetType == "GROUP") {
                    OutlinedTextField(
                        value = topicIdText,
                        onValueChange = { raw -> if (raw.all { it.isDigit() }) topicIdText = raw },
                        label = { Text("Forum Topic ID (message_thread_id)") },
                        placeholder = { Text("Optional, e.g., 42") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                        modifier = Modifier.fillMaxWidth().testTag("recipient_topic_id_input")
                    )

                    if (topicIdText.isNotBlank()) {
                        OutlinedTextField(
                            value = topicName,
                            onValueChange = { topicName = it },
                            label = { Text("Topic Label (Optional)") },
                            placeholder = { Text("e.g., #daily-standup") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name, chatId, targetType, topicIdText.toIntOrNull(), topicName) },
                enabled = canSave,
                modifier = Modifier.testTag("save_recipient_confirm")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun TemplateEditorDialog(
    initial: MessageTemplateEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, TelegramParseMode) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var category by remember { mutableStateOf(initial?.category ?: "Office") }
    var body by remember { mutableStateOf(initial?.body.orEmpty()) }
    var parseMode by remember {
        mutableStateOf(TelegramParseMode.fromName(initial?.parseMode ?: "NONE"))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New Message Template" else "Edit Template") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Template Name") },
                    placeholder = { Text("e.g., Standup Reminder") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("template_name_input")
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category") },
                    placeholder = { Text("e.g., Daily, Weekly, HR") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Message Body") },
                    placeholder = { Text("Supports {{date}}, {{time}}, {{day}}") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth().testTag("template_body_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TelegramParseMode.entries.forEach { mode ->
                        FilterChip(
                            selected = parseMode == mode,
                            onClick = { parseMode = mode },
                            label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name, category, body, parseMode) },
                enabled = name.isNotBlank() && body.isNotBlank(),
                modifier = Modifier.testTag("save_template_confirm")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddHolidayDialog(
    onDismiss: () -> Unit,
    onAdd: (String, String) -> Unit
) {
    var selectedDateIso by remember { mutableStateOf(ScheduleUtils.toIsoDate(System.currentTimeMillis())) }
    var label by remember { mutableStateOf("") }
    var showDatePicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Company Holiday") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth().testTag("pick_holiday_date_button")
                ) {
                    Icon(Icons.Filled.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Date: ${ScheduleUtils.formatIsoDatePretty(selectedDateIso)}")
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Holiday Name") },
                    placeholder = { Text("e.g., Company Offsite / Public Holiday") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("holiday_label_input")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAdd(selectedDateIso, label) },
                modifier = Modifier.testTag("confirm_add_holiday")
            ) {
                Text("Add Holiday")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            selectedDateIso = ScheduleUtils.toIsoDate(millis)
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("Select")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}
