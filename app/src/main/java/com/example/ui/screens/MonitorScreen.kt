package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.monitor.MonitorAlertEvent
import com.example.data.monitor.MonitorFormatting
import com.example.data.monitor.MonitorIncident
import com.example.data.monitor.MonitorLiveEntity
import com.example.data.monitor.MonitorSettings
import com.example.ui.MonitorReportRange
import com.example.ui.MonitorSection
import com.example.ui.MonitorUiState
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.DeepOceanNavy
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PulseEmerald
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorScreen(
    uiState: MonitorUiState,
    snackbarHostState: SnackbarHostState,
    onStartLiveSync: () -> Unit,
    onStopLiveSync: () -> Unit,
    onSelectSection: (MonitorSection) -> Unit,
    onSetStatusFilter: (String) -> Unit,
    onSetZoneFilter: (String) -> Unit,
    onSetReportRange: (MonitorReportRange) -> Unit,
    onRefresh: () -> Unit,
    onRunCheckNow: () -> Unit,
    onAcknowledge: (String) -> Unit,
    onSnooze: (entityType: String, entityId: String, minutes: Int) -> Unit,
    onClearSnooze: (String) -> Unit,
    onFlushOfflineQueue: () -> Unit,
    onLoadReportSummary: () -> Unit,
    onSaveBaseUrl: (String) -> Unit,
    onSaveSettings: (MonitorSettings) -> Unit,
    onTestTone: (toneCategory: String, deliveryMode: String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    DisposableEffect(Unit) {
        onStartLiveSync()
        onDispose { onStopLiveSync() }
    }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    var snoozeTarget by remember { mutableStateOf<MonitorLiveEntity?>(null) }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.monitor_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (uiState.isSseConnected) PulseEmerald else CautionAmber)
                            )
                            Text(
                                text = if (uiState.isSseConnected) {
                                    "Live SSE • ${uiState.overview.timezone}"
                                } else {
                                    "Reconnecting • Role: ${uiState.overview.permissions.role}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("monitor_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onRunCheckNow,
                        enabled = !uiState.isCheckingNow,
                        modifier = Modifier.testTag("monitor_run_check_button")
                    ) {
                        if (uiState.isCheckingNow) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = stringResource(R.string.monitor_action_run_check)
                            )
                        }
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.testTag("monitor_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Refresh Monitor"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp)
            ) {
                if (uiState.isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                // Offline Queue Banner
                if (uiState.offlineQueue.isNotEmpty()) {
                    Surface(
                        color = CautionAmber.copy(alpha = 0.16f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CloudOff,
                                    contentDescription = "Offline queue",
                                    tint = CautionAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "${uiState.offlineQueue.size} offline action(s) queued",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            TextButton(
                                onClick = onFlushOfflineQueue,
                                modifier = Modifier.testTag("monitor_flush_queue_button")
                            ) {
                                Text("Sync Now")
                            }
                        }
                    }
                }

                if (!uiState.errorMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = uiState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }

                TabRow(selectedTabIndex = uiState.selectedSection.ordinal) {
                    val tabs = listOf(
                        MonitorSection.LIVE to R.string.monitor_tab_live,
                        MonitorSection.INCIDENTS to R.string.monitor_tab_incidents,
                        MonitorSection.REPORTS to R.string.monitor_tab_reports,
                        MonitorSection.TONES to R.string.monitor_tab_tones
                    )
                    tabs.forEach { (section, labelRes) ->
                        Tab(
                            selected = uiState.selectedSection == section,
                            onClick = { onSelectSection(section) },
                            text = { Text(stringResource(labelRes), maxLines = 1) },
                            modifier = Modifier.testTag("monitor_tab_${section.name.lowercase()}")
                        )
                    }
                }

                when (uiState.selectedSection) {
                    MonitorSection.LIVE -> MonitorLiveTab(
                        uiState = uiState,
                        nowMs = nowMs,
                        onSetStatusFilter = onSetStatusFilter,
                        onSetZoneFilter = onSetZoneFilter,
                        onAcknowledge = onAcknowledge,
                        onOpenSnoozeDialog = { snoozeTarget = it },
                        onClearSnooze = onClearSnooze
                    )
                    MonitorSection.INCIDENTS -> MonitorIncidentsTab(
                        incidents = uiState.overview.incidents,
                        alerts = uiState.overview.alertEvents,
                        canAcknowledge = uiState.overview.permissions.canAcknowledge,
                        onAcknowledge = onAcknowledge
                    )
                    MonitorSection.REPORTS -> MonitorReportsTab(
                        uiState = uiState,
                        onSetRange = onSetReportRange,
                        onSetZoneFilter = onSetZoneFilter,
                        onReload = onLoadReportSummary
                    )
                    MonitorSection.TONES -> MonitorTonesAndSyncTab(
                        uiState = uiState,
                        onSaveBaseUrl = onSaveBaseUrl,
                        onSaveSettings = onSaveSettings,
                        onTestTone = onTestTone
                    )
                }
            }
        }
    }

    snoozeTarget?.let { target ->
        SnoozeDurationDialog(
            entityName = target.name,
            onDismiss = { snoozeTarget = null },
            onSelectMinutes = { mins ->
                onSnooze(target.entityType, target.id, mins)
                snoozeTarget = null
            }
        )
    }
}

