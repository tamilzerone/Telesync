package com.example.data.monitor

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.monitorDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "telepulse_monitor_prefs"
)

class MonitorPreferencesStore(private val context: Context) {

    companion object {
        const val DEFAULT_CLOUD_BASE_URL =
            "https://teleschedule-cloud-842147080119.asia-south1.run.app"
    }

    private object Keys {
        val BASE_URL = stringPreferencesKey("monitor_cloud_base_url")
        val CACHED_OVERVIEW_JSON = stringPreferencesKey("monitor_cached_overview_json")
        val OFFLINE_QUEUE_JSON = stringPreferencesKey("monitor_offline_queue_json")
    }

    val baseUrlFlow: Flow<String> = context.monitorDataStore.data.map { prefs ->
        prefs[Keys.BASE_URL]?.takeIf { it.startsWith("https://") } ?: DEFAULT_CLOUD_BASE_URL
    }

    val offlineQueueFlow: Flow<List<MonitorOfflineAction>> = context.monitorDataStore.data.map { prefs ->
        decodeQueue(prefs[Keys.OFFLINE_QUEUE_JSON].orEmpty())
    }

    suspend fun getBaseUrl(): String = baseUrlFlow.first()

    suspend fun saveBaseUrl(url: String) {
        val clean = url.trim().trimEnd('/')
        require(clean.startsWith("https://") && clean.length > 10) {
            "Cloud Monitor URL must start with https://"
        }
        context.monitorDataStore.edit { prefs ->
            prefs[Keys.BASE_URL] = clean
        }
    }

    suspend fun saveCachedOverviewJson(rawJson: String) {
        context.monitorDataStore.edit { prefs ->
            prefs[Keys.CACHED_OVERVIEW_JSON] = rawJson
        }
    }

    suspend fun getCachedOverviewJson(): String? =
        context.monitorDataStore.data.first()[Keys.CACHED_OVERVIEW_JSON]?.takeIf { it.isNotBlank() }

    suspend fun getOfflineQueue(): List<MonitorOfflineAction> = offlineQueueFlow.first()

    suspend fun enqueueOfflineAction(action: MonitorOfflineAction) {
        context.monitorDataStore.edit { prefs ->
            val current = decodeQueue(prefs[Keys.OFFLINE_QUEUE_JSON].orEmpty()).toMutableList()
            // Deduplicate idempotent actions targeting the same incident/entity
            current.removeAll { existing ->
                existing.type == action.type &&
                    existing.incidentId == action.incidentId &&
                    existing.entityType == action.entityType &&
                    existing.entityId == action.entityId &&
                    existing.snoozeId == action.snoozeId
            }
            current.add(action)
            prefs[Keys.OFFLINE_QUEUE_JSON] = encodeQueue(current.takeLast(100))
        }
    }

    suspend fun removeOfflineAction(actionId: String) {
        context.monitorDataStore.edit { prefs ->
            val updated = decodeQueue(prefs[Keys.OFFLINE_QUEUE_JSON].orEmpty())
                .filterNot { it.actionId == actionId }
            prefs[Keys.OFFLINE_QUEUE_JSON] = encodeQueue(updated)
        }
    }

    suspend fun clearCachedDataForSignOut() {
        context.monitorDataStore.edit { prefs ->
            prefs.remove(Keys.CACHED_OVERVIEW_JSON)
            prefs.remove(Keys.OFFLINE_QUEUE_JSON)
        }
    }

    private fun encodeQueue(items: List<MonitorOfflineAction>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("actionId", item.actionId)
                    put("type", item.type)
                    put("incidentId", item.incidentId)
                    put("entityType", item.entityType)
                    put("entityId", item.entityId)
                    put("durationMinutes", item.durationMinutes)
                    put("snoozeId", item.snoozeId)
                    put("reason", item.reason)
                    put("createdAtMs", item.createdAtMs)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeQueue(raw: String): List<MonitorOfflineAction> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        MonitorOfflineAction(
                            actionId = o.optString("actionId"),
                            type = o.optString("type"),
                            incidentId = o.optString("incidentId"),
                            entityType = o.optString("entityType"),
                            entityId = o.optString("entityId"),
                            durationMinutes = o.optInt("durationMinutes", 30),
                            snoozeId = o.optString("snoozeId"),
                            reason = o.optString("reason"),
                            createdAtMs = o.optLong("createdAtMs", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
