package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.monitor.MonitorReportNodeRow
import com.example.data.monitor.MonitorReportTimelinePoint
import com.example.data.monitor.MonitorSettings
import com.example.ui.MonitorReportRange
import com.example.ui.MonitorUiState
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PulseEmerald

@Composable
internal fun MonitorReportsTab(
    uiState: MonitorUiState,
    onSetRange: (MonitorReportRange) -> Unit,
    onSetZoneFilter: (String) -> Unit,
    onReload: () -> Unit
) {
    val summary = uiState.reportSummary

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "rep_controls") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MonitorReportRange.entries.forEach { range ->
                        FilterChip(
                            selected = uiState.reportRange == range,
                            onClick = { onSetRange(range) },
                            label = { Text(range.label) },
                            modifier = Modifier.testTag("monitor_rep_range_${range.label}")
                        )
                    }
                }
                FilledTonalButton(
                    onClick = onReload,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Refresh")
                }
            }
        }

        if (uiState.overview.zones.isNotEmpty()) {
            item(key = "rep_zones") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = uiState.zoneFilter.isBlank(),
                            onClick = { onSetZoneFilter("") },
                            label = { Text("All Zones") }
                        )
                    }
                    items(uiState.overview.zones, key = { it.id }) { z ->
                        FilterChip(
                            selected = uiState.zoneFilter == z.id,
                            onClick = { onSetZoneFilter(z.id) },
                            label = { Text(z.name) }
                        )
                    }
                }
            }
        }

        if (uiState.isReportLoading) {
            item(key = "rep_loading") {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        if (summary == null) {
            item(key = "rep_empty") {
                Text(
                    text = "Tap Refresh to load read-only outage & availability summary.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            item(key = "rep_kpi") {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Summary (${summary.fromFormatted} → ${summary.toFormatted})",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            ReportStatCol("Availability", "${summary.avgAvailabilityPct}%", PulseEmerald)
                            ReportStatCol("Incidents", "${summary.totalIncidents}", AlertCoral)
                            ReportStatCol("Downtime", summary.totalDowntimeFormatted, ElectricCyan)
                        }
                    }
                }
            }

            if (summary.topNodes.isNotEmpty()) {
                item(key = "rep_bar_chart") {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Top Downtime Nodes",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            DowntimeBarChart(nodes = summary.topNodes.take(6))
                        }
                    }
                }
            }

            if (summary.timeline.isNotEmpty()) {
                item(key = "rep_line_chart") {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Outage Trend Over Time",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            OutageTrendSparkline(points = summary.timeline)
                        }
                    }
                }
            }

            item(key = "rep_nodes_hdr") {
                Text(
                    text = "Node Availability (${summary.topNodes.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            items(summary.topNodes) { node ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = node.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${node.entityType.uppercase()} • ${node.incidentCount} incidents • ${node.totalDowntimeFormatted}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        MonitorBadge(
                            text = "${node.availabilityPct}%",
                            color = if (node.availabilityPct >= 99.0) PulseEmerald else CautionAmber
                        )
                    }
                }
            }

            if (summary.zones.isNotEmpty()) {
                item(key = "rep_zones_hdr") {
                    Text(
                        text = "Zone Summary (${summary.zones.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(summary.zones) { z ->
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${z.name} (${z.type.uppercase()})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (z.maintenanceActive) {
                                    MonitorBadge("MAINTENANCE", ElectricCyan)
                                }
                            }
                            Text(
                                text = "${z.incidentCount} zone incidents • ${z.affectedCount} affected • ${z.totalDowntimeFormatted}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (z.muteReasons.isNotEmpty()) {
                                Text(
                                    text = "Mute tags: ${z.muteReasons.joinToString("; ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricCyan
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
private fun ReportStatCol(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontFamily = MonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

@Composable
private fun DowntimeBarChart(nodes: List<MonitorReportNodeRow>) {
    val maxSec = (nodes.maxOfOrNull { it.totalDowntimeSeconds } ?: 1L).coerceAtLeast(1L)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        nodes.forEach { n ->
            val frac = (n.totalDowntimeSeconds.toFloat() / maxSec.toFloat()).coerceIn(0.03f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = n.name, style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = n.totalDowntimeFormatted,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                ) {
                    drawRoundRect(
                        color = ElectricCyan.copy(alpha = 0.14f),
                        size = size,
                        cornerRadius = CornerRadius(5.dp.toPx())
                    )
                    drawRoundRect(
                        color = PulseEmerald,
                        size = Size(size.width * frac, size.height),
                        cornerRadius = CornerRadius(5.dp.toPx())
                    )
                }
            }
        }
    }
}

@Composable
private fun OutageTrendSparkline(points: List<MonitorReportTimelinePoint>) {
    val maxVal = (points.maxOfOrNull { it.count } ?: 1).coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
        ) {
            val padY = 10.dp.toPx()
            val h = (size.height - padY * 2).coerceAtLeast(1f)
            val stepX = if (points.size > 1) size.width / (points.size - 1) else size.width

            val path = Path()
            points.forEachIndexed { idx, pt ->
                val x = idx * stepX
                val y = padY + h * (1f - (pt.count.toFloat() / maxVal.toFloat()))
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                color = AlertCoral,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            )
            points.forEachIndexed { idx, pt ->
                val x = idx * stepX
                val y = padY + h * (1f - (pt.count.toFloat() / maxVal.toFloat()))
                drawCircle(color = AlertCoral, radius = 3.dp.toPx(), center = Offset(x, y))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = points.firstOrNull()?.label.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Peak: $maxVal outage(s)",
                style = MaterialTheme.typography.labelSmall,
                color = AlertCoral
            )
            Text(
                text = points.lastOrNull()?.label.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun MonitorTonesAndSyncTab(
    uiState: MonitorUiState,
    onSaveBaseUrl: (String) -> Unit,
    onSaveSettings: (MonitorSettings) -> Unit,
    onTestTone: (toneCategory: String, deliveryMode: String) -> Unit
) {
    val current = uiState.overview.settings
    var baseUrlText by remember(uiState.baseUrl) { mutableStateOf(uiState.baseUrl) }
    var escMinutes by remember(current.escalationTimeoutMinutes) {
        mutableStateOf(current.escalationTimeoutMinutes.toString())
    }
    var urgentMode by remember(current.tones.urgentMode) { mutableStateOf(current.tones.urgentMode) }
    var standardMode by remember(current.tones.standardMode) { mutableStateOf(current.tones.standardMode) }
    var softMode by remember(current.tones.softMode) { mutableStateOf(current.tones.softMode) }

    LaunchedEffect(current) {
        escMinutes = current.escalationTimeoutMinutes.toString()
        urgentMode = current.tones.urgentMode
        standardMode = current.tones.standardMode
        softMode = current.tones.softMode
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "tone_routing_card") {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Alert Tone & Channel Routing",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )

                    ToneModeSelectorRow(
                        title = "Urgent (Zone DOWN, Escalation, Critical)",
                        selectedMode = urgentMode,
                        onSelect = { urgentMode = it },
                        onTest = { onTestTone("urgent", urgentMode) }
                    )
                    HorizontalDivider()
                    ToneModeSelectorRow(
                        title = "Standard (Individual Target / PPP DOWN)",
                        selectedMode = standardMode,
                        onSelect = { standardMode = it },
                        onTest = { onTestTone("standard", standardMode) }
                    )
                    HorizontalDivider()
                    ToneModeSelectorRow(
                        title = "Soft (UP / Restored)",
                        selectedMode = softMode,
                        onSelect = { softMode = it },
                        onTest = { onTestTone("soft", softMode) }
                    )

                    OutlinedTextField(
                        value = escMinutes,
                        onValueChange = { escMinutes = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Escalation timeout (minutes)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            val updated = current.copy(
                                escalationTimeoutMinutes = escMinutes.toIntOrNull()?.coerceIn(1, 1440) ?: 10,
                                tones = current.tones.copy(
                                    urgentMode = urgentMode,
                                    standardMode = standardMode,
                                    softMode = softMode
                                )
                            )
                            onSaveSettings(updated)
                        },
                        enabled = !uiState.isSavingSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("monitor_save_tones_button")
                    ) {
                        Text(if (uiState.isSavingSettings) "Saving..." else "Save Tone & Escalation Settings")
                    }
                }
            }
        }

        item(key = "server_url_card") {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Cloud Monitor Server Sync",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Uses your existing TeleSchedule Google Sign-In token over HTTPS + live SSE.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = baseUrlText,
                        onValueChange = { baseUrlText = it },
                        label = { Text("Cloud Run Base URL (HTTPS)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilledTonalButton(
                        onClick = { onSaveBaseUrl(baseUrlText) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("monitor_save_url_button")
                    ) {
                        Text("Update Server URL & Reconnect")
                    }
                }
            }
        }
    }
}

@Composable
private fun ToneModeSelectorRow(
    title: String,
    selectedMode: String,
    onSelect: (String) -> Unit,
    onTest: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            FilledTonalButton(
                onClick = onTest,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("Test")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("sound" to "Sound", "vibrate" to "Vibrate", "mute" to "Mute").forEach { (mode, label) ->
                FilterChip(
                    selected = selectedMode == mode,
                    onClick = { onSelect(mode) },
                    label = { Text(label) }
                )
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}
