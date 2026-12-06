package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Poll
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AckRecordEntity
import com.example.data.local.CollectedReportEntity
import com.example.data.local.PollRecordEntity
import com.example.data.local.TeamMemberEntity
import com.example.data.model.OfficePollPresets
import com.example.data.model.PollPreset
import com.example.data.model.ScheduleType
import com.example.data.model.ScheduleUtils
import com.example.ui.TelePulseUiState
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PulseEmerald

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReportsScreen(
    uiState: TelePulseUiState,
    onSyncRepliesAndPolls: () -> Unit,
    onNudgeMissingMembers: (List<TeamMemberEntity>, String, String) -> Unit,
    onSendManagerSummary: (String, String, List<CollectedReportEntity>, List<TeamMemberEntity>) -> Unit,
    onExportReportsCsv: (Uri) -> Unit,
    onClearReports: () -> Unit,
    onCreateReportCollector: () -> Unit,
    onCreatePollFromPreset: (PollPreset) -> Unit,
    onDeletePollRecord: (String) -> Unit,
    onSaveTeamMember: (Long?, String, String, String, String) -> Unit,
    onImportIndividualsToRoster: () -> Unit,
    onToggleTeamMemberActive: (TeamMemberEntity, Boolean) -> Unit,
    onDeleteTeamMember: (TeamMemberEntity) -> Unit,
    onClearAckRecords: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSection by rememberSaveable { mutableIntStateOf(0) }
    var showSummaryDialog by remember { mutableStateOf(false) }
    var editingMember by remember { mutableStateOf<TeamMemberEntity?>(null) }
    var showMemberDialog by remember { mutableStateOf(false) }

    val exportReportsCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> uri?.let(onExportReportsCsv) }

    // Determine active window for submission status (latest Report Collector prompt or last 24h)
    val latestCollector = remember(uiState.schedules) {
        uiState.schedules
            .filter { it.scheduleTypeEnum() == ScheduleType.REPORT_COLLECTOR }
            .maxByOrNull { it.lastSentAt ?: 0L }
    }
    val cutoffSince = remember(latestCollector) {
        latestCollector?.lastSentAt?.minus(60_000L) ?: (System.currentTimeMillis() - 86_400_000L)
    }
    val windowReports = remember(uiState.collectedReports, cutoffSince) {
        uiState.collectedReports.filter { it.receivedAt >= cutoffSince }
    }
    val activeRoster = remember(uiState.teamMembers) {
        uiState.teamMembers.filter { it.isActive }
    }
    val submittedIds = remember(windowReports) {
        windowReports.map { it.senderUserId.trim() }.toSet()
    }
    val submittedUsernames = remember(windowReports) {
        windowReports.map { it.senderUsername.trim().removePrefix("@").lowercase() }
            .filter { it.isNotEmpty() }.toSet()
    }
    val submittedMembers = remember(activeRoster, submittedIds, submittedUsernames) {
        activeRoster.filter { m ->
            m.telegramUserId.trim() in submittedIds ||
                (m.username.isNotBlank() && m.username.trim().removePrefix("@").lowercase() in submittedUsernames)
        }
    }
    val missingMembers = remember(activeRoster, submittedMembers) {
        val doneSet = submittedMembers.map { it.id }.toSet()
        activeRoster.filter { it.id !in doneSet }
    }

    val sections = listOf(
        "Reports (${uiState.collectedReports.size})",
        "Polls (${uiState.pollRecords.size})",
        "Acks (${uiState.ackRecords.size})",
        "Roster (${uiState.teamMembers.size})"
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "reports_header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.reports_hub_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = stringResource(R.string.reports_hub_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item(key = "reports_segment") {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                sections.forEachIndexed { index, label ->
                    SegmentedButton(
                        selected = selectedSection == index,
                        onClick = { selectedSection = index },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = sections.size),
                        modifier = Modifier.testTag("reports_tab_$index")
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
            // SECTION 0: Report Collector & Missing-Submission Follow-Up Nudge
            0 -> {
                item(key = "sync_and_actions") {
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
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onSyncRepliesAndPolls,
                                    enabled = !uiState.opsAction.isSyncingUpdates,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("sync_replies_button")
                                ) {
                                    if (uiState.opsAction.isSyncingUpdates) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Sync Replies")
                                }

                                FilledTonalButton(
                                    onClick = { showSummaryDialog = true },
                                    enabled = !uiState.opsAction.isSendingSummary,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("send_manager_summary_button")
                                ) {
                                    Icon(Icons.Filled.Summarize, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Manager Digest")
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { exportReportsCsvLauncher.launch("telepulse_team_reports.csv") },
                                    enabled = uiState.collectedReports.isNotEmpty(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("export_reports_csv_button")
                                ) {
                                    Icon(Icons.Filled.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Export CSV")
                                }

                                OutlinedButton(
                                    onClick = onCreateReportCollector,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("new_report_collector_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("New Collector")
                                }
                            }

                            uiState.opsAction.lastSyncMessage?.let { status ->
                                Text(
                                    text = status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                // Missing-Submission Tracker & One-Tap Private Follow-Up Nudge Card
                item(key = "submission_tracker") {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("submission_tracker_card")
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
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Submission Tracker & Follow-Up Nudge",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = latestCollector?.title ?: "Recent 24h team window",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (activeRoster.isNotEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = if (missingMembers.isEmpty()) PulseEmerald.copy(alpha = 0.16f) else CautionAmber.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = "${submittedMembers.size}/${activeRoster.size} in",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = if (missingMembers.isEmpty()) PulseEmerald else CautionAmber,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }

                            if (activeRoster.isEmpty()) {
                                Text(
                                    text = "Add team members with Individual Telegram User IDs in the Roster tab to track who submitted and privately nudge anyone missing.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(onClick = { selectedSection = 3 }) {
                                    Text("Open Team Roster ->")
                                }
                            } else {
                                val progress = submittedMembers.size.toFloat() / activeRoster.size.coerceAtLeast(1)
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(50))
                                )

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    submittedMembers.forEach { member ->
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = PulseEmerald.copy(alpha = 0.14f)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = PulseEmerald, modifier = Modifier.size(14.dp))
                                                Text(member.name, style = MaterialTheme.typography.labelSmall, color = PulseEmerald)
                                            }
                                        }
                                    }
                                    missingMembers.forEach { member ->
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = CautionAmber.copy(alpha = 0.16f)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = CautionAmber, modifier = Modifier.size(14.dp))
                                                Text("${member.name} (pending)", style = MaterialTheme.typography.labelSmall, color = CautionAmber)
                                            }
                                        }
                                    }
                                }

                                if (missingMembers.isNotEmpty()) {
                                    Button(
                                        onClick = {
                                            onNudgeMissingMembers(
                                                missingMembers,
                                                latestCollector?.title ?: "Office Check-In",
                                                latestCollector?.nudgeMessage
                                                    ?: "Friendly reminder: Please submit your update for {{schedule}} when you have a moment!"
                                            )
                                        },
                                        enabled = !uiState.opsAction.isSendingNudges,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("nudge_missing_members_button")
                                    ) {
                                        if (uiState.opsAction.isSendingNudges) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary
                                            )
                                        } else {
                                            Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Nudge ${missingMembers.size} Missing Member(s) Privately")
                                    }
                                }
                            }
                        }
                    }
                }

                // Collected Replies List
                item(key = "collected_replies_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Collected Team Replies (${uiState.collectedReports.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (uiState.collectedReports.isNotEmpty()) {
                            TextButton(onClick = onClearReports) {
                                Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(" Clear")
                            }
                        }
                    }
                }

                if (uiState.collectedReports.isEmpty()) {
                    item(key = "empty_reports") {
                        ReportsEmptyCard(
                            icon = Icons.Filled.Summarize,
                            title = "No Replies Collected Yet",
                            body = "Schedule a Report Collector prompt (e.g. Daily EOD Report), let your team reply in Telegram, and tap Sync Replies to compile them here."
                        )
                    }
                } else {
                    items(uiState.collectedReports, key = { "rep_${it.id}" }) { report ->
                        CollectedReportCard(report = report)
                    }
                }
            }

            // SECTION 1: Attendance & Leave Check-In Polls (`sendPoll`)
            1 -> {
                item(key = "poll_actions") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onSyncRepliesAndPolls,
                            enabled = !uiState.opsAction.isSyncingUpdates,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sync_polls_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Sync Poll Votes")
                        }
                        FilledTonalButton(
                            onClick = { onCreatePollFromPreset(OfficePollPresets.defaults.first()) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("create_poll_schedule_button")
                        ) {
                            Icon(Icons.Filled.Poll, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Schedule Poll")
                        }
                    }
                }

                item(key = "poll_presets_strip") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Quick Office Check-In Poll Presets",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(OfficePollPresets.defaults, key = { it.title }) { preset ->
                                Card(
                                    onClick = { onCreatePollFromPreset(preset) },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.width(220.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(preset.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = preset.options.joinToString(" • "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (uiState.pollRecords.isEmpty()) {
                    item(key = "empty_polls") {
                        ReportsEmptyCard(
                            icon = Icons.Filled.Poll,
                            title = "No Check-In Polls Sent Yet",
                            body = "Tap a poll preset above to schedule a recurring Telegram sendPoll (In Office / WFH / On Leave or Lunch Headcount) and track live participation counts here."
                        )
                    }
                } else {
                    items(uiState.pollRecords, key = { it.pollId }) { poll ->
                        PollResultCard(
                            poll = poll,
                            onDelete = { onDeletePollRecord(poll.pollId) }
                        )
                    }
                }
            }

            // SECTION 2: Interactive Acknowledge / "Done" Button Clicks
            2 -> {
                item(key = "acks_actions") {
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
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onSyncRepliesAndPolls,
                                    enabled = !uiState.opsAction.isSyncingUpdates,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("sync_acks_button")
                                ) {
                                    if (uiState.opsAction.isSyncingUpdates) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Sync Clicks")
                                }
                                OutlinedButton(
                                    onClick = onClearAckRecords,
                                    enabled = uiState.ackRecords.isNotEmpty(),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("clear_acks_button")
                                ) {
                                    Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Clear")
                                }
                            }

                            if (uiState.ackRecords.isNotEmpty()) {
                                val countsByLabel = remember(uiState.ackRecords) {
                                    uiState.ackRecords.groupingBy { it.actionLabel }.eachCount()
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    countsByLabel.forEach { (label, count) ->
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = PulseEmerald.copy(alpha = 0.14f)
                                        ) {
                                            Text(
                                                text = "$label: $count",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                color = PulseEmerald,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (uiState.ackRecords.isEmpty()) {
                    item(key = "empty_acks") {
                        ReportsEmptyCard(
                            icon = Icons.Filled.TouchApp,
                            title = "No Button Clicks Recorded Yet",
                            body = "Attach Interactive Acknowledge / Done buttons (e.g., Mark Done, Acknowledged, Need 15m) to a schedule or broadcast, then tap Sync Clicks to track exactly who tapped them."
                        )
                    }
                } else {
                    items(uiState.ackRecords, key = { "ack_${it.id}" }) { ack ->
                        AckRecordCard(ack = ack)
                    }
                }
            }

            // SECTION 3: Team Roster (Individual Telegram IDs for Nudge & Tracking)
            3 -> {
                item(key = "roster_actions") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                editingMember = null
                                showMemberDialog = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("add_team_member_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add Member")
                        }
                        OutlinedButton(
                            onClick = onImportIndividualsToRoster,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("import_individuals_roster_button")
                        ) {
                            Icon(Icons.Filled.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("From Directory")
                        }
                    }
                }

                if (uiState.teamMembers.isEmpty()) {
                    item(key = "empty_roster") {
                        ReportsEmptyCard(
                            icon = Icons.Filled.Person,
                            title = "Team Roster Is Empty",
                            body = "Add colleagues with their Individual Telegram User ID so TelePulse can verify who submitted daily reports and automatically send polite private follow-up nudges."
                        )
                    }
                } else {
                    items(uiState.teamMembers, key = { "tm_${it.id}" }) { member ->
                        TeamMemberCard(
                            member = member,
                            onToggleActive = { active -> onToggleTeamMemberActive(member, active) },
                            onEdit = {
                                editingMember = member
                                showMemberDialog = true
                            },
                            onDelete = { onDeleteTeamMember(member) }
                        )
                    }
                }
            }
        }
    }

    if (showSummaryDialog) {
        SendManagerSummaryDialog(
            defaultChatId = latestCollector?.managerSummaryChatId?.ifBlank { uiState.botConfig.defaultChatId }
                ?: uiState.botConfig.defaultChatId,
            scheduleTitle = latestCollector?.title ?: "Office Updates",
            reportCount = windowReports.size,
            missingCount = missingMembers.size,
            onDismiss = { showSummaryDialog = false },
            onSend = { targetChat ->
                onSendManagerSummary(
                    targetChat,
                    latestCollector?.title ?: "Office Updates",
                    windowReports,
                    missingMembers
                )
                showSummaryDialog = false
            }
        )
    }

    if (showMemberDialog) {
        TeamMemberEditorDialog(
            initial = editingMember,
            onDismiss = { showMemberDialog = false },
            onSave = { name, userId, username, dept ->
                onSaveTeamMember(editingMember?.id, name, userId, username, dept)
                showMemberDialog = false
            }
        )
    }
}

@Composable
private fun ReportsEmptyCard(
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
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CollectedReportCard(report: CollectedReportEntity) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("collected_report_${report.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = report.senderName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = ScheduleUtils.formatTimestamp(report.receivedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = report.scheduleTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = "ID ${report.senderUserId}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = report.responseText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun AckRecordCard(ack: AckRecordEntity) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ack_record_${ack.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = PulseEmerald,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = ack.userName + if (ack.userUsername.isNotBlank()) " (@${ack.userUsername})" else "",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = ack.scheduleTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = PulseEmerald.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = ack.actionLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = PulseEmerald,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
            Text(
                text = "${ScheduleUtils.formatTimestamp(ack.clickedAt)} • Chat ${ack.chatId}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PollResultCard(
    poll: PollRecordEntity,
    onDelete: () -> Unit
) {
    val options = poll.optionsList()
    val counts = poll.voteCountsList()
    val total = poll.totalVoters.coerceAtLeast(counts.sum())

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("poll_record_${poll.pollId}")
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
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (poll.isClosed) MaterialTheme.colorScheme.surfaceVariant else PulseEmerald.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = if (poll.isClosed) "CLOSED" else "LIVE POLL",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (poll.isClosed) MaterialTheme.colorScheme.onSurfaceVariant else PulseEmerald,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = "$total voter(s)",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = poll.question,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${poll.chatId} • ${ScheduleUtils.formatTimestamp(poll.createdAt)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete poll record", tint = MaterialTheme.colorScheme.error)
                }
            }

            options.forEachIndexed { index, label ->
                val votes = counts.getOrElse(index) { 0 }
                val fraction = if (total > 0) votes.toFloat() / total else 0f
                val pct = (fraction * 100).toInt()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            text = "$votes ($pct%)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }
            }
        }
    }
}

@Composable
private fun TeamMemberCard(
    member: TeamMemberEntity,
    onToggleActive: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("team_member_card_${member.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(
                    imageVector = Icons.Filled.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(8.dp).size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(member.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = buildString {
                        append("ID: ${member.telegramUserId}")
                        if (member.username.isNotBlank()) append(" • @${member.username}")
                        append(" • ${member.department}")
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(checked = member.isActive, onCheckedChange = onToggleActive)
            IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Edit member") }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete member", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun SendManagerSummaryDialog(
    defaultChatId: String,
    scheduleTitle: String,
    reportCount: Int,
    missingCount: Int,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit
) {
    var targetChatId by remember { mutableStateOf(defaultChatId) }
    val valid = targetChatId.isNotBlank() && ScheduleUtils.isValidChatIdFormat(targetChatId)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Send Compiled Manager Summary") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Compiles $reportCount submitted report(s) and $missingCount pending member(s) for \"$scheduleTitle\" into a single Telegram digest.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = targetChatId,
                    onValueChange = { targetChatId = it },
                    label = { Text("Manager User ID or Group Chat ID") },
                    placeholder = { Text("e.g., 548291034 or -1001234567890") },
                    singleLine = true,
                    isError = targetChatId.isNotBlank() && !valid,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier.fillMaxWidth().testTag("manager_summary_chat_input")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSend(targetChatId.trim()) },
                enabled = valid,
                modifier = Modifier.testTag("confirm_send_summary")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Send Digest")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun TeamMemberEditorDialog(
    initial: TeamMemberEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var userId by remember { mutableStateOf(initial?.telegramUserId.orEmpty()) }
    var username by remember { mutableStateOf(initial?.username.orEmpty()) }
    var department by remember { mutableStateOf(initial?.department ?: "Office") }

    val idValid = userId.trim().length >= 5 && userId.trim().all { it.isDigit() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Team Member" else "Edit Team Member") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Full Name") },
                    placeholder = { Text("e.g., Priya Sharma") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("member_name_input")
                )
                OutlinedTextField(
                    value = userId,
                    onValueChange = { raw -> if (raw.all { it.isDigit() }) userId = raw },
                    label = { Text("Individual Telegram User ID") },
                    placeholder = { Text("e.g., 548291034") },
                    singleLine = true,
                    isError = userId.isNotBlank() && !idValid,
                    supportingText = { Text("Numeric Telegram User ID for tracking & private follow-up nudges.") },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier.fillMaxWidth().testTag("member_telegram_id_input")
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Telegram Username (Optional)") },
                    placeholder = { Text("@priya") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = department,
                    onValueChange = { department = it },
                    label = { Text("Department / Team") },
                    placeholder = { Text("Engineering, Ops, HR") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name, userId, username, department) },
                enabled = name.isNotBlank() && idValid,
                modifier = Modifier.testTag("confirm_save_team_member")
            ) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