@Composable
private fun MonitorLiveTab(
    uiState: MonitorUiState,
    nowMs: Long,
    onSetStatusFilter: (String) -> Unit,
    onSetZoneFilter: (String) -> Unit,
    onAcknowledge: (String) -> Unit,
    onOpenSnoozeDialog: (MonitorLiveEntity) -> Unit,
    onClearSnooze: (String) -> Unit
) {
    val all = uiState.overview.allEntities
    val upCount = all.count { it.displayStatus == "UP" }
    val downCount = all.count { it.displayStatus == "DOWN" }
    val unkCount = all.count { it.displayStatus == "UNKNOWN" }
    val mutedCount = all.count { it.displayStatus == "MAINTENANCE" || it.displayStatus == "SNOOZED" }

    val filtered = remember(all, uiState.statusFilter, uiState.zoneFilter) {
        all.filter { item ->
            val matchStatus = when (uiState.statusFilter) {
                "ALL" -> true
                "MUTED" -> item.displayStatus == "MAINTENANCE" || item.displayStatus == "SNOOZED"
                else -> item.displayStatus == uiState.statusFilter
            }
            val matchZone = uiState.zoneFilter.isBlank() || item.zoneId == uiState.zoneFilter
            matchStatus && matchZone
        }.sortedBy {
            when (it.displayStatus) {
                "DOWN" -> 0
                "UNKNOWN" -> 1
                "SNOOZED" -> 2
                "MAINTENANCE" -> 3
                else -> 4
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // NOC Status Hero Strip
        item(key = "kpi_hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(DeepOceanNavy, Color(0xFF102A43))
                        )
                    )
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "NOC Live Overview",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${uiState.overview.routers.size} Routers • ${uiState.overview.zones.size} Zones",
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MonitorKpiTile("UP", upCount, PulseEmerald, Modifier.weight(1f))
                        MonitorKpiTile("DOWN", downCount, AlertCoral, Modifier.weight(1f))
                        MonitorKpiTile("UNK", unkCount, CautionAmber, Modifier.weight(1f))
                        MonitorKpiTile("MUTE", mutedCount, ElectricCyan, Modifier.weight(1f))
                    }
                }
            }
        }

        // Status filter chips
        item(key = "status_filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val options = listOf(
                    "ALL" to "All (${all.size})",
                    "DOWN" to "DOWN ($downCount)",
                    "UNKNOWN" to "UNKNOWN ($unkCount)",
                    "MUTED" to "Maint/Snoozed ($mutedCount)",
                    "UP" to "UP ($upCount)"
                )
                items(options) { (key, label) ->
                    FilterChip(
                        selected = uiState.statusFilter == key,
                        onClick = { onSetStatusFilter(key) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("monitor_filter_$key")
                    )
                }
            }
        }

        // Zone filter chips
        if (uiState.overview.zones.isNotEmpty()) {
            item(key = "zone_filters") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = uiState.zoneFilter.isBlank(),
                            onClick = { onSetZoneFilter("") },
                            label = { Text("All Zones") }
                        )
                    }
                    items(uiState.overview.zones, key = { it.id }) { zone ->
                        FilterChip(
                            selected = uiState.zoneFilter == zone.id,
                            onClick = { onSetZoneFilter(zone.id) },
                            label = { Text(zone.name) }
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "empty_live") {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Router,
                            contentDescription = "No targets",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "No Monitored Entities Here",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Configure MikroTik Routers, Targets, PPP Sessions, and Zones in the Web Panel Monitor tab — they sync here live.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { "${it.entityType}_${it.id}" }) { entity ->
                MonitorLiveEntityCard(
                    entity = entity,
                    nowMs = nowMs,
                    canAcknowledge = uiState.overview.permissions.canAcknowledge,
                    onAcknowledge = onAcknowledge,
                    onOpenSnooze = { onOpenSnoozeDialog(entity) },
                    onClearSnooze = onClearSnooze
                )
            }
        }
    }
}

