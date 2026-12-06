package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import com.example.R
import com.example.data.local.DeliveryLogEntity
import com.example.data.local.MessageTemplateEntity
import com.example.data.local.ReminderScheduleEntity
import com.example.data.local.TelegramGroupEntity
import com.example.data.model.BotConfig
import com.example.data.model.DeliveryStatus
import com.example.data.model.IsoWeekday
import com.example.data.model.ScheduleType
import com.example.data.model.ScheduleUtils
import com.example.data.cloud.SubscriptionStatus
import com.example.ui.NextScheduledRunInfo
import com.example.ui.SubscriptionUiState
import com.example.ui.TelePulseUiState
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.DeepOceanNavy
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PulseEmerald
import kotlinx.coroutines.delay

@Composable
fun SchedulesScreen(
    uiState: TelePulseUiState,
    subState: SubscriptionUiState,
    onOpenBotSetup: () -> Unit,
    onOpenWebPanel: () -> Unit,
    onOpenBroadcast: () -> Unit,
    onOpenMonitor: () -> Unit,
    monitorDownCount: Int = 0,
    monitorTotalCount: Int = 0,
    onOpenSubscription: () -> Unit,
    onOpenAdminPanel: () -> Unit,
    onSyncCloudSchedules: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenLibrary: () -> Unit,
    onToggleGlobalPause: (Boolean) -> Unit,
    onSelectTemplate: (MessageTemplateEntity) -> Unit,
    onEditSchedule: (ReminderScheduleEntity) -> Unit,
    onToggleSchedule: (ReminderScheduleEntity, Boolean) -> Unit,
    onToggleSkipNextRun: (ReminderScheduleEntity) -> Unit,
    onDeleteSchedule: (ReminderScheduleEntity) -> Unit,
    onTriggerNow: (ReminderScheduleEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var pendingDelete by remember { mutableStateOf<ReminderScheduleEntity?>(null) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMillis = System.currentTimeMillis()
        }
    }

    val groupsById = remember(uiState.groups) { uiState.groups.associateBy { it.id } }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "hero_banner") {
            TelePulseHeroBanner(
                botConfig = uiState.botConfig,
                isWebPanelRunning = uiState.webPanel.isRunning,
                activeJobsCount = uiState.activeScheduleCount,
                totalSentCount = uiState.totalSentCount,
                onOpenBotSetup = onOpenBotSetup,
                onOpenWebPanel = onOpenWebPanel
            )
        }

        item(key = "subscription_status_card") {
            val sub = subState.subscription
            val effStatus = sub?.effectiveStatus(nowMillis)
                ?: if (subState.isAdmin) SubscriptionStatus.ACTIVE else SubscriptionStatus.TRIAL
            val isLocked = !subState.canUseMobileApp(nowMillis)
            Card(
                onClick = onOpenSubscription,
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isLocked) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                    else MaterialTheme.colorScheme.surface
                ),
                border = BorderStroke(
                    1.dp,
                    when {
                        isLocked -> MaterialTheme.colorScheme.error
                        subState.isAdmin -> CautionAmber.copy(alpha = 0.75f)
                        effStatus == SubscriptionStatus.ACTIVE -> PulseEmerald.copy(alpha = 0.6f)
                        else -> MaterialTheme.colorScheme.outlineVariant
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("schedules_subscription_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WorkspacePremium,
                                contentDescription = "Subscription plan",
                                tint = if (isLocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Column {
                                Text(
                                    text = "${sub?.planName ?: if (subState.isAdmin) "Admin Unlimited" else "Starter Trial"} • ${effStatus.name}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (isLocked) {
                                        "Subscription expired or suspended. Renew via Zero-Fee UPI or PayU."
                                    } else {
                                        "Group: ${sub?.userGroupName?.ifBlank { "Starter Clients" } ?: "Starter Clients"} • ${uiState.schedules.size}/${subState.maxAllowedSchedules()} sch • Cloud: ${subState.cloudSchedulesCount} synced • Web: ${if (subState.canUseWebPanel(nowMillis)) "ON" else "Upgrade"}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(
                                onClick = onSyncCloudSchedules,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("sync_cloud_schedules_button")
                            ) {
                                Text("Cloud Sync")
                            }
                            FilledTonalButton(
                                onClick = onOpenSubscription,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("open_subscription_button")
                            ) {
                                Text(if (subState.canUseWebPanel(nowMillis)) "Plans" else "Upgrade")
                            }
                        }
                    }

                    if (subState.isAdmin) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
                                Icon(
                                    imageVector = Icons.Filled.AdminPanelSettings,
                                    contentDescription = "Admin Control Panel",
                                    tint = CautionAmber,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Admin Console (${subState.allSubscribers.size} users • ${subState.allPaymentOrders.count { it.status == "PENDING" || it.status == "SUBMITTED" }} pending)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            FilledTonalButton(
                                onClick = onOpenAdminPanel,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = CautionAmber.copy(alpha = 0.22f),
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("open_admin_panel_button")
                            ) {
                                Text("Admin Panel")
                            }
                        }
                    }
                }
            }
        }

        item(key = "network_monitor_banner") {
            val hasAlert = monitorDownCount > 0
            val accentColor = if (hasAlert) AlertCoral else ElectricCyan
            Card(
                onClick = onOpenMonitor,
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (hasAlert) {
                        AlertCoral.copy(alpha = 0.12f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    }
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (hasAlert) AlertCoral.copy(alpha = 0.7f) else ElectricCyan.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("open_monitor_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = accentColor.copy(alpha = 0.18f),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Router,
                                    contentDescription = stringResource(R.string.monitor_title),
                                    tint = accentColor,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = if (hasAlert) {
                                    "${stringResource(R.string.monitor_title)} • $monitorDownCount DOWN"
                                } else {
                                    stringResource(R.string.monitor_title)
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = if (hasAlert) AlertCoral else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = when {
                                    hasAlert -> "$monitorDownCount of $monitorTotalCount monitored node(s) down — tap to Acknowledge or Snooze"
                                    monitorTotalCount > 0 -> "All $monitorTotalCount monitored MikroTik & Cloud targets UP • Live SSE sync"
                                    else -> stringResource(R.string.monitor_subtitle)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = onOpenMonitor,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = accentColor.copy(alpha = 0.18f),
                            contentColor = if (hasAlert) AlertCoral else MaterialTheme.colorScheme.onSurface
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("open_monitor_button")
                    ) {
                        Text(stringResource(R.string.monitor_open_button))
                    }
                }
            }
        }

        item(key = "dispatch_status_indicator") {
            DispatchStatusIndicatorCard(
                isSchedulerPaused = uiState.botConfig.isSchedulerPaused,
                enabledCount = uiState.enabledScheduleCount,
                holidayCount = uiState.holidays.size,
                lastSuccessfulLog = uiState.lastSuccessfulLog,
                nextScheduledRun = uiState.nextScheduledRun,
                nowMillis = nowMillis,
                onToggleGlobalPause = onToggleGlobalPause,
                onOpenLogs = onOpenLogs
            )
        }

        item(key = "quick_broadcast_banner") {
            Card(
                onClick = onOpenBroadcast,
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("open_broadcast_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Campaign,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.broadcast_screen_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Send one-time announcement to multiple groups & users with delivery checklist",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = onOpenBroadcast,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("open_broadcast_button")
                    ) {
                        Text(stringResource(R.string.broadcast_action_label))
                    }
                }
            }
        }

        if (uiState.templates.isNotEmpty()) {
            item(key = "saved_templates_carousel") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.office_presets_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        TextButton(onClick = onOpenLibrary) {
                            Text("Manage")
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(uiState.templates, key = { it.id }) { template ->
                            SavedTemplateQuickCard(
                                template = template,
                                onClick = { onSelectTemplate(template) }
                            )
                        }
                    }
                }
            }
        }

        item(key = "schedules_section_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.your_schedules_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "${uiState.schedules.size} total",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        if (uiState.schedules.isEmpty()) {
            item(key = "empty_schedules") {
                EmptySchedulesCard(
                    hasBotConfigured = uiState.botConfig.isReady,
                    onOpenBotSetup = onOpenBotSetup
                )
            }
        } else {
            items(uiState.schedules, key = { it.id }) { schedule ->
                AnimatedVisibility(visible = true, enter = fadeIn()) {
                    ScheduleItemCard(
                        schedule = schedule,
                        linkedGroup = schedule.groupId?.let { groupsById[it] },
                        defaultChatId = uiState.botConfig.defaultChatId,
                        isGlobalPaused = uiState.botConfig.isSchedulerPaused,
                        workState = uiState.workTelemetry[schedule.id]?.state,
                        nextRunTimeMillis = uiState.nextRunByScheduleId[schedule.id],
                        nowMillis = nowMillis,
                        onToggle = { enabled -> onToggleSchedule(schedule, enabled) },
                        onToggleSkipNext = { onToggleSkipNextRun(schedule) },
                        onSendNow = { onTriggerNow(schedule) },
                        onEdit = { onEditSchedule(schedule) },
                        onDeleteClick = { pendingDelete = schedule }
                    )
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.confirm_delete_title)) },
            text = {
                Text("${stringResource(R.string.confirm_delete_body)}\n\n\"${target.title}\"")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteSchedule(target)
                        pendingDelete = null
                    },
                    modifier = Modifier.testTag("confirm_delete_button")
                ) {
                    Text(text = "Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun TelePulseHeroBanner(
    botConfig: BotConfig,
    isWebPanelRunning: Boolean,
    activeJobsCount: Int,
    totalSentCount: Int,
    onOpenBotSetup: () -> Unit,
    onOpenWebPanel: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hero_dashboard_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .background(DeepOceanNavy)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_schedule_hero),
                contentDescription = stringResource(R.string.hero_banner_desc),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                DeepOceanNavy.copy(alpha = 0.72f),
                                DeepOceanNavy.copy(alpha = 0.56f),
                                DeepOceanNavy.copy(alpha = 0.92f)
                            )
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White
                        )
                        Text(
                            text = stringResource(R.string.app_tagline),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.82f)
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (isWebPanelRunning) ElectricCyan.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.16f),
                            border = BorderStroke(
                                1.dp,
                                if (isWebPanelRunning) ElectricCyan else Color.White.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(onClick = onOpenWebPanel)
                                .testTag("hero_web_panel_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Computer,
                                    contentDescription = stringResource(R.string.web_panel_title),
                                    tint = if (isWebPanelRunning) Color(0xFF7DD3FC) else Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(R.string.web_panel_action_label),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    maxLines = 1
                                )
                                if (isWebPanelRunning) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF34D399))
                                    )
                                }
                            }
                        }

                        val isConnected = botConfig.isReady
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (isConnected) PulseEmerald.copy(alpha = 0.24f) else CautionAmber.copy(alpha = 0.26f),
                            border = BorderStroke(
                                1.dp,
                                if (isConnected) PulseEmerald.copy(alpha = 0.8f) else CautionAmber
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(onClick = onOpenBotSetup)
                                .testTag("hero_bot_status_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (isConnected) Color(0xFF34D399) else Color(0xFFFBBF24))
                                )
                                Text(
                                    text = when {
                                        botConfig.botUsername.isNotBlank() -> "@${botConfig.botUsername}"
                                        isConnected -> stringResource(R.string.bot_connected)
                                        else -> stringResource(R.string.bot_not_configured)
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HeroMetricItem(
                            value = activeJobsCount.toString(),
                            label = stringResource(R.string.active_jobs_label),
                            accent = if (botConfig.isSchedulerPaused) Color(0xFFFBBF24) else ElectricCyan
                        )
                        HeroMetricItem(
                            value = totalSentCount.toString(),
                            label = stringResource(R.string.sent_total_label),
                            accent = Color(0xFF34D399)
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = botConfig.defaultChatId.ifBlank { "No Chat ID" },
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Default Chat ID",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.72f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DispatchStatusIndicatorCard(
    isSchedulerPaused: Boolean,
    enabledCount: Int,
    holidayCount: Int,
    lastSuccessfulLog: DeliveryLogEntity?,
    nextScheduledRun: NextScheduledRunInfo?,
    nowMillis: Long,
    onToggleGlobalPause: (Boolean) -> Unit,
    onOpenLogs: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (isSchedulerPaused) CautionAmber.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("main_status_indicator_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Master Background Work Pause/Resume Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (isSchedulerPaused) Icons.Filled.PauseCircle else Icons.Filled.PlayCircle,
                        contentDescription = null,
                        tint = if (isSchedulerPaused) CautionAmber else PulseEmerald,
                        modifier = Modifier.size(26.dp)
                    )
                    Column {
                        Text(
                            text = if (isSchedulerPaused) {
                                stringResource(R.string.status_paused_label)
                            } else {
                                stringResource(R.string.status_dispatch_header)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isSchedulerPaused) {
                                "Paused ($enabledCount saved config(s) preserved)"
                            } else {
                                val holidayNote = if (holidayCount > 0) " • $holidayCount holiday(s)" else ""
                                "WorkManager active$holidayNote"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isSchedulerPaused) CautionAmber else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Switch(
                    checked = !isSchedulerPaused,
                    onCheckedChange = { wantActive -> onToggleGlobalPause(!wantActive) },
                    modifier = Modifier.testTag("master_scheduler_toggle")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Tile 1: Last Successful Send
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    border = BorderStroke(
                        1.dp,
                        if (lastSuccessfulLog != null) PulseEmerald.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenLogs)
                        .testTag("status_last_sent_tile")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = if (lastSuccessfulLog != null) PulseEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = stringResource(R.string.status_last_sent_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (lastSuccessfulLog != null) {
                            Text(
                                text = ScheduleUtils.formatStatusTimestamp(lastSuccessfulLog.timestamp, nowMillis),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${ScheduleUtils.formatRelativeTime(lastSuccessfulLog.timestamp, nowMillis)} • ${lastSuccessfulLog.scheduleTitle}",
                                style = MaterialTheme.typography.bodySmall,
                                color = PulseEmerald,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = "—",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = stringResource(R.string.status_never_sent),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Tile 2: Next Scheduled Run
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(
                        1.dp,
                        when {
                            isSchedulerPaused -> CautionAmber.copy(alpha = 0.4f)
                            nextScheduledRun != null -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("status_next_run_tile")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.EventAvailable,
                                contentDescription = null,
                                tint = when {
                                    isSchedulerPaused -> CautionAmber
                                    nextScheduledRun != null -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = stringResource(R.string.status_next_run_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        when {
                            isSchedulerPaused -> {
                                Text(
                                    text = "Paused",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = CautionAmber
                                )
                                Text(
                                    text = "Toggle switch to resume",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            nextScheduledRun != null -> {
                                Text(
                                    text = ScheduleUtils.formatStatusTimestamp(nextScheduledRun.timestampMillis, nowMillis),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${ScheduleUtils.formatRelativeTime(nextScheduledRun.timestampMillis, nowMillis)} • ${nextScheduledRun.scheduleTitle}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            else -> {
                                Text(
                                    text = "—",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = stringResource(R.string.status_no_upcoming),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroMetricItem(value: String, label: String, accent: Color) {
    Column {
        Text(text = value, style = MaterialTheme.typography.titleLarge, color = accent)
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.76f))
    }
}

@Composable
private fun SavedTemplateQuickCard(
    template: MessageTemplateEntity,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .width(214.dp)
            .testTag("quick_template_card_${template.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Icon(
                        imageVector = Icons.Filled.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(7.dp)
                            .size(18.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = template.category,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Text(
                text = template.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = template.body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EmptySchedulesCard(
    hasBotConfigured: Boolean,
    onOpenBotSetup: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("empty_schedules_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
            Text(text = stringResource(R.string.empty_schedules_title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.empty_schedules_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!hasBotConfigured) {
                Spacer(modifier = Modifier.height(4.dp))
                FilledTonalButton(
                    onClick = onOpenBotSetup,
                    modifier = Modifier.testTag("empty_setup_bot_button")
                ) {
                    Icon(Icons.Outlined.SmartToy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Configure Bot Token & Chat ID")
                }
            }
        }
    }
}

@Composable
private fun ScheduleItemCard(
    schedule: ReminderScheduleEntity,
    linkedGroup: TelegramGroupEntity?,
    defaultChatId: String,
    isGlobalPaused: Boolean,
    workState: WorkInfo.State?,
    nextRunTimeMillis: Long?,
    nowMillis: Long,
    onToggle: (Boolean) -> Unit,
    onToggleSkipNext: () -> Unit,
    onSendNow: () -> Unit,
    onEdit: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val cadenceText = ScheduleUtils.formatCadence(schedule.intervalValue, schedule.intervalUnitEnum())
    val timeText = ScheduleUtils.formatClockTime(schedule.startHour, schedule.startMinute)
    val daysSummary = IsoWeekday.formatSummary(schedule.activeDaysSet())
    val resolvedChatId = schedule.chatIdOverride.ifBlank { defaultChatId }.ifBlank { "No Chat ID" }
    val isIndividualTarget = linkedGroup?.targetType == "INDIVIDUAL" ||
        (resolvedChatId.isNotEmpty() && resolvedChatId.all { it.isDigit() })

    val statusBadge = when {
        isGlobalPaused && schedule.isEnabled -> "GLOBAL PAUSED" to CautionAmber
        !schedule.isEnabled -> "PAUSED" to MaterialTheme.colorScheme.onSurfaceVariant
        schedule.skipNextRun -> "SKIP NEXT" to CautionAmber
        workState == WorkInfo.State.RUNNING -> "RUNNING" to MaterialTheme.colorScheme.primary
        workState == WorkInfo.State.ENQUEUED -> "ACTIVE" to PulseEmerald
        workState == WorkInfo.State.FAILED -> "ERROR" to MaterialTheme.colorScheme.error
        else -> "SCHEDULED" to PulseEmerald
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (schedule.isEnabled && !isGlobalPaused) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (schedule.isEnabled) 2.dp else 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("schedule_card_${schedule.id}")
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val scheduleType = schedule.scheduleTypeEnum()
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = statusBadge.second.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = statusBadge.first,
                                style = MaterialTheme.typography.labelSmall,
                                color = statusBadge.second,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                        if (scheduleType != ScheduleType.REMINDER) {
                            val badgeColor = if (scheduleType == ScheduleType.POLL) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = badgeColor.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = scheduleType.badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeColor,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (schedule.autoPin) {
                            Icon(
                                imageVector = Icons.Filled.PushPin,
                                contentDescription = "Auto-pin enabled",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        if (schedule.deletePreviousMessage) {
                            Icon(
                                imageVector = Icons.Filled.AutoDelete,
                                contentDescription = "Auto-delete previous reminder",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        if (schedule.silentNotification) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsOff,
                                contentDescription = "Silent delivery",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = schedule.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Switch(
                    checked = schedule.isEnabled,
                    onCheckedChange = onToggle,
                    modifier = Modifier.testTag("schedule_toggle_${schedule.id}")
                )
            }

            // Cadence, Time & Custom Weekdays Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MetaChip(icon = Icons.Filled.Repeat, text = cadenceText)
                MetaChip(icon = Icons.Filled.AccessTime, text = timeText)
                MetaChip(icon = Icons.Filled.CalendarMonth, text = daysSummary)
            }

            // Target Destination (Group / Forum Topic / Individual Telegram ID)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (isIndividualTarget) Icons.Filled.Person else Icons.Outlined.Forum,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                val targetLabel = buildString {
                    if (linkedGroup != null) {
                        append(linkedGroup.name)
                        append(" (")
                        append(resolvedChatId)
                        append(")")
                    } else {
                        append(resolvedChatId)
                    }
                    if (!isIndividualTarget && schedule.messageThreadId != null && schedule.messageThreadId > 0) {
                        append(" • Topic #")
                        append(schedule.messageThreadId)
                    }
                    val extraCount = schedule.extraRecipientIdsSet().size
                    if (extraCount > 0) {
                        append("  +$extraCount more")
                    }
                }
                Text(
                    text = targetLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val actionBtns = schedule.actionButtonsList()
            if (actionBtns.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.TouchApp,
                        contentDescription = null,
                        tint = PulseEmerald,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Buttons: ${actionBtns.joinToString(" • ")}",
                        style = MaterialTheme.typography.labelMedium,
                        color = PulseEmerald,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text(
                text = schedule.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )

            when (schedule.scheduleTypeEnum()) {
                ScheduleType.POLL -> {
                    val opts = schedule.pollOptionsList()
                    if (opts.isNotEmpty()) {
                        Text(
                            text = "Poll options (${opts.size}): ${opts.joinToString(" • ")}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                ScheduleType.REPORT_COLLECTOR -> {
                    val followUpNote = buildString {
                        if (schedule.autoNudgeEnabled) {
                            append("Auto-nudge after ${schedule.nudgeDelayMinutes}m")
                        } else {
                            append("Manual reply sync")
                        }
                        if (schedule.managerSummaryChatId.isNotBlank()) {
                            append(" • Auto-summary → ${schedule.managerSummaryChatId}")
                        }
                    }
                    Text(
                        text = followUpNote,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                ScheduleType.REMINDER -> Unit
            }

            if (!isGlobalPaused && schedule.isEnabled && nextRunTimeMillis != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.EventAvailable,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Next run: ${ScheduleUtils.formatStatusTimestamp(nextRunTimeMillis, nowMillis)} (${ScheduleUtils.formatRelativeTime(nextRunTimeMillis, nowMillis)})",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (schedule.lastSentAt != null) {
                val status = DeliveryStatus.fromName(schedule.lastStatus)
                val isError = status == DeliveryStatus.FAILED
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isError) Icons.Filled.ErrorOutline else Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = if (isError) MaterialTheme.colorScheme.error else PulseEmerald,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isError) {
                            schedule.lastError ?: "Last send failed"
                        } else {
                            "Last sent ${ScheduleUtils.formatStatusTimestamp(schedule.lastSentAt, nowMillis)} • ${schedule.sentCount} sent"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = onSendNow,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.testTag("send_now_button_${schedule.id}")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.send_now))
                    }

                    if (schedule.isEnabled) {
                        FilterChip(
                            selected = schedule.skipNextRun,
                            onClick = onToggleSkipNext,
                            leadingIcon = {
                                Icon(Icons.Filled.SkipNext, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text(if (schedule.skipNextRun) "Snoozed" else "Skip Next") },
                            modifier = Modifier.testTag("skip_next_button_${schedule.id}")
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.testTag("edit_schedule_button_${schedule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.edit_schedule),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDeleteClick,
                        modifier = Modifier.testTag("delete_schedule_button_${schedule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = stringResource(R.string.delete_schedule),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
