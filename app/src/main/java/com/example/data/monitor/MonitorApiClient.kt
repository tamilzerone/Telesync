package com.example.data.monitor

import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

class MonitorApiException(
    message: String,
    val statusCode: Int = 0
) : IOException(message)

class MonitorApiClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val restClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val sseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // Long-lived SSE stream
        .retryOnConnectionFailure(true)
        .build()

    private suspend fun requireIdToken(): String {
        val user = Firebase.auth.currentUser
            ?: throw MonitorApiException("Sign in with Google to access Monitor.", 401)
        val tokenResult = user.getIdToken(false).await()
        return tokenResult.token?.takeIf { it.isNotBlank() }
            ?: throw MonitorApiException("Unable to acquire authentication token.", 401)
    }

    private fun normalizeBaseUrl(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        if (!clean.startsWith("https://")) {
            throw MonitorApiException("Monitor server URL must use HTTPS.", 400)
        }
        return clean
    }

    suspend fun fetchOverviewRaw(baseUrl: String): Pair<MonitorOverview, String> = withContext(Dispatchers.IO) {
        val token = requireIdToken()
        val url = "${normalizeBaseUrl(baseUrl)}/api/monitor/overview"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        val body = executeJsonRequest(req)
        parseOverview(body) to body
    }

    suspend fun runCheckNow(baseUrl: String): JSONObject = withContext(Dispatchers.IO) {
        val token = requireIdToken()
        val url = "${normalizeBaseUrl(baseUrl)}/api/monitor/run-now"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .post("{}".toRequestBody(jsonMediaType))
            .build()
        JSONObject(executeJsonRequest(req))
    }

    suspend fun acknowledgeIncident(baseUrl: String, incidentId: String): JSONObject = withContext(Dispatchers.IO) {
        val token = requireIdToken()
        val safeId = incidentId.trim()
        val url = "${normalizeBaseUrl(baseUrl)}/api/monitor/incidents/$safeId/acknowledge"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .post("{}".toRequestBody(jsonMediaType))
            .build()
        JSONObject(executeJsonRequest(req))
    }

    suspend fun createSnooze(
        baseUrl: String,
        entityType: String,
        entityId: String,
        durationMinutes: Int,
        reason: String = ""
    ): JSONObject = withContext(Dispatchers.IO) {
        val token = requireIdToken()
        val url = "${normalizeBaseUrl(baseUrl)}/api/monitor/snoozes"
        val payload = JSONObject().apply {
            put("entityType", entityType)
            put("entityId", entityId)
            put("durationMinutes", durationMinutes.coerceIn(1, 10_080))
            if (reason.isNotBlank()) put("reason", reason.take(160))
        }
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
        JSONObject(executeJsonRequest(req))
    }

    suspend fun deleteSnooze(baseUrl: String, snoozeId: String): JSONObject = withContext(Dispatchers.IO) {
        val token = requireIdToken()
        val url = "${normalizeBaseUrl(baseUrl)}/api/monitor/snoozes/${snoozeId.trim()}"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .delete()
            .build()
        JSONObject(executeJsonRequest(req))
    }

    suspend fun saveSettings(baseUrl: String, settings: MonitorSettings): JSONObject = withContext(Dispatchers.IO) {
        val token = requireIdToken()
        val url = "${normalizeBaseUrl(baseUrl)}/api/monitor/settings"
        val payload = JSONObject().apply {
            put("timezone", settings.timezone)
            put("pollIntervalSeconds", settings.pollIntervalSeconds)
            put("escalationTimeoutMinutes", settings.escalationTimeoutMinutes)
            put("alertChatId", settings.alertChatId)
            put("escalationTargetChatId", settings.escalationTargetChatId)
            put("webhookUrl", settings.webhookUrl)
            put("discordWebhookUrl", settings.discordWebhookUrl)
            put("slackWebhookUrl", settings.slackWebhookUrl)
            put(
                "tones",
                JSONObject().apply {
                    put("urgent", settings.tones.urgent)
                    put("standard", settings.tones.standard)
                    put("soft", settings.tones.soft)
                    put("urgentMode", settings.tones.urgentMode)
                    put("standardMode", settings.tones.standardMode)
                    put("softMode", settings.tones.softMode)
                }
            )
            put(
                "permissions",
                JSONObject().apply {
                    put("acknowledgeRoles", JSONArray(settings.acknowledgeRoles))
                    put("maintenanceEditRoles", JSONArray(settings.maintenanceEditRoles))
                }
            )
        }
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
        JSONObject(executeJsonRequest(req))
    }

    suspend fun fetchReportSummary(
        baseUrl: String,
        fromMs: Long,
        toMs: Long,
        zoneId: String = "",
        routerId: String = "",
        entityType: String = "all"
    ): MonitorReportSummary = withContext(Dispatchers.IO) {
        val token = requireIdToken()
        val base = "${normalizeBaseUrl(baseUrl)}/api/monitor/reports/summary".toHttpUrlOrNull()
            ?: throw MonitorApiException("Invalid Monitor URL.", 400)
        val httpUrl = base.newBuilder().apply {
            addQueryParameter("from", fromMs.toString())
            addQueryParameter("to", toMs.toString())
            if (zoneId.isNotBlank()) addQueryParameter("zoneId", zoneId)
            if (routerId.isNotBlank()) addQueryParameter("routerId", routerId)
            if (entityType.isNotBlank()) addQueryParameter("entityType", entityType)
        }.build()

        val req = Request.Builder()
            .url(httpUrl)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        val raw = executeJsonRequest(req)
        parseReportSummary(raw)
    }

    /**
     * Streams live Monitor Server-Sent Events using `Authorization: Bearer <idToken>`.
     * Never places auth tokens in query parameters.
     */
    fun streamEvents(baseUrl: String): Flow<MonitorSseEvent> = callbackFlow {
        val cleanBase = normalizeBaseUrl(baseUrl)
        val token = requireIdToken()
        val req = Request.Builder()
            .url("$cleanBase/api/monitor/stream")
            .header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .get()
            .build()

        val call = sseClient.newCall(req)
        val thread = Thread {
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        close(MonitorApiException("SSE stream failed (HTTP ${response.code})", response.code))
                        return@use
                    }
                    val stream = response.body?.byteStream()
                    if (stream == null) {
                        close(MonitorApiException("Empty SSE stream body."))
                        return@use
                    }
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                        var currentEvent = "message"
                        val dataBuilder = StringBuilder()
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val l = line ?: break
                            when {
                                l.startsWith(":") -> Unit // Heartbeat comment
                                l.startsWith("event:") -> {
                                    currentEvent = l.removePrefix("event:").trim().ifBlank { "message" }
                                }
                                l.startsWith("data:") -> {
                                    if (dataBuilder.isNotEmpty()) dataBuilder.append('\n')
                                    dataBuilder.append(l.removePrefix("data:").trim())
                                }
                                l.isEmpty() -> {
                                    if (dataBuilder.isNotEmpty() || currentEvent == "connected") {
                                        trySend(MonitorSseEvent(currentEvent, dataBuilder.toString()))
                                    }
                                    currentEvent = "message"
                                    dataBuilder.setLength(0)
                                }
                            }
                        }
                    }
                    close()
                }
            } catch (e: Exception) {
                if (!call.isCanceled()) {
                    close(e)
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        awaitClose {
            call.cancel()
        }
    }

    private fun executeJsonRequest(request: Request): String {
        restClient.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val errMsg = try {
                    JSONObject(text).optString("error").ifBlank { "Request failed (${response.code})" }
                } catch (_: Exception) {
                    "Request failed (${response.code})"
                }
                throw MonitorApiException(errMsg, response.code)
            }
            return text.ifBlank { "{}" }
        }
    }

    fun parseOverview(rawJson: String): MonitorOverview {
        val root = JSONObject(rawJson)
        val permsJson = root.optJSONObject("permissions") ?: JSONObject()
        val permissions = MonitorPermissions(
            role = permsJson.optString("role", "owner"),
            canAcknowledge = permsJson.optBoolean("canAcknowledge", true),
            canEditMaintenance = permsJson.optBoolean("canEditMaintenance", true)
        )

        val setJson = root.optJSONObject("settings") ?: JSONObject()
        val tonesJson = setJson.optJSONObject("tones") ?: JSONObject()
        val setPermsJson = setJson.optJSONObject("permissions") ?: JSONObject()
        val settings = MonitorSettings(
            timezone = setJson.optString("timezone", "Asia/Kolkata"),
            pollIntervalSeconds = setJson.optInt("pollIntervalSeconds", 30),
            escalationTimeoutMinutes = setJson.optInt("escalationTimeoutMinutes", 10),
            alertChatId = setJson.optString("alertChatId", ""),
            escalationTargetChatId = setJson.optString("escalationTargetChatId", ""),
            webhookUrl = setJson.optString("webhookUrl", ""),
            discordWebhookUrl = setJson.optString("discordWebhookUrl", ""),
            slackWebhookUrl = setJson.optString("slackWebhookUrl", ""),
            tones = MonitorToneSettings(
                urgent = tonesJson.optString("urgent", "urgent_alarm"),
                standard = tonesJson.optString("standard", "standard_chime"),
                soft = tonesJson.optString("soft", "soft_ping"),
                urgentMode = tonesJson.optString("urgentMode", "sound"),
                standardMode = tonesJson.optString("standardMode", "sound"),
                softMode = tonesJson.optString("softMode", "sound")
            ),
            acknowledgeRoles = jsonStringList(setPermsJson.optJSONArray("acknowledgeRoles"), listOf("owner", "admin", "operator")),
            maintenanceEditRoles = jsonStringList(setPermsJson.optJSONArray("maintenanceEditRoles"), listOf("owner", "admin"))
        )

        val routers = buildList {
            val arr = root.optJSONArray("routers") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                add(
                    MonitorRouter(
                        id = r.optString("id"),
                        name = r.optString("name"),
                        host = r.optString("host"),
                        apiPort = r.optInt("apiPort", 443),
                        apiMode = r.optString("apiMode", "rest_https"),
                        username = r.optString("username"),
                        status = r.optString("status", "UNKNOWN"),
                        lastSeenAtMs = if (r.isNull("lastSeenAtMs")) null else r.optLong("lastSeenAtMs"),
                        lastError = r.optString("lastError", ""),
                        enabled = r.optBoolean("enabled", true)
                    )
                )
            }
        }

        val zoneNameById = mutableMapOf<String, String>()
        val zones = buildList {
            val arr = root.optJSONArray("zones") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val z = arr.optJSONObject(i) ?: continue
                val id = z.optString("id")
                val name = z.optString("name")
                val type = z.optString("type", "site")
                zoneNameById[id] = name
                add(
                    MonitorZoneItem(
                        id = id,
                        name = name,
                        type = type,
                        upstreamTargetId = z.optString("upstreamTargetId", ""),
                        muteWindowSeconds = z.optInt("muteWindowSeconds", 300),
                        zoneMuteThreshold = z.optInt("zoneMuteThreshold", 2),
                        recoveryGraceSeconds = z.optInt("recoveryGraceSeconds", 45),
                        live = parseLiveEntity(
                            obj = z,
                            entityType = "zone",
                            name = name,
                            subtitle = "Zone (${type.uppercase()})"
                        )
                    )
                )
            }
        }

        val targets = buildList {
            val arr = root.optJSONArray("targets") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                val zId = t.optString("zoneId", "")
                val zName = zoneNameById[zId].orEmpty()
                val subtitle = listOfNotNull(
                    t.optString("address").takeIf { it.isNotBlank() },
                    t.optString("protocol", "icmp").uppercase(),
                    t.optString("checkSource", "cloud"),
                    zName.takeIf { it.isNotBlank() }
                ).joinToString(" • ")
                add(parseLiveEntity(t, "target", t.optString("name"), subtitle))
            }
        }

        val pppSessions = buildList {
            val arr = root.optJSONArray("pppSessions") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val zId = p.optString("zoneId", "")
                val zName = zoneNameById[zId].orEmpty()
                val subtitle = listOfNotNull(
                    p.optString("remoteAddress").ifBlank { "Offline" },
                    p.optString("uptime").takeIf { it.isNotBlank() }?.let { "Up $it" },
                    zName.takeIf { it.isNotBlank() }
                ).joinToString(" • ")
                add(parseLiveEntity(p, "ppp", "PPP: ${p.optString("username")}", subtitle))
            }
        }

        val incidents = buildList {
            val arr = root.optJSONArray("incidents") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val inc = arr.optJSONObject(i) ?: continue
                add(
                    MonitorIncident(
                        id = inc.optString("id"),
                        entityType = inc.optString("entityType", "target"),
                        entityId = inc.optString("entityId"),
                        entityName = inc.optString("entityName"),
                        zoneId = inc.optString("zoneId", ""),
                        downAtMs = inc.optLong("downAtMs", 0L),
                        upAtMs = if (inc.isNull("upAtMs")) null else inc.optLong("upAtMs"),
                        durationSeconds = if (inc.isNull("durationSeconds")) null else inc.optLong("durationSeconds"),
                        muteReason = if (inc.isNull("muteReason")) null else inc.optString("muteReason").takeIf { it.isNotBlank() },
                        maintenanceActive = inc.optBoolean("maintenanceActive", false),
                        faultClassification = inc.optString("faultClassification", ""),
                        acknowledgedBy = if (inc.isNull("acknowledgedBy")) null else inc.optString("acknowledgedBy").takeIf { it.isNotBlank() },
                        acknowledgedAtMs = if (inc.isNull("acknowledgedAtMs")) null else inc.optLong("acknowledgedAtMs"),
                        escalatedAtMs = if (inc.isNull("escalatedAtMs")) null else inc.optLong("escalatedAtMs"),
                        status = inc.optString("status", "OPEN")
                    )
                )
            }
        }

        val alertEvents = buildList {
            val arr = root.optJSONArray("alertEvents") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val ev = arr.optJSONObject(i) ?: continue
                val payload = ev.optJSONObject("payload") ?: JSONObject()
                add(
                    MonitorAlertEvent(
                        id = ev.optString("id"),
                        incidentId = ev.optString("incidentId"),
                        entityType = ev.optString("entityType", "target"),
                        entityId = ev.optString("entityId"),
                        type = ev.optString("type", "down"),
                        sentAtMs = ev.optLong("sentAtMs", 0L),
                        channels = jsonStringList(ev.optJSONArray("channels"), emptyList()),
                        toneCategory = ev.optString("toneCategory", "standard"),
                        deliveryMode = ev.optString("deliveryMode", "sound"),
                        title = payload.optString("title", "${ev.optString("type").uppercase()}: ${ev.optString("entityId")}"),
                        text = payload.optString("text", "")
                    )
                )
            }
        }

        return MonitorOverview(
            serverTimeMs = root.optLong("serverTimeMs", System.currentTimeMillis()),
            timezone = root.optString("timezone", settings.timezone),
            permissions = permissions,
            settings = settings,
            routers = routers,
            zones = zones,
            targets = targets,
            pppSessions = pppSessions,
            incidents = incidents,
            alertEvents = alertEvents
        )
    }

    private fun parseLiveEntity(
        obj: JSONObject,
        entityType: String,
        name: String,
        subtitle: String
    ): MonitorLiveEntity {
        return MonitorLiveEntity(
            id = obj.optString("id"),
            entityType = entityType,
            name = name,
            subtitle = subtitle,
            zoneId = obj.optString("zoneId", if (entityType == "zone") obj.optString("id") else ""),
            routerId = obj.optString("routerId", ""),
            liveStatus = obj.optString("liveStatus", "UP"),
            displayStatus = obj.optString("displayStatus", "UP"),
            critical = obj.optBoolean("critical", false),
            maintenanceActive = obj.optBoolean("maintenanceActive", false),
            maintenanceWindowName = obj.optString("maintenanceWindowName", ""),
            snoozedUntilMs = if (obj.isNull("snoozedUntilMs")) null else obj.optLong("snoozedUntilMs"),
            snoozeId = if (obj.isNull("snoozeId")) null else obj.optString("snoozeId").takeIf { it.isNotBlank() },
            downSinceMs = if (obj.isNull("downSinceMs")) null else obj.optLong("downSinceMs"),
            downSinceFormatted = obj.optString("downSinceFormatted", ""),
            faultClassification = obj.optString("faultClassification", ""),
            lastDetail = obj.optString("lastDetail", ""),
            activeIncidentId = if (obj.isNull("activeIncidentId")) null else obj.optString("activeIncidentId").takeIf { it.isNotBlank() },
            acknowledgedBy = if (obj.isNull("acknowledgedBy")) null else obj.optString("acknowledgedBy").takeIf { it.isNotBlank() },
            acknowledgedAtMs = if (obj.isNull("acknowledgedAtMs")) null else obj.optLong("acknowledgedAtMs"),
            escalatedAtMs = if (obj.isNull("escalatedAtMs")) null else obj.optLong("escalatedAtMs"),
            muteReason = if (obj.isNull("muteReason")) null else obj.optString("muteReason").takeIf { it.isNotBlank() }
        )
    }

    private fun parseReportSummary(rawJson: String): MonitorReportSummary {
        val root = JSONObject(rawJson)
        val s = root.optJSONObject("summary") ?: root
        val range = s.optJSONObject("range") ?: JSONObject()
        val kpi = s.optJSONObject("summary") ?: JSONObject()

        val topNodes = buildList {
            val arr = s.optJSONArray("topNodes") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val n = arr.optJSONObject(i) ?: continue
                add(
                    MonitorReportNodeRow(
                        name = n.optString("name"),
                        entityType = n.optString("entityType", "target"),
                        incidentCount = n.optInt("incidentCount", 0),
                        totalDowntimeSeconds = n.optLong("totalDowntimeSeconds", 0L),
                        totalDowntimeFormatted = n.optString("totalDowntimeFormatted", "0d 0h 0m 0s"),
                        availabilityPct = n.optDouble("availabilityPct", 100.0)
                    )
                )
            }
        }

        val zones = buildList {
            val arr = s.optJSONArray("zones") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val z = arr.optJSONObject(i) ?: continue
                add(
                    MonitorReportZoneRow(
                        name = z.optString("name"),
                        type = z.optString("type", "site"),
                        incidentCount = z.optInt("incidentCount", 0),
                        affectedCount = z.optInt("affectedCount", 0),
                        totalDowntimeSeconds = z.optLong("totalDowntimeSeconds", 0L),
                        totalDowntimeFormatted = z.optString("totalDowntimeFormatted", "0d 0h 0m 0s"),
                        muteReasons = jsonStringList(z.optJSONArray("muteReasons"), emptyList()),
                        maintenanceActive = z.optBoolean("maintenanceActive", false)
                    )
                )
            }
        }

        val timeline = buildList {
            val tl = s.optJSONObject("timeline") ?: JSONObject()
            val labels = tl.optJSONArray("labels") ?: JSONArray()
            val counts = tl.optJSONArray("counts") ?: JSONArray()
            val len = minOf(labels.length(), counts.length())
            for (i in 0 until len) {
                add(
                    MonitorReportTimelinePoint(
                        label = labels.optString(i),
                        count = counts.optInt(i, 0)
                    )
                )
            }
        }

        return MonitorReportSummary(
            generatedAtFormatted = s.optString("generatedAtFormatted", ""),
            timezone = s.optString("timezone", "Asia/Kolkata"),
            fromFormatted = range.optString("fromFormatted", ""),
            toFormatted = range.optString("toFormatted", ""),
            totalNodes = kpi.optInt("totalNodes", 0),
            totalZones = kpi.optInt("totalZones", 0),
            totalIncidents = kpi.optInt("totalIncidents", 0),
            openIncidents = kpi.optInt("openIncidents", 0),
            maintenanceIncidents = kpi.optInt("maintenanceIncidents", 0),
            avgAvailabilityPct = kpi.optDouble("avgAvailabilityPct", 100.0),
            totalDowntimeFormatted = kpi.optString("totalDowntimeFormatted", "0d 0h 0m 0s"),
            topNodes = topNodes,
            zones = zones,
            timeline = timeline
        )
    }

    private fun jsonStringList(arr: JSONArray?, fallback: List<String>): List<String> {
        if (arr == null) return fallback
        return buildList {
            for (i in 0 until arr.length()) {
                val v = arr.optString(i).trim()
                if (v.isNotEmpty()) add(v)
            }
        }
    }
}