@Composable
private fun MonitorKpiTile(label: String, count: Int, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        color = Color.White.copy(alpha = 0.08f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleLarge,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.ExtraBold,
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.8f)
            )
        }
    }
}

@Composable
private fun MonitorLiveEntityCard(
    entity: MonitorLiveEntity,
    nowMs: Long,
    canAcknowledge: Boolean,
    onAcknowledge: (String) -> Unit,
    onOpenSnooze: () -> Unit,
    onClearSnooze: (String) -> Unit
) {
    val badgeColor = statusAccentColor(entity.displayStatus)
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (entity.displayStatus == "DOWN") 1.5.dp else 1.dp,
            color = if (entity.displayStatus == "DOWN") AlertCoral.copy(alpha = 0.65f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("monitor_entity_${entity.entityType}_${entity.id}")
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
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = entity.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (entity.critical) {
                            MonitorBadge("CRITICAL", AlertCoral)
                        }
                    }
                    if (entity.subtitle.isNotBlank()) {
                        Text(
                            text = entity.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                MonitorBadge(entity.displayStatus, badgeColor)
            }

            if (entity.faultClassification.isNotBlank() && entity.faultClassification != "Healthy") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.WarningAmber,
                        contentDescription = "Fault classification",
                        tint = badgeColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = entity.faultClassification,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeColor
                    )
                }
            }

            if (!entity.muteReason.isNullOrBlank()) {
                MonitorBadge("Muted: ${entity.muteReason}", ElectricCyan)
            }

            if (entity.maintenanceActive) {
                Text(
                    text = "Maintenance active: ${entity.maintenanceWindowName.ifBlank { "Scheduled" }}",
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
            }

            if (entity.downSinceFormatted.isNotBlank()) {
                Text(
                    text = "Down since: ${entity.downSinceFormatted}",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = MonoFontFamily,
                    color = AlertCoral
                )
            }

            if (!entity.acknowledgedBy.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Acknowledged",
                        tint = PulseEmerald,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Ack by ${entity.acknowledgedBy}",
                        style = MaterialTheme.typography.labelMedium,
                        color = PulseEmerald
                    )
                }
            } else if (entity.escalatedAtMs != null) {
                MonitorBadge("ESCALATED — UNACKNOWLEDGED", AlertCoral)
            }

            if (entity.snoozedUntilMs != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Snooze,
                        contentDescription = "Snoozed countdown",
                        tint = ElectricCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Snoozed: ${MonitorFormatting.formatCountdown(entity.snoozedUntilMs, nowMs)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = MonoFontFamily,
                        color = ElectricCyan
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val incId = entity.activeIncidentId
                if (!incId.isNullOrBlank() && entity.acknowledgedAtMs == null && canAcknowledge) {
                    Button(
                        onClick = { onAcknowledge(incId) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("monitor_ack_$incId")
                    ) {
                        Text(stringResource(R.string.monitor_action_ack))
                    }
                }
                val snoozeId = entity.snoozeId
                if (!snoozeId.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = { onClearSnooze(snoozeId) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("monitor_unsnooze_$snoozeId")
                    ) {
                        Text(stringResource(R.string.monitor_action_unsnooze))
                    }
                } else {
                    FilledTonalButton(
                        onClick = onOpenSnooze,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("monitor_snooze_${entity.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsOff,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.monitor_action_snooze))
                    }
                }
            }
        }
    }
}

