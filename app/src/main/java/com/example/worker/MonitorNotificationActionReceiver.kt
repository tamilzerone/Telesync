package com.example.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.example.TelePulseApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles quick Acknowledge and Snooze 30m taps directly from Monitor notifications,
 * falling back to the persistent offline queue if the device has no connectivity.
 */
class MonitorNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val notifId = intent.getIntExtra(MonitorNotificationHelper.EXTRA_NOTIFICATION_ID, 0)
        val app = context.applicationContext as? TelePulseApplication ?: return
        val repo = app.container.monitorRepository

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (action) {
                    MonitorNotificationHelper.ACTION_ACK_INCIDENT -> {
                        val incidentId = intent.getStringExtra(MonitorNotificationHelper.EXTRA_INCIDENT_ID).orEmpty()
                        if (incidentId.isNotBlank()) {
                            repo.acknowledgeIncident(incidentId)
                        }
                    }
                    MonitorNotificationHelper.ACTION_SNOOZE_30M -> {
                        val entityType = intent.getStringExtra(MonitorNotificationHelper.EXTRA_ENTITY_TYPE).orEmpty()
                        val entityId = intent.getStringExtra(MonitorNotificationHelper.EXTRA_ENTITY_ID).orEmpty()
                        if (entityType.isNotBlank() && entityId.isNotBlank()) {
                            repo.snoozeEntity(entityType, entityId, durationMinutes = 30, reason = "Snoozed from notification")
                        }
                    }
                }
                if (notifId != 0) {
                    NotificationManagerCompat.from(context).cancel(notifId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
