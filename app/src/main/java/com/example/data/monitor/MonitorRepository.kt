package com.example.data.monitor

import kotlinx.coroutines.flow.Flow
import java.io.IOException
import java.util.UUID

sealed class MonitorActionOutcome {
    data class Synced(val message: String) : MonitorActionOutcome()
    data class QueuedOffline(val message: String) : MonitorActionOutcome()
    data class Failed(val error: String) : MonitorActionOutcome()
}

class MonitorRepository(
    val preferences: MonitorPreferencesStore,
    private val apiClient: MonitorApiClient = MonitorApiClient()
) {
    val baseUrlFlow: Flow<String> = preferences.baseUrlFlow
    val offlineQueueFlow: Flow<List<MonitorOfflineAction>> = preferences.offlineQueueFlow

    suspend fun loadCachedOverview(): MonitorOverview? {
        val raw = preferences.getCachedOverviewJson() ?: return null
        return try {
            apiClient.parseOverview(raw)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchLiveOverview(): Result<MonitorOverview> = runCatching {
        val baseUrl = preferences.getBaseUrl()
        val (overview, raw) = apiClient.fetchOverviewRaw(baseUrl)
        preferences.saveCachedOverviewJson(raw)
        overview
    }

    suspend fun runCheckNow(): Result<String> = runCatching {
        val baseUrl = preferences.getBaseUrl()
        val res = apiClient.runCheckNow(baseUrl)
        val targets = res.optInt("targetsChecked", 0)
        val ppp = res.optInt("pppChecked", 0)
        val alerts = res.optInt("alertsSent", 0)
        "Checked $targets targets & $ppp PPP ($alerts alerts)"
    }

    suspend fun acknowledgeIncident(incidentId: String): MonitorActionOutcome {
        val baseUrl = preferences.getBaseUrl()
        return try {
            apiClient.acknowledgeIncident(baseUrl, incidentId)
            MonitorActionOutcome.Synced("Incident acknowledged & synced across all sessions.")
        } catch (e: MonitorApiException) {
            if (e.statusCode in 400..499) {
                MonitorActionOutcome.Failed(e.message ?: "Acknowledge rejected.")
            } else {
                enqueueAck(incidentId)
            }
        } catch (_: IOException) {
            enqueueAck(incidentId)
        }
    }

    private suspend fun enqueueAck(incidentId: String): MonitorActionOutcome {
        preferences.enqueueOfflineAction(
            MonitorOfflineAction(
                actionId = "ack_${UUID.randomUUID()}",
                type = "ACKNOWLEDGE",
                incidentId = incidentId
            )
        )
        return MonitorActionOutcome.QueuedOffline("Offline — Acknowledge queued and will sync on reconnect.")
    }

    suspend fun snoozeEntity(
        entityType: String,
        entityId: String,
        durationMinutes: Int,
        reason: String = ""
    ): MonitorActionOutcome {
        val baseUrl = preferences.getBaseUrl()
        return try {
            apiClient.createSnooze(baseUrl, entityType, entityId, durationMinutes, reason)
            MonitorActionOutcome.Synced("Snoozed for ${durationMinutes}m.")
        } catch (e: MonitorApiException) {
            if (e.statusCode in 400..499) {
                MonitorActionOutcome.Failed(e.message ?: "Snooze failed.")
            } else {
                enqueueSnooze(entityType, entityId, durationMinutes, reason)
            }
        } catch (_: IOException) {
            enqueueSnooze(entityType, entityId, durationMinutes, reason)
        }
    }

    private suspend fun enqueueSnooze(
        entityType: String,
        entityId: String,
        durationMinutes: Int,
        reason: String
    ): MonitorActionOutcome {
        preferences.enqueueOfflineAction(
            MonitorOfflineAction(
                actionId = "snz_${UUID.randomUUID()}",
                type = "SNOOZE",
                entityType = entityType,
                entityId = entityId,
                durationMinutes = durationMinutes,
                reason = reason
            )
        )
        return MonitorActionOutcome.QueuedOffline("Offline — Snooze (${durationMinutes}m) queued for reconnect.")
    }

    suspend fun clearSnooze(snoozeId: String): MonitorActionOutcome {
        val baseUrl = preferences.getBaseUrl()
        return try {
            apiClient.deleteSnooze(baseUrl, snoozeId)
            MonitorActionOutcome.Synced("Snooze cleared.")
        } catch (e: MonitorApiException) {
            if (e.statusCode in 400..499) {
                MonitorActionOutcome.Failed(e.message ?: "Unable to clear snooze.")
            } else {
                enqueueClearSnooze(snoozeId)
            }
        } catch (_: IOException) {
            enqueueClearSnooze(snoozeId)
        }
    }

    private suspend fun enqueueClearSnooze(snoozeId: String): MonitorActionOutcome {
        preferences.enqueueOfflineAction(
            MonitorOfflineAction(
                actionId = "unsnz_${UUID.randomUUID()}",
                type = "CLEAR_SNOOZE",
                snoozeId = snoozeId
            )
        )
        return MonitorActionOutcome.QueuedOffline("Offline — Unsnooze queued for reconnect.")
    }

    /**
     * Replays queued offline Acknowledge / Snooze actions idempotently in FIFO order.
     * Returns count of actions successfully flushed.
     */
    suspend fun flushOfflineQueue(): Int {
        val queue = preferences.getOfflineQueue()
        if (queue.isEmpty()) return 0
        val baseUrl = preferences.getBaseUrl()
        var flushed = 0
        for (action in queue) {
            try {
                when (action.type) {
                    "ACKNOWLEDGE" -> apiClient.acknowledgeIncident(baseUrl, action.incidentId)
                    "SNOOZE" -> apiClient.createSnooze(
                        baseUrl,
                        action.entityType,
                        action.entityId,
                        action.durationMinutes,
                        action.reason
                    )
                    "CLEAR_SNOOZE" -> apiClient.deleteSnooze(baseUrl, action.snoozeId)
                }
                preferences.removeOfflineAction(action.actionId)
                flushed++
            } catch (e: MonitorApiException) {
                // Drop permanently invalid 4xx items (e.g., deleted/resolved resource); keep 5xx/network errors
                if (e.statusCode in 400..499) {
                    preferences.removeOfflineAction(action.actionId)
                } else {
                    break
                }
            } catch (_: IOException) {
                break
            }
        }
        return flushed
    }

    suspend fun saveSettings(settings: MonitorSettings): Result<Unit> = runCatching {
        val baseUrl = preferences.getBaseUrl()
        apiClient.saveSettings(baseUrl, settings)
        Unit
    }

    suspend fun fetchReportSummary(
        fromMs: Long,
        toMs: Long,
        zoneId: String = "",
        routerId: String = "",
        entityType: String = "all"
    ): Result<MonitorReportSummary> = runCatching {
        val baseUrl = preferences.getBaseUrl()
        apiClient.fetchReportSummary(baseUrl, fromMs, toMs, zoneId, routerId, entityType)
    }

    suspend fun streamEventsFlow(): Flow<MonitorSseEvent> {
        val baseUrl = preferences.getBaseUrl()
        return apiClient.streamEvents(baseUrl)
    }
}