@Composable
private fun MonitorIncidentsTab(
    incidents: List<MonitorIncident>,
    alerts: List<MonitorAlertEvent>,
    canAcknowledge: Boolean,
    onAcknowledge: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "inc_header") {
            Text(
                text = "Incidents (${incidents.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        if (incidents.isEmpty()) {
            item(key = "inc_empty") {
                Text(
                    text = "No incidents recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(incidents.take(30), key = { it.id }) { inc ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${inc.entityName} (${inc.entityType.uppercase()})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            MonitorBadge(
                                text = inc.status,
                                color = if (inc.status == "OPEN") AlertCoral else PulseEmerald
                            )
                        }
                        if (inc.faultClassification.isNotBlank()) {
                            Text(
                                text = inc.faultClassification,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val meta = listOfNotNull(
                            inc.durationSeconds?.let { "Downtime: ${MonitorFormatting.formatDowntimeDuration(it)}" }
                                ?: "Ongoing",
                            if (inc.maintenanceActive) "Maintenance" else null,
                            inc.muteReason?.let { "Muted: $it" },
                            inc.acknowledgedBy?.let { "Ack: $it" }
                        ).joinToString(" • ")
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (inc.status == "OPEN" && inc.acknowledgedAtMs == null && canAcknowledge) {
                            Button(
                                onClick = { onAcknowledge(inc.id) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text(stringResource(R.string.monitor_action_ack))
                            }
                        }
                    }
                }
            }
        }

        item(key = "alert_header") {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Recent Outbound Alerts (${alerts.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        items(alerts.take(25), key = { it.id }) { ev ->
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = ev.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        MonitorBadge(
                            text = "${ev.toneCategory} (${ev.deliveryMode})",
                            color = when (ev.toneCategory) {
                                "urgent" -> AlertCoral
                                "soft" -> PulseEmerald
                                else -> CautionAmber
                            }
                        )
                    }
                    if (ev.text.isNotBlank()) {
                        Text(
                            text = ev.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "Channels: ${ev.channels.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SnoozeDurationDialog(
    entityName: String,
    onDismiss: () -> Unit,
    onSelectMinutes: (Int) -> Unit
) {
    var customMinutes by remember { mutableStateOf("120") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Snooze $entityName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Incidents will still be recorded while alerts are suppressed until expiry.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(15 to "15m", 30 to "30m", 60 to "1h").forEach { (mins, label) ->
                        FilledTonalButton(
                            onClick = { onSelectMinutes(mins) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            Text(label)
                        }
                    }
                }
                OutlinedTextField(
                    value = customMinutes,
                    onValueChange = { customMinutes = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Custom minutes (1–10080)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val mins = customMinutes.toIntOrNull()?.coerceIn(1, 10_080) ?: 30
                    onSelectMinutes(mins)
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text("Snooze Custom")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
internal fun MonitorBadge(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

internal fun statusAccentColor(status: String): Color = when (status.uppercase()) {
    "UP" -> PulseEmerald
    "DOWN", "AUTH_ERROR" -> AlertCoral
    "UNKNOWN", "UNREACHABLE" -> CautionAmber
    else -> ElectricCyan
}
