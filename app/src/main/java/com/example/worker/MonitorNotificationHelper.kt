package com.example.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Manages severity-mapped Android notification channels matching the Step 7 API contract:
 *  - monitor_urgent (+ _vibrate, _mute): Zone DOWN, Escalation, Critical targets
 *  - monitor_standard (+ _vibrate, _mute): Individual target / PPP DOWN
 *  - monitor_soft (+ _vibrate, _mute): UP / Restored
 */
object MonitorNotificationHelper {

    const val EXTRA_OPEN_MONITOR = "extra_open_monitor"
    const val ACTION_ACK_INCIDENT = "com.example.monitor.ACTION_ACK_INCIDENT"
    const val ACTION_SNOOZE_30M = "com.example.monitor.ACTION_SNOOZE_30M"
    const val EXTRA_INCIDENT_ID = "extra_incident_id"
    const val EXTRA_ENTITY_TYPE = "extra_entity_type"
    const val EXTRA_ENTITY_ID = "extra_entity_id"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    private data class ChannelSpec(
        val id: String,
        val name: String,
        val description: String,
        val importance: Int,
        val enableSound: Boolean,
        val enableVibration: Boolean,
        val vibrationPattern: LongArray?,
        val useAlarmSound: Boolean = false
    )

    private val channelSpecs: List<ChannelSpec> = listOf(
        // Urgent (Zone DOWN, Escalation, Critical)
        ChannelSpec(
            id = "monitor_urgent",
            name = "Monitor Urgent Alerts",
            description = "Zone DOWN, unacknowledged escalations, and critical node outages (Sound + Vibrate).",
            importance = NotificationManager.IMPORTANCE_HIGH,
            enableSound = true,
            enableVibration = true,
            vibrationPattern = longArrayOf(0, 350, 150, 350, 150, 500),
            useAlarmSound = true
        ),
        ChannelSpec(
            id = "monitor_urgent_vibrate",
            name = "Monitor Urgent (Vibrate Only)",
            description = "Urgent Monitor alerts with vibration only.",
            importance = NotificationManager.IMPORTANCE_HIGH,
            enableSound = false,
            enableVibration = true,
            vibrationPattern = longArrayOf(0, 350, 150, 350)
        ),
        ChannelSpec(
            id = "monitor_urgent_mute",
            name = "Monitor Urgent (Muted)",
            description = "Silent Urgent Monitor alerts.",
            importance = NotificationManager.IMPORTANCE_LOW,
            enableSound = false,
            enableVibration = false,
            vibrationPattern = null
        ),
        // Standard (Individual DOWN)
        ChannelSpec(
            id = "monitor_standard",
            name = "Monitor Node Alerts",
            description = "Individual target and PPP session DOWN alerts.",
            importance = NotificationManager.IMPORTANCE_DEFAULT,
            enableSound = true,
            enableVibration = true,
            vibrationPattern = longArrayOf(0, 220, 120, 220)
        ),
        ChannelSpec(
            id = "monitor_standard_vibrate",
            name = "Monitor Node Alerts (Vibrate Only)",
            description = "Individual DOWN alerts with vibration only.",
            importance = NotificationManager.IMPORTANCE_DEFAULT,
            enableSound = false,
            enableVibration = true,
            vibrationPattern = longArrayOf(0, 220, 120, 220)
        ),
        ChannelSpec(
            id = "monitor_standard_mute",
            name = "Monitor Node Alerts (Muted)",
            description = "Silent individual DOWN alerts.",
            importance = NotificationManager.IMPORTANCE_LOW,
            enableSound = false,
            enableVibration = false,
            vibrationPattern = null
        ),
        // Soft (UP / Restored)
        ChannelSpec(
            id = "monitor_soft",
            name = "Monitor Recovery Alerts",
            description = "Soft alerts when targets, PPP sessions, or zones come back UP.",
            importance = NotificationManager.IMPORTANCE_DEFAULT,
            enableSound = true,
            enableVibration = false,
            vibrationPattern = null
        ),
        ChannelSpec(
            id = "monitor_soft_vibrate",
            name = "Monitor Recovery (Vibrate Only)",
            description = "Recovery alerts with short vibration only.",
            importance = NotificationManager.IMPORTANCE_DEFAULT,
            enableSound = false,
            enableVibration = true,
            vibrationPattern = longArrayOf(0, 120)
        ),
        ChannelSpec(
            id = "monitor_soft_mute",
            name = "Monitor Recovery (Muted)",
            description = "Silent recovery notifications.",
            importance = NotificationManager.IMPORTANCE_LOW,
            enableSound = false,
            enableVibration = false,
            vibrationPattern = null
        )
    )

    fun resolveChannelId(toneCategory: String, deliveryMode: String): String {
        val base = when (toneCategory.lowercase()) {
            "urgent" -> "monitor_urgent"
            "soft" -> "monitor_soft"
            else -> "monitor_standard"
        }
        return when (deliveryMode.lowercase()) {
            "vibrate" -> "${base}_vibrate"
            "mute" -> "${base}_mute"
            else -> base
        }
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        channelSpecs.forEach { spec ->
            val channel = NotificationChannel(spec.id, spec.name, spec.importance).apply {
                description = spec.description
                enableVibration(spec.enableVibration)
                if (spec.enableVibration && spec.vibrationPattern != null) {
                    vibrationPattern = spec.vibrationPattern
                }
                if (spec.enableSound) {
                    val soundUri = if (spec.useAlarmSound) {
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    } else {
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    }
                    setSound(soundUri, audioAttrs)
                } else {
                    setSound(null, null)
                }
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun showMonitorAlert(
        context: Context,
        incidentId: String,
        entityType: String,
        entityId: String,
        eventType: String,
        toneCategory: String,
        deliveryMode: String,
        title: String,
        body: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannels(context)
        val channelId = resolveChannelId(toneCategory, deliveryMode)
        val notifId = ("mon_${incidentId}_${eventType}").hashCode()

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_MONITOR, true)
        }
        val openPending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val priority = when (toneCategory.lowercase()) {
            "urgent" -> NotificationCompat.PRIORITY_MAX
            "soft" -> NotificationCompat.PRIORITY_LOW
            else -> NotificationCompat.PRIORITY_HIGH
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .setPriority(priority)

        val isDownEvent = eventType.lowercase() in setOf("down", "zone_down", "escalation")
        if (isDownEvent && incidentId.isNotBlank()) {
            val ackIntent = Intent(context, MonitorNotificationActionReceiver::class.java).apply {
                action = ACTION_ACK_INCIDENT
                putExtra(EXTRA_INCIDENT_ID, incidentId)
                putExtra(EXTRA_NOTIFICATION_ID, notifId)
            }
            val ackPending = PendingIntent.getBroadcast(
                context,
                notifId + 1,
                ackIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, context.getString(R.string.monitor_action_ack), ackPending)
        }

        if (isDownEvent && entityId.isNotBlank()) {
            val snzIntent = Intent(context, MonitorNotificationActionReceiver::class.java).apply {
                action = ACTION_SNOOZE_30M
                putExtra(EXTRA_ENTITY_TYPE, entityType)
                putExtra(EXTRA_ENTITY_ID, entityId)
                putExtra(EXTRA_NOTIFICATION_ID, notifId)
            }
            val snzPending = PendingIntent.getBroadcast(
                context,
                notifId + 2,
                snzIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, context.getString(R.string.monitor_action_snooze_30m), snzPending)
        }

        try {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked at runtime
        }
    }
}
