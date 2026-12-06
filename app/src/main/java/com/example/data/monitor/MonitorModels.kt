package com.example.data.monitor

data class MonitorPermissions(
    val role: String = "owner",
    val canAcknowledge: Boolean = true,
    val canEditMaintenance: Boolean = true
)

data class MonitorToneSettings(
    val urgent: String = "urgent_alarm",
    val standard: String = "standard_chime",
    val soft: String = "soft_ping",
    val urgentMode: String = "sound", // sound | vibrate | mute
    val standardMode: String = "sound",
    val softMode: String = "sound"
)

data class MonitorSettings(
    val timezone: String = "Asia/Kolkata",
    val pollIntervalSeconds: Int = 30,
    val escalationTimeoutMinutes: Int = 10,
    val alertChatId: String = "",
    val escalationTargetChatId: String = "",
    val webhookUrl: String = "",
    val discordWebhookUrl: String = "",
    val slackWebhookUrl: String = "",
    val tones: MonitorToneSettings = MonitorToneSettings(),
    val acknowledgeRoles: List<String> = listOf("owner", "admin", "operator"),
    val maintenanceEditRoles: List<String> = listOf("owner", "admin")
)

data class MonitorRouter(
    val id: String,
    val name: String,
    val host: String,
    val apiPort: Int,
    val apiMode: String,
    val username: String,
    val status: String,
    val lastSeenAtMs: Long?,
    val lastError: String,
    val enabled: Boolean
)

data class MonitorLiveEntity(
    val id: String,
    val entityType: String, // target | ppp | zone
    val name: String,
    val subtitle: String,
    val zoneId: String,
    val routerId: String,
    val liveStatus: String,
    val displayStatus: String, // UP | DOWN | UNKNOWN | MAINTENANCE | SNOOZED
    val critical: Boolean,
    val maintenanceActive: Boolean,
    val maintenanceWindowName: String,
    val snoozedUntilMs: Long?,
    val snoozeId: String?,
    val downSinceMs: Long?,
    val downSinceFormatted: String,
    val faultClassification: String,
    val lastDetail: String,
    val activeIncidentId: String?,
    val acknowledgedBy: String?,
    val acknowledgedAtMs: Long?,
    val escalatedAtMs: Long?,
    val muteReason: String?
)

data class MonitorZoneItem(
    val id: String,
    val name: String,
    val type: String,
    val upstreamTargetId: String,
    val muteWindowSeconds: Int,
    val zoneMuteThreshold: Int,
    val recoveryGraceSeconds: Int,
    val live: MonitorLiveEntity
)

data class MonitorIncident(
    val id: String,
    val entityType: String,
    val entityId: String,
    val entityName: String,
    val zoneId: String,
    val downAtMs: Long,
    val upAtMs: Long?,
    val durationSeconds: Long?,
    val muteReason: String?,
    val maintenanceActive: Boolean,
    val faultClassification: String,
    val acknowledgedBy: String?,
    val acknowledgedAtMs: Long?,
    val escalatedAtMs: Long?,
    val status: String // OPEN | RESOLVED
)

data class MonitorAlertEvent(
    val id: String,
    val incidentId: String,
    val entityType: String,
    val entityId: String,
    val type: String, // down | up | zone_down | zone_up | escalation
    val sentAtMs: Long,
    val channels: List<String>,
    val toneCategory: String,
    val deliveryMode: String,
    val title: String,
    val text: String
)

data class MonitorOverview(
    val serverTimeMs: Long = 0L,
    val timezone: String = "Asia/Kolkata",
    val permissions: MonitorPermissions = MonitorPermissions(),
    val settings: MonitorSettings = MonitorSettings(),
    val routers: List<MonitorRouter> = emptyList(),
    val zones: List<MonitorZoneItem> = emptyList(),
    val targets: List<MonitorLiveEntity> = emptyList(),
    val pppSessions: List<MonitorLiveEntity> = emptyList(),
    val incidents: List<MonitorIncident> = emptyList(),
    val alertEvents: List<MonitorAlertEvent> = emptyList()
) {
    val allEntities: List<MonitorLiveEntity>
        get() = zones.map { it.live } + targets + pppSessions
}

data class MonitorReportNodeRow(
    val name: String,
    val entityType: String,
    val incidentCount: Int,
    val totalDowntimeSeconds: Long,
    val totalDowntimeFormatted: String,
    val availabilityPct: Double
)

data class MonitorReportZoneRow(
    val name: String,
    val type: String,
    val incidentCount: Int,
    val affectedCount: Int,
    val totalDowntimeSeconds: Long,
    val totalDowntimeFormatted: String,
    val muteReasons: List<String>,
    val maintenanceActive: Boolean
)

data class MonitorReportTimelinePoint(
    val label: String,
    val count: Int
)

data class MonitorReportSummary(
    val generatedAtFormatted: String = "",
    val timezone: String = "Asia/Kolkata",
    val fromFormatted: String = "",
    val toFormatted: String = "",
    val totalNodes: Int = 0,
    val totalZones: Int = 0,
    val totalIncidents: Int = 0,
    val openIncidents: Int = 0,
    val maintenanceIncidents: Int = 0,
    val avgAvailabilityPct: Double = 100.0,
    val totalDowntimeFormatted: String = "0d 0h 0m 0s",
    val topNodes: List<MonitorReportNodeRow> = emptyList(),
    val zones: List<MonitorReportZoneRow> = emptyList(),
    val timeline: List<MonitorReportTimelinePoint> = emptyList()
)

data class MonitorOfflineAction(
    val actionId: String,
    val type: String, // ACKNOWLEDGE | SNOOZE | CLEAR_SNOOZE
    val incidentId: String = "",
    val entityType: String = "",
    val entityId: String = "",
    val durationMinutes: Int = 30,
    val snoozeId: String = "",
    val reason: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

data class MonitorSseEvent(
    val eventName: String,
    val data: String
)

object MonitorFormatting {
    fun formatDowntimeDuration(totalSeconds: Long): String {
        val clamped = totalSeconds.coerceAtLeast(0L)
        val d = clamped / 86_400L
        val h = (clamped % 86_400L) / 3_600L
        val m = (clamped % 3_600L) / 60L
        val s = clamped % 60L
        return "${d}d ${h}h ${m}m ${s}s"
    }

    fun formatCountdown(untilMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val remSec = ((untilMs - nowMs) / 1000L).coerceAtLeast(0L)
        if (remSec <= 0L) return "Expired"
        val h = remSec / 3_600L
        val m = (remSec % 3_600L) / 60L
        val s = remSec % 60L
        return if (h > 0L) "${h}h ${m}m ${s}s" else "${m}m ${s}s"
    }
}
