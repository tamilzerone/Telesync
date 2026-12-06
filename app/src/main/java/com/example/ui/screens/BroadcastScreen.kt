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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.MessageTemplateEntity
import com.example.data.local.TelegramGroupEntity
import com.example.data.model.ScheduleUtils
import com.example.data.repository.BroadcastDeliveryItem
import com.example.data.repository.BroadcastOutcome
import com.example.data.repository.BroadcastTarget
import com.example.ui.BroadcastUiState
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PulseEmerald

private val BroadcastButtonPresets = listOf(
    "Mark Done",
    "Acknowledged",
    "Need 15m",
    "In Progress",
    "Need Help"
)

private val BroadcastPlaceholders = listOf("{{date}}", "{{time}}", "{{day}}")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BroadcastScreen(
    broadcastState: BroadcastUiState,
    savedRecipients: List<TelegramGroupEntity>,
    savedTemplates: List<MessageTemplateEntity>,
    defaultChatId: String,
    onSendBroadcast: (
        title: String,
        message: String,
        targets: List<BroadcastTarget>,
        actionButtons: List<String>,
        silentNotification: Boolean,
        autoPin: Boolean
    ) -> Unit,
    onClearOutcome: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var title by rememberSaveable { mutableStateOf("Office Announcement") }
    var message by rememberSaveable { mutableStateOf("") }
    var customChatIdsText by rememberSaveable { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(savedRecipients.map { it.id }.toSet()) }
    val selectedButtons = remember { mutableStateListOf<String>() }
    var customButtonInput by rememberSaveable { mutableStateOf("") }
    var silentNotification by rememberSaveable { mutableStateOf(false) }
    var autoPin by rememberSaveable { mutableStateOf(false) }

    val customChatIds = remember(customChatIdsText) {
        customChatIdsText
            .split(",", "\n")
            .map { ScheduleUtils.sanitizeChatId(it) }
            .filter { it.isNotBlank() }
    }
    val customIdsValid = customChatIds.all { ScheduleUtils.isValidChatIdFormat(it) }

    val resolvedTargets = remember(selectedIds, savedRecipients, customChatIds) {
        val list = mutableListOf<BroadcastTarget>()
        savedRecipients
            .filter { it.id in selectedIds }
            .forEach { r ->
                list.add(
                    BroadcastTarget(
                        name = r.name,
                        chatId = r.chatId,
                        targetType = r.targetType,
                        topicId = r.topicId
                    )
                )
            }
        customChatIds
            .filter { ScheduleUtils.isValidChatIdFormat(it) }
            .forEach { cid ->
                val isIndiv = cid.all { it.isDigit() }
                list.add(
                    BroadcastTarget(
                        name = if (isIndiv) "User $cid" else "Chat $cid",
                        chatId = cid,
                        targetType = if (isIndiv) "INDIVIDUAL" else "GROUP",
                        topicId = null
                    )
                )
            }
        list.distinctBy { "${it.chatId}#${it.topicId ?: 0}" }
    }

    val canSend = !broadcastState.isSending &&
        message.isNotBlank() &&
        resolvedTargets.isNotEmpty() &&
        customIdsValid

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.broadcast_screen_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("broadcast_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "broadcast_intro") {
                    Text(
                        text = stringResource(R.string.broadcast_screen_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Live Per-Recipient Delivery Checklist (shown after sending)
                broadcastState.lastOutcome?.let { outcome ->
                    item(key = "broadcast_checklist") {
                        BroadcastChecklistCard(
                            outcome = outcome,
                            onDismiss = onClearOutcome
                        )
                    }
                }

                // 1. Multi-Group & Multi-User Target Selector
                item(key = "broadcast_targets") {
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
                                    Icon(Icons.Filled.Campaign, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = "Select Recipients",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = "${resolvedTargets.size} selected",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            if (savedRecipients.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    AssistChip(
                                        onClick = { selectedIds = savedRecipients.map { it.id }.toSet() },
                                        label = { Text("All (${savedRecipients.size})") },
                                        modifier = Modifier.testTag("broadcast_select_all")
                                    )
                                    AssistChip(
                                        onClick = {
                                            selectedIds = savedRecipients
                                                .filter { it.targetType != "INDIVIDUAL" }
                                                .map { it.id }
                                                .toSet()
                                        },
                                        label = { Text("Groups Only") },
                                        modifier = Modifier.testTag("broadcast_select_groups")
                                    )
                                    AssistChip(
                                        onClick = {
                                            selectedIds = savedRecipients
                                                .filter { it.targetType == "INDIVIDUAL" }
                                                .map { it.id }
                                                .toSet()
                                        },
                                        label = { Text("Individuals Only") },
                                        modifier = Modifier.testTag("broadcast_select_individuals")
                                    )
                                    AssistChip(
                                        onClick = { selectedIds = emptySet() },
                                        label = { Text("Clear") },
                                        modifier = Modifier.testTag("broadcast_clear_selection")
                                    )
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    savedRecipients.forEach { recipient ->
                                        val checked = recipient.id in selectedIds
                                        val isIndiv = recipient.targetType == "INDIVIDUAL"
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (checked) {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    selectedIds = if (checked) {
                                                        selectedIds - recipient.id
                                                    } else {
                                                        selectedIds + recipient.id
                                                    }
                                                }
                                                .testTag("broadcast_recipient_${recipient.id}")
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Checkbox(
                                                    checked = checked,
                                                    onCheckedChange = { isChecked ->
                                                        selectedIds = if (isChecked) {
                                                            selectedIds + recipient.id
                                                        } else {
                                                            selectedIds - recipient.id
                                                        }
                                                    }
                                                )
                                                Icon(
                                                    imageVector = if (isIndiv) Icons.Filled.Person else Icons.Filled.Forum,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = recipient.name,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    val topicSuffix = if (!isIndiv && recipient.topicId != null) " • Topic #${recipient.topicId}" else ""
                                                    Text(
                                                        text = "${recipient.chatId}$topicSuffix",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = "No saved groups or individual IDs yet. Enter comma-separated Chat IDs below or add targets in the Library tab.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            OutlinedTextField(
                                value = customChatIdsText,
                                onValueChange = { customChatIdsText = it },
                                label = { Text("Extra Custom Chat / User IDs (optional)") },
                                placeholder = {
                                    Text(
                                        text = defaultChatId.ifBlank { "-1001234567890, 548291034" },
                                        fontFamily = MonoFontFamily
                                    )
                                },
                                isError = !customIdsValid,
                                supportingText = {
                                    Text(
                                        if (!customIdsValid) "Separate valid Group IDs (-100...), User IDs, or @usernames with commas."
                                        else "Optional comma-separated extra targets included in this broadcast."
                                    )
                                },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("broadcast_custom_ids_input")
                            )
                        }
                    }
                }

                // 2. Message Composer + Templates
                item(key = "broadcast_composer") {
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
                            if (savedTemplates.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Filled.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                    Text("Load Template", style = MaterialTheme.typography.titleSmall)
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(savedTemplates, key = { it.id }) { tpl ->
                                        AssistChip(
                                            onClick = {
                                                title = tpl.name
                                                message = tpl.body
                                            },
                                            label = { Text(tpl.name) }
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = title,
                                onValueChange = { title = it },
                                label = { Text("Broadcast Title") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("broadcast_title_input")
                            )

                            OutlinedTextField(
                                value = message,
                                onValueChange = { message = it },
                                label = { Text("Announcement Message") },
                                placeholder = { Text("Write your announcement to all selected teams & individuals...") },
                                minLines = 3,
                                maxLines = 7,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("broadcast_message_input")
                            )

                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(BroadcastPlaceholders) { ph ->
                                    AssistChip(
                                        onClick = {
                                            val sep = if (message.isNotEmpty() && !message.endsWith(" ")) " " else ""
                                            message = "$message$sep$ph"
                                        },
                                        label = { Text(ph, fontFamily = MonoFontFamily) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Interactive Acknowledge / Done Buttons
                item(key = "broadcast_buttons") {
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.TouchApp, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Column {
                                    Text("Interactive Acknowledge Buttons (Optional)", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "Attach clickable Telegram buttons so recipients can tap Done or Acknowledged in one click.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                BroadcastButtonPresets.forEach { preset ->
                                    val selected = preset in selectedButtons
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            if (selected) selectedButtons.remove(preset)
                                            else if (selectedButtons.size < 6) selectedButtons.add(preset)
                                        },
                                        label = { Text(preset) },
                                        modifier = Modifier.testTag("broadcast_btn_preset_$preset")
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = customButtonInput,
                                    onValueChange = { customButtonInput = it.take(44) },
                                    label = { Text("Custom button label") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = {
                                        val clean = customButtonInput.trim().replace(":", " ")
                                        if (clean.isNotEmpty() && selectedButtons.size < 6 && clean !in selectedButtons) {
                                            selectedButtons.add(clean)
                                            customButtonInput = ""
                                        }
                                    },
                                    enabled = customButtonInput.isNotBlank() && selectedButtons.size < 6,
                                    modifier = Modifier.height(52.dp)
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = "Add button")
                                }
                            }

                            if (selectedButtons.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    selectedButtons.forEach { lbl ->
                                        InputChip(
                                            selected = true,
                                            onClick = { selectedButtons.remove(lbl) },
                                            label = { Text(lbl) },
                                            trailingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.Close,
                                                    contentDescription = "Remove $lbl",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.NotificationsOff, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text("Send Silently", style = MaterialTheme.typography.titleSmall)
                                }
                                Switch(
                                    checked = silentNotification,
                                    onCheckedChange = { silentNotification = it },
                                    modifier = Modifier.testTag("broadcast_silent_switch")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.PushPin, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text("Auto-Pin in Group Chats", style = MaterialTheme.typography.titleSmall)
                                }
                                Switch(
                                    checked = autoPin,
                                    onCheckedChange = { autoPin = it },
                                    modifier = Modifier.testTag("broadcast_autopin_switch")
                                )
                            }
                        }
                    }
                }

                // 4. Send CTA
                item(key = "broadcast_send_cta") {
                    Button(
                        onClick = {
                            onSendBroadcast(
                                title,
                                message,
                                resolvedTargets,
                                selectedButtons.toList(),
                                silentNotification,
                                autoPin
                            )
                        },
                        enabled = canSend,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("broadcast_send_button")
                    ) {
                        if (broadcastState.isSending) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Sending to ${resolvedTargets.size} recipient(s)...")
                        } else {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Send Broadcast to ${resolvedTargets.size} Recipient(s)",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BroadcastChecklistCard(
    outcome: BroadcastOutcome,
    onDismiss: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (outcome.error == null && outcome.failed == 0) PulseEmerald.copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("broadcast_checklist_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Delivery Checklist — ${outcome.title}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = outcome.error ?: "Delivered ${outcome.sent} of ${outcome.total} (${outcome.failed} failed)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (outcome.error != null || outcome.failed > 0) {
                            MaterialTheme.colorScheme.error
                        } else {
                            PulseEmerald
                        }
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text("Clear")
                }
            }

            outcome.items.forEach { item ->
                BroadcastDeliveryChecklistRow(item = item)
            }
        }
    }
}

@Composable
private fun BroadcastDeliveryChecklistRow(item: BroadcastDeliveryItem) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (item.success) {
            PulseEmerald.copy(alpha = 0.10f)
        } else {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (item.success) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                contentDescription = if (item.success) "Delivered" else "Failed",
                tint = if (item.success) PulseEmerald else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.recipientName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val topicPart = if (item.topicId != null) " • Topic #${item.topicId}" else ""
                Text(
                    text = "${item.chatId}$topicPart",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = item.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.success) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
