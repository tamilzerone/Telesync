package com.example.webpanel

import android.content.Context
import android.util.Base64
import com.example.data.cloud.BillingConfig
import com.example.data.cloud.DefaultSubscriptionCatalog
import com.example.data.cloud.PaymentGatewayManager
import com.example.data.cloud.PaymentGatewayType
import com.example.data.cloud.PaymentOrder
import com.example.data.cloud.PaymentOrderStatus
import com.example.data.cloud.SubscriptionPlan
import com.example.data.cloud.SubscriptionRepository
import com.example.data.cloud.SubscriptionStatus
import com.example.data.cloud.UserGroup
import com.example.data.cloud.UserSubscription
import com.example.data.export.ManualPdfBuilder
import com.example.data.local.AppDatabase
import com.example.data.local.BotConfigStore
import com.example.data.local.DeliveryLogEntity
import com.example.data.local.HolidayDateEntity
import com.example.data.local.MessageTemplateEntity
import com.example.data.local.ReminderScheduleEntity
import com.example.data.local.TeamMemberEntity
import com.example.data.local.TelegramGroupEntity
import com.example.data.model.DeliveryStatus
import com.example.data.model.IntervalUnit
import com.example.data.model.IsoWeekday
import com.example.data.model.ScheduleType
import com.example.data.model.ScheduleUtils
import com.example.data.model.TelegramParseMode
import com.example.data.repository.BroadcastTarget
import com.example.data.repository.OfficeOpsSyncManager
import com.example.data.repository.TelegramApiResult
import com.example.data.repository.TelegramRepository
import com.example.widget.TelePulseWidgetProvider
import com.example.worker.ReminderScheduler
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Embedded LAN HTTP/1.1 server allowing office admins to manage TelePulse from a PC browser
 * over the same Wi-Fi network (or USB adb port forwarding).
 *
 * Security controls:
 * - Cryptographically random 6-digit Access PIN rotated on start or user request
 * - Constant-time PIN check + 30-second brute-force lockout after 5 consecutive failures
 * - 256-bit Bearer session tokens held in memory with 8-hour expiry (no wildcard CORS)
 * - Bot Token is NEVER returned in any API response
 * - Strict 64 KB request body cap, 10s socket timeout, and full input validation on mutations
 */
class WebPanelServer(
    private val context: Context,
    private val database: AppDatabase,
    private val botConfigStore: BotConfigStore,
    private val telegramRepository: TelegramRepository,
    private val reminderScheduler: ReminderScheduler,
    private val officeOpsSyncManager: OfficeOpsSyncManager,
    private val subscriptionRepository: SubscriptionRepository,
    private val paymentGatewayManager: PaymentGatewayManager,
    private val moshi: Moshi
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val secureRandom = SecureRandom()

    private val _state = MutableStateFlow(WebPanelState())
    val state: StateFlow<WebPanelState> = _state.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val activeSessions = ConcurrentHashMap<String, Long>()
    private val pinLock = Any()
    @Volatile
    private var currentPin: String = ""
    @Volatile
    private var failedPinAttempts: Int = 0
    @Volatile
    private var lockoutUntilMillis: Long = 0L

    // Separate Admin Web Portal (/admin) credentials & sessions
    private val adminSessions = ConcurrentHashMap<String, Long>()
    private val adminPinLock = Any()
    @Volatile
    private var currentAdminPin: String = ""
    @Volatile
    private var failedAdminPinAttempts: Int = 0
    @Volatile
    private var adminLockoutUntilMillis: Long = 0L

    // One-time PayU auto-post HTML launch cache (token -> Pair(html, expiresAtMs))
    private val payuLaunchCache = ConcurrentHashMap<String, Pair<String, Long>>()

    private val loginReqAdapter = moshi.adapter(PinLoginRequest::class.java)
    private val loginRespAdapter = moshi.adapter(PinLoginResponse::class.java)
    private val actionRespAdapter = moshi.adapter(WebActionResponse::class.java)
    private val dashboardAdapter = moshi.adapter(WebDashboardDto::class.java)
    private val scheduleUpsertAdapter = moshi.adapter(WebScheduleUpsertRequest::class.java)
    private val scheduleToggleAdapter = moshi.adapter(WebScheduleToggleRequest::class.java)
    private val pauseAdapter = moshi.adapter(WebPauseRequest::class.java)
    private val configUpdateAdapter = moshi.adapter(WebConfigUpdateRequest::class.java)
    private val recipientAdapter = moshi.adapter(WebRecipientRequest::class.java)
    private val templateAdapter = moshi.adapter(WebTemplateRequest::class.java)
    private val holidayAdapter = moshi.adapter(WebHolidayRequest::class.java)
    private val rosterAdapter = moshi.adapter(WebRosterRequest::class.java)
    private val rosterToggleAdapter = moshi.adapter(WebRosterToggleRequest::class.java)
    private val nudgeAdapter = moshi.adapter(WebNudgeRequest::class.java)
    private val summaryAdapter = moshi.adapter(WebSummaryRequest::class.java)
    private val broadcastReqAdapter = moshi.adapter(WebBroadcastRequest::class.java)
    private val broadcastRespAdapter = moshi.adapter(WebBroadcastResponse::class.java)
    private val subOverviewAdapter = moshi.adapter(WebSubscriptionOverviewDto::class.java)
    private val checkoutReqAdapter = moshi.adapter(WebCheckoutRequest::class.java)
    private val checkoutRespAdapter = moshi.adapter(WebCheckoutResponse::class.java)
    private val submitRefAdapter = moshi.adapter(WebSubmitPaymentRefRequest::class.java)
    private val adminDashAdapter = moshi.adapter(WebAdminDashboardDto::class.java)
    private val adminUpdateUserAdapter = moshi.adapter(WebAdminUpdateUserRequest::class.java)
    private val adminOrderActionAdapter = moshi.adapter(WebAdminOrderActionRequest::class.java)
    private val adminSavePlanAdapter = moshi.adapter(WebAdminSavePlanRequest::class.java)
    private val adminSaveBillingAdapter = moshi.adapter(WebAdminSaveBillingConfigRequest::class.java)
    private val adminSaveGroupAdapter = moshi.adapter(WebAdminSaveUserGroupRequest::class.java)
    private val adminAssignGroupAdapter = moshi.adapter(WebAdminAssignGroupRequest::class.java)
    private val adminApplyGroupAdapter = moshi.adapter(WebAdminApplyGroupRequest::class.java)

    @Synchronized
    fun start(preferredPort: Int = DEFAULT_PORT): WebPanelState {
        if (serverSocket != null && serverSocket?.isClosed == false) {
            return _state.value
        }

        val boundSocket = bindAvailablePort(preferredPort)
        if (boundSocket == null) {
            val errState = WebPanelState(
                isRunning = false,
                errorMessage = "Could not bind a local port ($preferredPort–${preferredPort + 10})."
            )
            _state.value = errState
            return errState
        }

        serverSocket = boundSocket
        currentPin = generatePin()
        currentAdminPin = generatePin()
        activeSessions.clear()
        adminSessions.clear()
        payuLaunchCache.clear()
        failedPinAttempts = 0
        lockoutUntilMillis = 0L
        failedAdminPinAttempts = 0
        adminLockoutUntilMillis = 0L

        val hostIp = resolveLocalIpv4Address()
        val port = boundSocket.localPort
        val runningState = WebPanelState(
            isRunning = true,
            url = "http://$hostIp:$port",
            hostIp = hostIp,
            port = port,
            accessPin = currentPin,
            adminAccessPin = currentAdminPin,
            activeSessionCount = 0,
            adminSessionCount = 0,
            errorMessage = null
        )
        _state.value = runningState

        acceptJob = scope.launch {
            while (isActive && !boundSocket.isClosed) {
                try {
                    val client = boundSocket.accept()
                    launch { handleClientSocket(client) }
                } catch (_: SocketException) {
                    break
                } catch (_: Exception) {
                    // Ignore transient socket accept errors while server stays running
                }
            }
        }
        return runningState
    }

    @Synchronized
    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
            // Ignore
        }
        serverSocket = null
        activeSessions.clear()
        adminSessions.clear()
        payuLaunchCache.clear()
        currentPin = ""
        currentAdminPin = ""
        _state.value = WebPanelState(isRunning = false)
    }

    @Synchronized
    fun regeneratePin(): String {
        val newPin = generatePin()
        currentPin = newPin
        activeSessions.clear()
        failedPinAttempts = 0
        lockoutUntilMillis = 0L
        _state.value = _state.value.copy(
            accessPin = newPin,
            activeSessionCount = 0
        )
        return newPin
    }

    @Synchronized
    fun regenerateAdminPin(): String {
        val newPin = generatePin()
        currentAdminPin = newPin
        adminSessions.clear()
        failedAdminPinAttempts = 0
        adminLockoutUntilMillis = 0L
        _state.value = _state.value.copy(
            adminAccessPin = newPin,
            adminSessionCount = 0
        )
        return newPin
    }

    @Synchronized
    fun disconnectAllSessions() {
        activeSessions.clear()
        adminSessions.clear()
        _state.value = _state.value.copy(activeSessionCount = 0, adminSessionCount = 0)
    }

    private fun bindAvailablePort(startPort: Int): ServerSocket? {
        for (port in startPort..(startPort + 10)) {
            try {
                return ServerSocket(port).apply { reuseAddress = true }
            } catch (_: Exception) {
                // Try next port
            }
        }
        return null
    }

    private fun generatePin(): String {
        val num = secureRandom.nextInt(1_000_000)
        return num.toString().padStart(6, '0')
    }

    private fun generateSessionToken(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun pruneExpiredSessions() {
        val now = System.currentTimeMillis()
        activeSessions.entries.removeIf { it.value < now }
        adminSessions.entries.removeIf { it.value < now }
        payuLaunchCache.entries.removeIf { it.value.second < now }
        val userCount = activeSessions.size
        val adminCount = adminSessions.size
        if (_state.value.activeSessionCount != userCount || _state.value.adminSessionCount != adminCount) {
            _state.value = _state.value.copy(activeSessionCount = userCount, adminSessionCount = adminCount)
        }
    }

    private fun isAuthorized(headers: Map<String, String>): Boolean {
        pruneExpiredSessions()
        val authHeader = headers["authorization"].orEmpty()
        if (!authHeader.startsWith("Bearer ", ignoreCase = true)) return false
        val token = authHeader.substring(7).trim()
        val expiresAt = activeSessions[token] ?: return false
        return expiresAt >= System.currentTimeMillis()
    }

    private fun isAdminAuthorized(headers: Map<String, String>): Boolean {
        pruneExpiredSessions()
        val authHeader = headers["authorization"].orEmpty()
        if (!authHeader.startsWith("Bearer ", ignoreCase = true)) return false
        val token = authHeader.substring(7).trim()
        val expiresAt = adminSessions[token] ?: return false
        return expiresAt >= System.currentTimeMillis()
    }

    private suspend fun handleClientSocket(socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = SOCKET_TIMEOUT_MS
                val input = BufferedInputStream(client.getInputStream())
                val output = client.getOutputStream()

                val req = readHttpRequest(input) ?: return
                if (req.bodyTooLarge) {
                    writeJson(output, 413, "Payload Too Large", actionRespAdapter.toJson(WebActionResponse(false, "Request body exceeds 64 KB limit.")))
                    return
                }

                routeRequest(req, output)
            } catch (_: Exception) {
                // Client disconnected or malformed request
            }
        }
    }

    private data class HttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String,
        val bodyTooLarge: Boolean = false
    )

    private fun readHttpRequest(input: BufferedInputStream): HttpRequest? {
        val headerBytes = ByteArrayOutputStream()
        var matched = 0
        while (headerBytes.size() < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) return null
            headerBytes.write(b)
            matched = when {
                matched == 0 && b == '\r'.code -> 1
                matched == 1 && b == '\n'.code -> 2
                matched == 2 && b == '\r'.code -> 3
                matched == 3 && b == '\n'.code -> 4
                b == '\r'.code -> 1
                else -> 0
            }
            if (matched == 4) break
        }
        val headerText = headerBytes.toString(StandardCharsets.ISO_8859_1.name())
        val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null

        val requestLine = lines[0].split(" ")
        if (requestLine.size < 2) return null
        val method = requestLine[0].uppercase()
        val rawPath = requestLine[1].substringBefore("?")

        val headers = mutableMapOf<String, String>()
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                val key = lines[i].substring(0, idx).trim().lowercase()
                val value = lines[i].substring(idx + 1).trim()
                headers[key] = value
            }
        }

        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
        if (contentLength > MAX_BODY_BYTES) {
            return HttpRequest(method, rawPath, headers, "", bodyTooLarge = true)
        }

        val body = if (contentLength > 0) {
            val buf = ByteArray(contentLength)
            var offset = 0
            while (offset < contentLength) {
                val read = input.read(buf, offset, contentLength - offset)
                if (read <= 0) break
                offset += read
            }
            String(buf, 0, offset, StandardCharsets.UTF_8)
        } else {
            ""
        }

        return HttpRequest(method, rawPath, headers, body)
    }

    private suspend fun routeRequest(req: HttpRequest, output: OutputStream) {
        // 1. Public User Web Console HTML page
        if (req.method == "GET" && (req.path == "/" || req.path == "/index.html")) {
            writeHtml(output, WebPanelHtml.INDEX_HTML)
            return
        }

        // 1b. Separate Standalone Admin Web Portal HTML page
        if (req.method == "GET" && (req.path == "/admin" || req.path == "/admin/")) {
            writeHtml(output, WebAdminHtml.ADMIN_HTML)
            return
        }

        // 1c. One-time PayU auto-post HTML checkout redirect (unguessable 256-bit token, 10m TTL)
        if (req.method == "GET" && req.path.startsWith("/payu-launch/")) {
            pruneExpiredSessions()
            val launchToken = req.path.removePrefix("/payu-launch/").trim()
            val entry = payuLaunchCache.remove(launchToken)
            if (entry == null || entry.second < System.currentTimeMillis()) {
                writeJson(output, 404, "Not Found", actionRespAdapter.toJson(WebActionResponse(false, "PayU checkout session expired. Please initiate checkout again.")))
                return
            }
            writePayuLaunchHtml(output, entry.first)
            return
        }

        // 2. Separate Admin Web Portal PIN login & /api/admin/* endpoints
        if (req.method == "POST" && req.path == "/api/admin/login") {
            handleAdminLogin(req.body, output)
            return
        }
        if (req.path.startsWith("/api/admin/")) {
            handleAdminRoute(req, output)
            return
        }

        // 3. User PIN login endpoint
        if (req.method == "POST" && req.path == "/api/login") {
            handleLogin(req.body, output)
            return
        }

        // 4. All other /api/* endpoints require a valid User Bearer session token
        if (!req.path.startsWith("/api/")) {
            writeJson(output, 404, "Not Found", actionRespAdapter.toJson(WebActionResponse(false, "Not found")))
            return
        }
        if (!isAuthorized(req.headers)) {
            writeJson(output, 401, "Unauthorized", actionRespAdapter.toJson(WebActionResponse(false, "Authentication required. Unlock with the 6-digit PIN.")))
            return
        }

        try {
            // Routes always allowed for authenticated users (even on Free Trial / expired plan so they can subscribe)
            when {
                req.method == "POST" && req.path == "/api/logout" -> {
                    val authHeader = req.headers["authorization"].orEmpty()
                    if (authHeader.startsWith("Bearer ", ignoreCase = true)) {
                        activeSessions.remove(authHeader.substring(7).trim())
                        pruneExpiredSessions()
                    }
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Session locked")))
                    return
                }

                req.method == "GET" && req.path == "/api/dashboard" -> {
                    val dto = buildDashboardDto()
                    writeJson(output, 200, "OK", dashboardAdapter.toJson(dto))
                    return
                }

                req.method == "GET" && req.path == "/api/manual.pdf" -> {
                    val images = ManualPdfBuilder.loadImagesFromResources(context)
                    val pdfBytes = ManualPdfBuilder.buildManualPdf(images)
                    writePdf(output, pdfBytes, "TelePulse_User_Manual_ZERONE_Tech.pdf")
                    return
                }

                req.method == "GET" && req.path == "/api/subscription/overview" -> {
                    handleUserSubscriptionOverview(output)
                    return
                }

                req.method == "POST" && req.path == "/api/subscription/checkout" -> {
                    handleUserWebCheckout(req.body, output)
                    return
                }

                req.method == "POST" && req.path == "/api/subscription/submit-ref" -> {
                    handleUserWebSubmitRef(req.body, output)
                    return
                }
            }

            // Enforce active Cloud Subscription Web Panel entitlement for all operational mutations
            val activeSubSummary = fetchCurrentUserSubscriptionSummary()
            if (!activeSubSummary.webAccessEnabled && !activeSubSummary.isAdmin) {
                writeJson(
                    output,
                    403,
                    "Forbidden",
                    actionRespAdapter.toJson(
                        WebActionResponse(
                            false,
                            "PC Web Panel access requires an active Pro or Business subscription (${activeSubSummary.planName} is ${activeSubSummary.status}). Upgrade in the Subscription & Plans tab."
                        )
                    )
                )
                return
            }

            when {
                req.method == "POST" && req.path == "/api/scheduler/pause" -> {
                    val payload = pauseAdapter.fromJson(req.body)
                    if (payload == null) {
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid pause payload")))
                        return
                    }
                    botConfigStore.setSchedulerPaused(payload.paused)
                    if (payload.paused) {
                        reminderScheduler.pauseAllSchedules()
                    } else {
                        val enabled = database.reminderScheduleDao().getAllEnabled()
                        val holidays = database.holidayDateDao().getAllSnapshot().map { it.dateIso }.toSet()
                        reminderScheduler.resumeAllSchedules(enabled, holidays)
                    }
                    TelePulseWidgetProvider.requestUpdate(context)
                    writeJson(
                        output, 200, "OK",
                        actionRespAdapter.toJson(
                            WebActionResponse(true, if (payload.paused) "Background scheduler paused" else "Background scheduler resumed")
                        )
                    )
                }

                req.method == "POST" && req.path == "/api/schedules" -> handleUpsertSchedule(req.body, output)

                req.method == "POST" && req.path.matches(Regex("^/api/schedules/\\d+/toggle$")) -> {
                    val id = extractId(req.path)
                    val payload = scheduleToggleAdapter.fromJson(req.body)
                    val entity = database.reminderScheduleDao().getById(id)
                    if (payload == null || entity == null) {
                        writeJson(output, 404, "Not Found", actionRespAdapter.toJson(WebActionResponse(false, "Schedule not found")))
                        return
                    }
                    val updatedEntity = entity.copy(isEnabled = payload.enabled)
                    database.reminderScheduleDao().setEnabled(id, payload.enabled)
                    val config = botConfigStore.getConfig()
                    val holidays = database.holidayDateDao().getAllSnapshot().map { it.dateIso }.toSet()
                    reminderScheduler.syncSchedule(updatedEntity, config.isSchedulerPaused, holidays)
                    TelePulseWidgetProvider.requestUpdate(context)
                    Firebase.auth.currentUser?.uid?.let { uid ->
                        subscriptionRepository.upsertCloudSchedule(uid, updatedEntity)
                    }
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, if (payload.enabled) "Schedule enabled & synced to cloud" else "Schedule paused & synced to cloud")))
                }

                req.method == "POST" && req.path.matches(Regex("^/api/schedules/\\d+/send$")) -> {
                    val id = extractId(req.path)
                    val entity = database.reminderScheduleDao().getById(id)
                    if (entity == null) {
                        writeJson(output, 404, "Not Found", actionRespAdapter.toJson(WebActionResponse(false, "Schedule not found")))
                        return
                    }
                    reminderScheduler.triggerImmediateDispatch(id)
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Immediate dispatch queued for \"${entity.title}\"")))
                }

                req.method == "POST" && req.path.matches(Regex("^/api/schedules/\\d+/skip$")) -> {
                    val id = extractId(req.path)
                    val entity = database.reminderScheduleDao().getById(id)
                    if (entity == null) {
                        writeJson(output, 404, "Not Found", actionRespAdapter.toJson(WebActionResponse(false, "Schedule not found")))
                        return
                    }
                    val nextSkip = !entity.skipNextRun
                    database.reminderScheduleDao().setSkipNextRun(id, nextSkip)
                    TelePulseWidgetProvider.requestUpdate(context)
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, if (nextSkip) "Next run will be skipped once" else "Skip cleared")))
                }

                req.method == "DELETE" && req.path.matches(Regex("^/api/schedules/\\d+$")) -> {
                    val id = extractId(req.path)
                    reminderScheduler.cancelSchedule(id)
                    database.reminderScheduleDao().deleteById(id)
                    TelePulseWidgetProvider.requestUpdate(context)
                    Firebase.auth.currentUser?.uid?.let { uid ->
                        subscriptionRepository.deleteCloudSchedule(uid, id)
                    }
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Schedule deleted from device & cloud")))
                }

                req.method == "POST" && req.path == "/api/broadcast" -> {
                    val sub = fetchCurrentUserSubscriptionSummary()
                    if (!sub.isAdmin && !sub.broadcastEnabled) {
                        writeJson(output, 403, "Forbidden", broadcastRespAdapter.toJson(WebBroadcastResponse(false, "Multi-Group Broadcast is disabled for your User Group (${sub.userGroupName}). Contact Admin.")))
                        return
                    }
                    handleBroadcast(req.body, output)
                }

                req.method == "POST" && req.path == "/api/ops/sync" -> {
                    val sub = fetchCurrentUserSubscriptionSummary()
                    if (!sub.isAdmin && !sub.reportsPollsEnabled) {
                        writeJson(output, 403, "Forbidden", actionRespAdapter.toJson(WebActionResponse(false, "Reports & Polls are disabled for your User Group (${sub.userGroupName}).")))
                        return
                    }
                    handleOpsSync(output)
                }
                req.method == "POST" && req.path == "/api/ops/nudge" -> {
                    val sub = fetchCurrentUserSubscriptionSummary()
                    if (!sub.isAdmin && !sub.reportsPollsEnabled) {
                        writeJson(output, 403, "Forbidden", actionRespAdapter.toJson(WebActionResponse(false, "Reports & Polls are disabled for your User Group (${sub.userGroupName}).")))
                        return
                    }
                    handleOpsNudge(req.body, output)
                }
                req.method == "POST" && req.path == "/api/ops/summary" -> {
                    val sub = fetchCurrentUserSubscriptionSummary()
                    if (!sub.isAdmin && !sub.reportsPollsEnabled) {
                        writeJson(output, 403, "Forbidden", actionRespAdapter.toJson(WebActionResponse(false, "Reports & Polls are disabled for your User Group (${sub.userGroupName}).")))
                        return
                    }
                    handleOpsSummary(req.body, output)
                }

                req.method == "POST" && req.path == "/api/roster" -> handleSaveRosterMember(req.body, output)
                req.method == "POST" && req.path.matches(Regex("^/api/roster/\\d+/toggle$")) -> {
                    val id = extractId(req.path)
                    val payload = rosterToggleAdapter.fromJson(req.body)
                    if (payload == null) {
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid toggle payload")))
                        return
                    }
                    database.teamMemberDao().setActive(id, payload.active)
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, if (payload.active) "Member activated" else "Member paused")))
                }
                req.method == "DELETE" && req.path.matches(Regex("^/api/roster/\\d+$")) -> {
                    database.teamMemberDao().deleteById(extractId(req.path))
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Team member removed")))
                }

                req.method == "DELETE" && req.path.startsWith("/api/polls/") -> {
                    val encodedPollId = req.path.removePrefix("/api/polls/").trim()
                    val pollId = try {
                        URLDecoder.decode(encodedPollId, StandardCharsets.UTF_8.name())
                    } catch (_: Exception) {
                        encodedPollId
                    }
                    if (pollId.isBlank() || pollId.length > 128) {
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid poll ID")))
                        return
                    }
                    database.pollRecordDao().deleteById(pollId)
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Poll record removed")))
                }

                req.method == "DELETE" && req.path == "/api/acks" -> {
                    database.ackRecordDao().clearAll()
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Cleared recorded button acknowledgements")))
                }

                req.method == "DELETE" && req.path == "/api/reports" -> {
                    database.collectedReportDao().clearAll()
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Cleared collected team reports")))
                }

                req.method == "POST" && req.path == "/api/groups" -> handleSaveRecipient(req.body, output)
                req.method == "DELETE" && req.path.matches(Regex("^/api/groups/\\d+$")) -> {
                    database.telegramGroupDao().deleteById(extractId(req.path))
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Recipient removed")))
                }

                req.method == "POST" && req.path == "/api/templates" -> handleSaveTemplate(req.body, output)
                req.method == "DELETE" && req.path.matches(Regex("^/api/templates/\\d+$")) -> {
                    database.messageTemplateDao().deleteById(extractId(req.path))
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Template deleted")))
                }

                req.method == "POST" && req.path == "/api/holidays" -> handleAddHoliday(req.body, output)
                req.method == "DELETE" && req.path.matches(Regex("^/api/holidays/\\d+$")) -> {
                    database.holidayDateDao().deleteById(extractId(req.path))
                    TelePulseWidgetProvider.requestUpdate(context)
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Holiday removed")))
                }

                req.method == "POST" && req.path == "/api/config" -> handleUpdateConfig(req.body, output)
                req.method == "POST" && req.path == "/api/config/verify" -> handleVerifyBot(req.body, output)
                req.method == "POST" && req.path == "/api/config/test" -> handleTestConnection(req.body, output)

                else -> writeJson(output, 404, "Not Found", actionRespAdapter.toJson(WebActionResponse(false, "Endpoint not found")))
            }
        } catch (e: Exception) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, e.localizedMessage ?: "Invalid request")))
        }
    }

    private fun handleLogin(body: String, output: OutputStream) {
        val req = try { loginReqAdapter.fromJson(body) } catch (_: Exception) { null }
        val provided = req?.pin?.trim().orEmpty()
        var waitSeconds: Long? = null
        var issuedToken: String? = null

        synchronized(pinLock) {
            val now = System.currentTimeMillis()
            if (now < lockoutUntilMillis) {
                waitSeconds = ((lockoutUntilMillis - now) / 1000L).coerceAtLeast(1L)
                return@synchronized
            }
            val expected = currentPin
            val matches = expected.isNotEmpty() && MessageDigest.isEqual(
                provided.toByteArray(StandardCharsets.UTF_8),
                expected.toByteArray(StandardCharsets.UTF_8)
            )
            if (!matches) {
                failedPinAttempts++
                if (failedPinAttempts >= MAX_PIN_ATTEMPTS) {
                    lockoutUntilMillis = now + LOCKOUT_DURATION_MS
                    failedPinAttempts = 0
                }
                return@synchronized
            }

            failedPinAttempts = 0
            pruneExpiredSessions()
            if (activeSessions.size >= MAX_ACTIVE_SESSIONS) {
                activeSessions.entries.minByOrNull { it.value }?.key?.let { activeSessions.remove(it) }
            }
            val token = generateSessionToken()
            activeSessions[token] = now + SESSION_TTL_MS
            pruneExpiredSessions()
            issuedToken = token
        }

        if (waitSeconds != null) {
            writeJson(output, 429, "Too Many Requests", loginRespAdapter.toJson(PinLoginResponse(false, message = "Too many failed attempts. Wait ${waitSeconds}s.")))
            return
        }
        if (issuedToken == null) {
            writeJson(output, 401, "Unauthorized", loginRespAdapter.toJson(PinLoginResponse(false, message = "Incorrect 6-digit PIN.")))
            return
        }
        writeJson(output, 200, "OK", loginRespAdapter.toJson(PinLoginResponse(true, token = issuedToken)))
    }

    private suspend fun handleUpsertSchedule(body: String, output: OutputStream) {
        val req = scheduleUpsertAdapter.fromJson(body)
            ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid schedule JSON")))

        val cleanTitle = req.title.trim().take(120)
        val cleanMsg = req.message.trim().take(4000)
        val cleanChat = ScheduleUtils.sanitizeChatId(req.chatIdOverride).take(64)
        if (cleanTitle.isEmpty() || cleanMsg.isEmpty()) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Title and message are required.")))
            return
        }
        if (cleanChat.isNotEmpty() && !ScheduleUtils.isValidChatIdFormat(cleanChat)) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid Telegram Chat ID format.")))
            return
        }

        val unit = IntervalUnit.fromName(req.intervalUnit)
        val safeIntervalVal = req.intervalValue.coerceIn(1L, 3650L)
        if (unit.toTotalMinutes(safeIntervalVal) < ScheduleUtils.MIN_WORKMANAGER_MINUTES) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Minimum recurring interval is 15 minutes.")))
            return
        }

        val cleanButtons = req.actionButtons
            .map { it.trim().replace(":", " ").take(44) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(6)
        val cleanButtonsSerialized = cleanButtons.joinToString("||")
        val cleanExtraCsv = req.extraRecipientIds
            .filter { it > 0L && it != req.groupId }
            .distinct()
            .take(50)
            .joinToString(",")

        val daysSet = req.activeDays.filter { it in 1..7 }.toSet().ifEmpty { IsoWeekday.WEEKDAYS }
        val isIndividual = cleanChat.isNotEmpty() && cleanChat.all { it.isDigit() }
        val existing = req.id?.let { database.reminderScheduleDao().getById(it) }
        if (existing == null) {
            val subSummary = fetchCurrentUserSubscriptionSummary()
            val currentCount = database.reminderScheduleDao().getAllSnapshot().size
            if (!subSummary.isAdmin && currentCount >= subSummary.maxSchedules) {
                writeJson(
                    output,
                    403,
                    "Forbidden",
                    actionRespAdapter.toJson(
                        WebActionResponse(
                            false,
                            "Your ${subSummary.planName} plan allows up to ${subSummary.maxSchedules} schedules. Upgrade in Subscription & Plans for more."
                        )
                    )
                )
                return
            }
        }
        val entity = if (existing != null) {
            existing.copy(
                title = cleanTitle,
                message = cleanMsg,
                chatIdOverride = cleanChat,
                groupId = req.groupId,
                messageThreadId = if (isIndividual) null else req.messageThreadId?.takeIf { it > 0 },
                intervalValue = safeIntervalVal,
                intervalUnit = unit.name,
                startHour = req.startHour.coerceIn(0, 23),
                startMinute = req.startMinute.coerceIn(0, 59),
                activeDaysCsv = IsoWeekday.toCsv(daysSet),
                parseMode = TelegramParseMode.fromName(req.parseMode).name,
                silentNotification = req.silentNotification,
                autoPin = if (isIndividual) false else req.autoPin,
                deletePreviousMessage = req.deletePreviousMessage,
                actionButtonsSerialized = cleanButtonsSerialized,
                extraRecipientIdsCsv = cleanExtraCsv,
                isEnabled = req.isEnabled
            )
        } else {
            ReminderScheduleEntity(
                id = 0L,
                title = cleanTitle,
                message = cleanMsg,
                chatIdOverride = cleanChat,
                groupId = req.groupId,
                messageThreadId = if (isIndividual) null else req.messageThreadId?.takeIf { it > 0 },
                intervalValue = safeIntervalVal,
                intervalUnit = unit.name,
                startHour = req.startHour.coerceIn(0, 23),
                startMinute = req.startMinute.coerceIn(0, 59),
                activeDaysCsv = IsoWeekday.toCsv(daysSet),
                parseMode = TelegramParseMode.fromName(req.parseMode).name,
                silentNotification = req.silentNotification,
                autoPin = if (isIndividual) false else req.autoPin,
                deletePreviousMessage = req.deletePreviousMessage,
                actionButtonsSerialized = cleanButtonsSerialized,
                extraRecipientIdsCsv = cleanExtraCsv,
                isEnabled = req.isEnabled
            )
        }

        val savedId = if (existing != null) {
            database.reminderScheduleDao().update(entity)
            existing.id
        } else {
            database.reminderScheduleDao().insert(entity)
        }
        val savedEntity = entity.copy(id = savedId)
        val config = botConfigStore.getConfig()
        val holidays = database.holidayDateDao().getAllSnapshot().map { it.dateIso }.toSet()
        reminderScheduler.syncSchedule(savedEntity, config.isSchedulerPaused, holidays)
        TelePulseWidgetProvider.requestUpdate(context)
        Firebase.auth.currentUser?.uid?.let { uid ->
            subscriptionRepository.upsertCloudSchedule(uid, savedEntity)
        }

        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Saved schedule \"$cleanTitle\" & synced to cloud")))
    }

    private suspend fun handleBroadcast(body: String, output: OutputStream) {
        val req = broadcastReqAdapter.fromJson(body)
            ?: return writeJson(output, 400, "Bad Request", broadcastRespAdapter.toJson(WebBroadcastResponse(false, "Invalid broadcast payload")))

        val cleanTitle = req.title.trim().ifBlank { "Office Broadcast" }.take(120)
        val cleanMsg = req.message.trim().take(4000)
        if (cleanMsg.isEmpty()) {
            writeJson(output, 400, "Bad Request", broadcastRespAdapter.toJson(WebBroadcastResponse(false, "Broadcast message is required.")))
            return
        }

        val allRecipients = database.telegramGroupDao().getAllSnapshot().associateBy { it.id }
        val targets = mutableListOf<BroadcastTarget>()
        for (id in req.recipientIds.distinct().take(50)) {
            val r = allRecipients[id] ?: continue
            targets.add(
                BroadcastTarget(
                    name = r.name,
                    chatId = r.chatId,
                    targetType = r.targetType,
                    topicId = r.topicId
                )
            )
        }
        for (rawChat in req.customChatIds.take(20)) {
            val clean = ScheduleUtils.sanitizeChatId(rawChat).take(64)
            if (clean.isNotEmpty() && ScheduleUtils.isValidChatIdFormat(clean)) {
                val isIndiv = clean.all { it.isDigit() }
                targets.add(
                    BroadcastTarget(
                        name = if (isIndiv) "User $clean" else "Chat $clean",
                        chatId = clean,
                        targetType = if (isIndiv) "INDIVIDUAL" else "GROUP",
                        topicId = null
                    )
                )
            }
        }
        if (targets.isEmpty()) {
            writeJson(output, 400, "Bad Request", broadcastRespAdapter.toJson(WebBroadcastResponse(false, "Select at least one saved recipient or valid custom Chat ID.")))
            return
        }

        val cleanButtons = req.actionButtons
            .map { it.trim().replace(":", " ").take(44) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(6)

        val outcome = officeOpsSyncManager.sendMultiTargetBroadcast(
            title = cleanTitle,
            message = cleanMsg,
            targets = targets,
            actionButtons = cleanButtons,
            silentNotification = req.silentNotification,
            autoPin = req.autoPin
        )
        if (outcome.error != null) {
            writeJson(output, 400, "Bad Request", broadcastRespAdapter.toJson(WebBroadcastResponse(false, outcome.error)))
            return
        }

        val msg = "Broadcast complete: ${outcome.sent}/${outcome.total} delivered (${outcome.failed} failed)."
        val resp = WebBroadcastResponse(
            ok = outcome.sent > 0,
            message = msg,
            total = outcome.total,
            sent = outcome.sent,
            failed = outcome.failed,
            items = outcome.items.map {
                WebBroadcastItemDto(
                    recipientName = it.recipientName,
                    chatId = it.chatId,
                    targetType = it.targetType,
                    topicId = it.topicId,
                    success = it.success,
                    telegramMessageId = it.telegramMessageId,
                    detail = it.detail
                )
            }
        )
        writeJson(output, 200, "OK", broadcastRespAdapter.toJson(resp))
    }

    private suspend fun handleOpsSync(output: OutputStream) {
        val outcome = officeOpsSyncManager.syncRepliesAndPolls()
        if (outcome.error != null) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, outcome.error)))
            return
        }
        val msg = "Synced ${outcome.newReportsCount} report(s), ${outcome.updatedPollsCount} poll update(s), and ${outcome.newAcksCount} button acknowledgement(s)."
        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, msg)))
    }

    private suspend fun handleOpsNudge(body: String, output: OutputStream) {
        val req = try { nudgeAdapter.fromJson(body) } catch (_: Exception) { null } ?: WebNudgeRequest()
        val latestCollector = database.reminderScheduleDao().getAllSnapshot()
            .filter { it.scheduleTypeEnum() == ScheduleType.REPORT_COLLECTOR }
            .maxByOrNull { it.lastSentAt ?: 0L }
        val cutoffSince = latestCollector?.lastSentAt?.minus(60_000L) ?: (System.currentTimeMillis() - 86_400_000L)
        val missing = officeOpsSyncManager.findMissingMembers(cutoffSince, latestCollector?.id)
        if (missing.isEmpty()) {
            writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "All active roster members have already submitted.")))
            return
        }
        val title = req.scheduleTitle.trim().ifBlank { latestCollector?.title ?: "Office Check-In" }.take(120)
        val template = req.nudgeMessage.trim().ifBlank {
            latestCollector?.nudgeMessage ?: "Friendly reminder: Please submit your update for {{schedule}} when you have a moment!"
        }.take(1000)
        val outcome = officeOpsSyncManager.nudgeMissingMembers(missing, title, template)
        if (outcome.error != null) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, outcome.error)))
            return
        }
        val msg = if (outcome.failedCount == 0) {
            "Sent private nudge to ${outcome.sentCount} missing member(s)."
        } else {
            "Nudged ${outcome.sentCount}, failed ${outcome.failedCount} (see Delivery Logs)."
        }
        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, msg)))
    }

    private suspend fun handleOpsSummary(body: String, output: OutputStream) {
        val req = try { summaryAdapter.fromJson(body) } catch (_: Exception) { null } ?: WebSummaryRequest()
        val latestCollector = database.reminderScheduleDao().getAllSnapshot()
            .filter { it.scheduleTypeEnum() == ScheduleType.REPORT_COLLECTOR }
            .maxByOrNull { it.lastSentAt ?: 0L }
        val cutoffSince = latestCollector?.lastSentAt?.minus(60_000L) ?: (System.currentTimeMillis() - 86_400_000L)
        val reports = database.collectedReportDao().getReportsSince(cutoffSince)
        val missing = officeOpsSyncManager.findMissingMembers(cutoffSince, latestCollector?.id)
        val targetChat = ScheduleUtils.sanitizeChatId(req.targetChatId)
            .ifBlank { latestCollector?.managerSummaryChatId.orEmpty() }
            .ifBlank { botConfigStore.getConfig().defaultChatId }
        if (targetChat.isBlank() || !ScheduleUtils.isValidChatIdFormat(targetChat)) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Provide a valid Manager Chat ID or configure Default Chat ID first.")))
            return
        }
        val title = req.scheduleTitle.trim().ifBlank { latestCollector?.title ?: "Office Updates" }.take(120)
        when (val res = officeOpsSyncManager.sendManagerSummary(targetChat, title, reports, missing)) {
            is TelegramApiResult.Success -> {
                writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Manager summary delivered to $targetChat (msg #${res.data})")))
            }
            is TelegramApiResult.Error -> {
                writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, res.message)))
            }
        }
    }

    private suspend fun handleSaveRosterMember(body: String, output: OutputStream) {
        val req = rosterAdapter.fromJson(body)
            ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid roster member payload")))
        val cleanName = req.name.trim().take(80)
        val cleanUid = ScheduleUtils.sanitizeChatId(req.telegramUserId).take(32)
        if (cleanName.isEmpty() || cleanUid.isEmpty() || !cleanUid.all { it.isDigit() }) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Enter a member name and numeric Individual Telegram User ID.")))
            return
        }
        val entity = TeamMemberEntity(
            id = req.id ?: 0L,
            name = cleanName,
            telegramUserId = cleanUid,
            username = req.username.trim().removePrefix("@").take(64),
            department = req.department.trim().ifBlank { "Office" }.take(60),
            isActive = true
        )
        if (req.id != null && req.id > 0L) {
            database.teamMemberDao().update(entity)
        } else {
            database.teamMemberDao().insert(entity)
        }
        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Saved $cleanName to Team Roster")))
    }

    private suspend fun handleSaveRecipient(body: String, output: OutputStream) {
        val req = recipientAdapter.fromJson(body)
            ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid recipient payload")))
        val cleanName = req.name.trim().take(80)
        val cleanChatId = ScheduleUtils.sanitizeChatId(req.chatId).take(64)
        if (cleanName.isEmpty() || !ScheduleUtils.isValidChatIdFormat(cleanChatId)) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Enter a valid name and Telegram Group or Individual ID.")))
            return
        }
        val cleanType = if (req.targetType == "INDIVIDUAL" || cleanChatId.all { it.isDigit() }) "INDIVIDUAL" else "GROUP"
        val entity = TelegramGroupEntity(
            id = req.id ?: 0L,
            name = cleanName,
            chatId = cleanChatId,
            targetType = cleanType,
            topicId = if (cleanType == "INDIVIDUAL") null else req.topicId?.takeIf { it > 0 },
            topicName = if (cleanType == "INDIVIDUAL") "" else req.topicName.trim().take(80)
        )
        database.telegramGroupDao().insert(entity)
        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Saved recipient \"$cleanName\"")))
    }

    private suspend fun handleSaveTemplate(body: String, output: OutputStream) {
        val req = templateAdapter.fromJson(body)
            ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid template payload")))
        val cleanName = req.name.trim().take(80)
        val cleanBody = req.body.trim().take(4000)
        if (cleanName.isEmpty() || cleanBody.isEmpty()) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Template name and body are required.")))
            return
        }
        database.messageTemplateDao().insert(
            MessageTemplateEntity(
                id = req.id ?: 0L,
                name = cleanName,
                category = req.category.trim().ifBlank { "Office" }.take(40),
                body = cleanBody,
                parseMode = TelegramParseMode.fromName(req.parseMode).name
            )
        )
        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Saved template \"$cleanName\"")))
    }

    private suspend fun handleAddHoliday(body: String, output: OutputStream) {
        val req = holidayAdapter.fromJson(body)
            ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid holiday payload")))
        val dateIso = req.dateIso.trim()
        if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(dateIso)) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Use YYYY-MM-DD date format.")))
            return
        }
        val label = req.label.trim().ifBlank { "Company Holiday" }.take(80)
        val existing = database.holidayDateDao().findByDate(dateIso)
        if (existing != null) {
            database.holidayDateDao().insert(existing.copy(label = label))
        } else {
            database.holidayDateDao().insert(HolidayDateEntity(dateIso = dateIso, label = label))
        }
        TelePulseWidgetProvider.requestUpdate(context)
        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Added holiday: $label ($dateIso)")))
    }

    private suspend fun handleUpdateConfig(body: String, output: OutputStream) {
        val req = configUpdateAdapter.fromJson(body)
            ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid config payload")))
        val existing = botConfigStore.getConfig()
        val tokenToSave = req.botToken?.let { ScheduleUtils.sanitizeBotToken(it) }?.takeIf { it.isNotEmpty() } ?: existing.botToken
        val chatToSave = ScheduleUtils.sanitizeChatId(req.defaultChatId)
        if (tokenToSave.isNotEmpty() && !ScheduleUtils.isValidBotTokenFormat(tokenToSave)) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Bot token format looks invalid.")))
            return
        }
        if (chatToSave.isNotEmpty() && !ScheduleUtils.isValidChatIdFormat(chatToSave)) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Default Chat ID format looks invalid.")))
            return
        }
        botConfigStore.saveCredentials(tokenToSave, chatToSave)
        TelePulseWidgetProvider.requestUpdate(context)
        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Bot credentials saved on Android device.")))
    }

    private suspend fun handleVerifyBot(body: String, output: OutputStream) {
        val req = try { configUpdateAdapter.fromJson(body) } catch (_: Exception) { null }
        val existing = botConfigStore.getConfig()
        val token = req?.botToken?.let { ScheduleUtils.sanitizeBotToken(it) }?.takeIf { it.isNotEmpty() } ?: existing.botToken
        val chatId = req?.defaultChatId?.let { ScheduleUtils.sanitizeChatId(it) }?.takeIf { it.isNotEmpty() } ?: existing.defaultChatId
        when (val res = telegramRepository.verifyBot(token)) {
            is TelegramApiResult.Success -> {
                botConfigStore.saveCredentials(token, chatId)
                botConfigStore.updateVerifiedBotProfile(res.data.username.orEmpty(), res.data.firstName)
                writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Verified @${res.data.username ?: res.data.firstName}!")))
            }
            is TelegramApiResult.Error -> {
                writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, res.message)))
            }
        }
    }

    private suspend fun handleTestConnection(body: String, output: OutputStream) {
        val req = try { configUpdateAdapter.fromJson(body) } catch (_: Exception) { null }
        val existing = botConfigStore.getConfig()
        val token = req?.botToken?.let { ScheduleUtils.sanitizeBotToken(it) }?.takeIf { it.isNotEmpty() } ?: existing.botToken
        val chatId = req?.defaultChatId?.let { ScheduleUtils.sanitizeChatId(it) }?.takeIf { it.isNotEmpty() } ?: existing.defaultChatId
        if (token.isBlank() || chatId.isBlank()) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Enter both Bot Token and Default Chat ID first.")))
            return
        }
        val testMsg = "TelePulse PC Web Console test (${ScheduleUtils.formatTimestamp(System.currentTimeMillis())}): Connection verified!"
        when (val res = telegramRepository.sendMessage(token, chatId, testMsg)) {
            is TelegramApiResult.Success -> {
                botConfigStore.saveCredentials(token, chatId)
                database.deliveryLogDao().insert(
                    DeliveryLogEntity(
                        scheduleId = null,
                        scheduleTitle = "PC Web Test Connection",
                        chatId = chatId,
                        messagePreview = testMsg.take(140),
                        status = DeliveryStatus.SENT.name,
                        telegramMessageId = res.data,
                        detail = "Test message sent via PC Web Console (msg #${res.data})"
                    )
                )
                writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Test message delivered (msg #${res.data})!")))
            }
            is TelegramApiResult.Error -> {
                writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, res.message)))
            }
        }
    }

    private suspend fun buildDashboardDto(): WebDashboardDto {
        val config = botConfigStore.getConfig()
        val schedules = database.reminderScheduleDao().getAllSnapshot()
        val groups = database.telegramGroupDao().getAllSnapshot()
        val templates = database.messageTemplateDao().getAllSnapshot()
        val holidays = database.holidayDateDao().getAllSnapshot()
        val teamMembers = database.teamMemberDao().getAllSnapshot()
        val reports = database.collectedReportDao().getAllSnapshot().take(80)
        val polls = database.pollRecordDao().getAllSnapshot().take(40)
        val acks = database.ackRecordDao().getAllSnapshot().take(80)
        val logs = database.deliveryLogDao().getAllSnapshot().take(60)
        val holidayIsoSet = holidays.map { it.dateIso }.toSet()
        val now = System.currentTimeMillis()

        val scheduleDtos = schedules.map { s ->
            val days = s.activeDaysSet()
            val nextRunStr = if (config.isSchedulerPaused || !s.isEnabled) {
                "Paused"
            } else {
                val nextMs = ScheduleUtils.computeNextRunTimestampMillis(
                    startHour = s.startHour,
                    startMinute = s.startMinute,
                    intervalMinutes = s.totalIntervalMinutes(),
                    activeDays = days,
                    holidayDatesIso = holidayIsoSet,
                    skipNextRun = s.skipNextRun,
                    nowMillis = now
                )
                ScheduleUtils.formatStatusTimestamp(nextMs, now)
            }
            WebScheduleDto(
                id = s.id,
                title = s.title,
                message = s.message,
                chatIdOverride = s.chatIdOverride,
                groupId = s.groupId,
                messageThreadId = s.messageThreadId,
                intervalValue = s.intervalValue,
                intervalUnit = s.intervalUnit,
                startHour = s.startHour,
                startMinute = s.startMinute,
                activeDays = days.sorted(),
                activeDaysSummary = IsoWeekday.formatSummary(days),
                parseMode = s.parseMode,
                silentNotification = s.silentNotification,
                autoPin = s.autoPin,
                deletePreviousMessage = s.deletePreviousMessage,
                skipNextRun = s.skipNextRun,
                actionButtons = s.actionButtonsList(),
                extraRecipientIds = s.extraRecipientIdsSet().sorted(),
                isEnabled = s.isEnabled,
                sentCount = s.sentCount,
                lastStatus = s.lastStatus,
                lastSentAtFormatted = s.lastSentAt?.let { ScheduleUtils.formatStatusTimestamp(it, now) } ?: "Never",
                nextRunFormatted = nextRunStr
            )
        }

        val subSummary = fetchCurrentUserSubscriptionSummary()

        return WebDashboardDto(
            config = WebConfigDto(
                hasToken = config.hasToken,
                defaultChatId = config.defaultChatId,
                botUsername = config.botUsername,
                botDisplayName = config.botDisplayName,
                isSchedulerPaused = config.isSchedulerPaused,
                isReady = config.isReady
            ),
            subscription = subSummary,
            activeCount = if (config.isSchedulerPaused) 0 else schedules.count { it.isEnabled },
            totalSentCount = schedules.sumOf { it.sentCount },
            schedules = scheduleDtos,
            groups = groups.map {
                WebRecipientDto(it.id, it.name, it.chatId, it.targetType, it.topicId, it.topicName)
            },
            templates = templates.map {
                WebTemplateDto(it.id, it.name, it.category, it.body, it.parseMode)
            },
            holidays = holidays.map {
                WebHolidayDto(it.id, it.dateIso, it.label)
            },
            teamMembers = teamMembers.map {
                WebTeamMemberDto(it.id, it.name, it.telegramUserId, it.username, it.department, it.isActive)
            },
            collectedReports = reports.map {
                WebCollectedReportDto(
                    id = it.id,
                    scheduleTitle = it.scheduleTitle,
                    senderName = it.senderName,
                    senderUserId = it.senderUserId,
                    senderUsername = it.senderUsername,
                    responseText = it.responseText,
                    receivedAtFormatted = ScheduleUtils.formatTimestamp(it.receivedAt)
                )
            },
            pollRecords = polls.map {
                WebPollRecordDto(
                    pollId = it.pollId,
                    scheduleTitle = it.scheduleTitle,
                    question = it.question,
                    chatId = it.chatId,
                    options = it.optionsList(),
                    voteCounts = it.voteCountsList(),
                    totalVoters = it.totalVoters,
                    isClosed = it.isClosed,
                    createdAtFormatted = ScheduleUtils.formatTimestamp(it.createdAt)
                )
            },
            ackRecords = acks.map {
                WebAckRecordDto(
                    id = it.id,
                    scheduleTitle = it.scheduleTitle,
                    userName = it.userName,
                    userId = it.userId,
                    userUsername = it.userUsername,
                    actionLabel = it.actionLabel,
                    chatId = it.chatId,
                    clickedAtFormatted = ScheduleUtils.formatTimestamp(it.clickedAt)
                )
            },
            logs = logs.map {
                WebLogDto(
                    id = it.id,
                    scheduleTitle = it.scheduleTitle,
                    chatId = it.chatId,
                    status = it.status,
                    detail = it.detail,
                    messagePreview = it.messagePreview,
                    timestampFormatted = ScheduleUtils.formatTimestamp(it.timestamp)
                )
            }
        )
    }

    // --- User Subscription Web Endpoints & Separate Admin Web Portal (/admin) ---

    private suspend fun fetchCurrentUserSubscriptionSummary(): WebSubscriptionSummaryDto {
        val fbUser = Firebase.auth.currentUser
        if (fbUser == null) {
            return WebSubscriptionSummaryDto(
                userEmail = "",
                userName = "Not Signed In",
                planId = "free_trial",
                planName = "Sign In Required",
                status = SubscriptionStatus.EXPIRED.name,
                webAccessEnabled = false,
                mobileAccessEnabled = false,
                maxSchedules = 0L,
                remainingDays = 0,
                expiresFormatted = "Sign in on Android app",
                isAdmin = false
            )
        }
        val isAdmin = subscriptionRepository.checkIsAdmin(fbUser.uid, fbUser.email, fbUser.isEmailVerified)
        val sub = subscriptionRepository.getUserSubscriptionSnapshot(fbUser.uid)
        val now = System.currentTimeMillis()
        val effectiveStatus = sub?.effectiveStatus(now) ?: if (isAdmin) SubscriptionStatus.ACTIVE else SubscriptionStatus.TRIAL
        val webOk = if (isAdmin) true else (sub?.hasValidWebAccess(false, now) == true)
        val mobileOk = if (isAdmin) true else (sub?.hasValidMobileAccess(false, now) ?: true)
        val remDays = sub?.remainingDays(now) ?: if (isAdmin) 3650 else 0
        val expFmt = if (sub != null && sub.expiresAtEpochMs > 0L) {
            ScheduleUtils.formatTimestamp(sub.expiresAtEpochMs)
        } else {
            if (isAdmin) "Unlimited" else "Not active"
        }
        return WebSubscriptionSummaryDto(
            userEmail = fbUser.email.orEmpty(),
            userName = fbUser.displayName.orEmpty().ifBlank { sub?.displayName.orEmpty().ifBlank { "Subscriber" } },
            planId = sub?.planId ?: if (isAdmin) "business_yearly" else "free_trial",
            planName = sub?.planName ?: if (isAdmin) "Admin Unlimited" else "Starter Trial",
            status = effectiveStatus.name,
            webAccessEnabled = webOk,
            mobileAccessEnabled = mobileOk,
            maxSchedules = if (isAdmin) 500L else (sub?.maxSchedules ?: 3L),
            remainingDays = remDays,
            expiresFormatted = expFmt,
            isAdmin = isAdmin,
            userGroupId = sub?.userGroupId?.ifBlank { "starter_clients" } ?: if (isAdmin) "enterprise_clients" else "starter_clients",
            userGroupName = sub?.userGroupName?.ifBlank { "Starter Clients" } ?: if (isAdmin) "Enterprise Clients" else "Starter Clients",
            broadcastEnabled = if (isAdmin) true else (sub?.hasBroadcastAccess(false, now) ?: true),
            reportsPollsEnabled = if (isAdmin) true else (sub?.hasReportsPollsAccess(false, now) ?: true),
            cloudSyncEnabled = if (isAdmin) true else (sub?.hasCloudSyncAccess(false, now) ?: true)
        )
    }

    private fun toUserGroupDto(g: UserGroup) = WebUserGroupDto(
        id = g.id,
        name = g.name,
        description = g.description,
        webPanelEnabled = g.webPanelEnabled,
        mobileAppEnabled = g.mobileAppEnabled,
        broadcastEnabled = g.broadcastEnabled,
        reportsPollsEnabled = g.reportsPollsEnabled,
        cloudSyncEnabled = g.cloudSyncEnabled,
        maxSchedules = g.maxSchedules,
        maxBroadcastTargets = g.maxBroadcastTargets,
        sortOrder = g.sortOrder
    )

    private fun toPlanDto(p: SubscriptionPlan) = WebPlanDto(
        id = p.id,
        name = p.name,
        tagline = p.tagline,
        priceInr = p.priceInr,
        durationDays = p.durationDays,
        webAccessEnabled = p.webAccessEnabled,
        mobileAccessEnabled = p.mobileAccessEnabled,
        maxSchedules = p.maxSchedules,
        maxBroadcastTargets = p.maxBroadcastTargets,
        featuresCsv = p.featuresCsv,
        active = p.active,
        sortOrder = p.sortOrder
    )

    private fun toOrderDto(o: PaymentOrder) = WebPaymentOrderDto(
        id = o.id,
        userId = o.userId,
        userEmail = o.userEmail,
        userName = o.userName,
        planId = o.planId,
        planName = o.planName,
        durationDays = o.durationDays,
        amountInr = o.amountInr,
        gateway = o.gateway,
        status = o.status,
        gatewayOrderId = o.gatewayOrderId,
        gatewayRef = o.gatewayRef,
        paymentUrl = o.paymentUrl,
        payerUpiOrNote = o.payerUpiOrNote,
        reviewedByEmail = o.reviewedByEmail,
        adminRemark = o.adminRemark,
        createdAtFormatted = o.createdAt?.toDate()?.time?.let { ScheduleUtils.formatTimestamp(it) } ?: "Recent"
    )

    private fun toBillingDto(c: BillingConfig) = WebBillingConfigDto(
        merchantName = c.merchantName,
        upiVpa = c.upiVpa,
        upiEnabled = c.upiEnabled,
        razorpayEnabled = c.razorpayEnabled,
        payuEnabled = c.payuEnabled,
        payuTestMode = c.payuTestMode,
        supportEmail = c.supportEmail,
        trialDays = c.trialDays,
        razorpayConfigured = paymentGatewayManager.isRazorpayConfigured(),
        payuConfigured = paymentGatewayManager.isPayuConfigured(),
        razorpayModeLabel = paymentGatewayManager.razorpayModeLabel(),
        payuModeLabel = paymentGatewayManager.payuModeLabel(c.payuTestMode)
    )

    private suspend fun handleUserSubscriptionOverview(output: OutputStream) {
        val fbUser = Firebase.auth.currentUser
        val summary = fetchCurrentUserSubscriptionSummary()
        val plans = subscriptionRepository.getActivePlansSnapshot()
        val orders = if (fbUser != null) subscriptionRepository.getUserPaymentOrdersSnapshot(fbUser.uid) else emptyList()
        val billing = subscriptionRepository.getBillingConfigSnapshot()
        val dto = WebSubscriptionOverviewDto(
            summary = summary,
            plans = plans.map(::toPlanDto),
            orders = orders.map(::toOrderDto),
            billingConfig = toBillingDto(billing)
        )
        writeJson(output, 200, "OK", subOverviewAdapter.toJson(dto))
    }

    private suspend fun handleUserWebCheckout(body: String, output: OutputStream) {
        val fbUser = Firebase.auth.currentUser
        if (fbUser == null) {
            writeJson(output, 401, "Unauthorized", checkoutRespAdapter.toJson(WebCheckoutResponse(false, "Sign in with Google on the Android app first.")))
            return
        }
        val req = try { checkoutReqAdapter.fromJson(body) } catch (_: Exception) { null }
            ?: return writeJson(output, 400, "Bad Request", checkoutRespAdapter.toJson(WebCheckoutResponse(false, "Invalid checkout request")))
        val plans = subscriptionRepository.getActivePlansSnapshot()
        val plan = plans.firstOrNull { it.id == req.planId.trim() }
            ?: return writeJson(output, 404, "Not Found", checkoutRespAdapter.toJson(WebCheckoutResponse(false, "Selected plan not found.")))
        if (plan.priceInr <= 0L) {
            writeJson(output, 400, "Bad Request", checkoutRespAdapter.toJson(WebCheckoutResponse(false, "Starter Trial is free; select a paid plan to upgrade.")))
            return
        }
        val gateway = PaymentGatewayType.fromRaw(req.gateway)
        val billing = subscriptionRepository.getBillingConfigSnapshot()
        val orderRef = "TPW${System.currentTimeMillis().toString().takeLast(9)}"
        val customerName = fbUser.displayName.orEmpty().ifBlank { "Subscriber" }
        val customerEmail = fbUser.email.orEmpty()

        val gwRes = when (gateway) {
            PaymentGatewayType.UPI_DIRECT -> paymentGatewayManager.buildDirectUpiCheckout(
                orderRef = orderRef,
                amountInr = plan.priceInr,
                planName = plan.name,
                billingConfig = billing
            )
            PaymentGatewayType.RAZORPAY -> paymentGatewayManager.createRazorpayPaymentLink(
                orderRef = orderRef,
                amountInr = plan.priceInr,
                planName = plan.name,
                customerName = customerName,
                customerEmail = customerEmail
            )
            PaymentGatewayType.PAYU -> paymentGatewayManager.buildPayuCheckout(
                orderRef = orderRef,
                amountInr = plan.priceInr,
                planName = plan.name,
                customerName = customerName,
                customerEmail = customerEmail,
                testMode = billing.payuTestMode
            )
        }
        if (!gwRes.ok) {
            writeJson(output, 400, "Bad Request", checkoutRespAdapter.toJson(WebCheckoutResponse(false, gwRes.errorMessage ?: "Gateway error")))
            return
        }

        val orderRes = subscriptionRepository.createPaymentOrder(
            plan = plan,
            gateway = gateway,
            gatewayOrderId = gwRes.gatewayOrderId,
            paymentUrl = gwRes.paymentUrl,
            userEmail = customerEmail,
            userName = customerName
        )
        val order = orderRes.getOrElse { err ->
            writeJson(output, 500, "Internal Server Error", checkoutRespAdapter.toJson(WebCheckoutResponse(false, err.localizedMessage ?: "Failed to save payment order")))
            return
        }

        val resolvedLaunchUrl = if (gateway == PaymentGatewayType.PAYU && gwRes.payuFormFields.isNotEmpty()) {
            val launchToken = generateSessionToken()
            val html = paymentGatewayManager.buildPayuAutoPostHtml(gwRes.paymentUrl, gwRes.payuFormFields)
            payuLaunchCache[launchToken] = html to (System.currentTimeMillis() + 10 * 60_000L)
            "/payu-launch/$launchToken"
        } else {
            gwRes.paymentUrl
        }

        writeJson(
            output,
            200,
            "OK",
            checkoutRespAdapter.toJson(
                WebCheckoutResponse(
                    ok = true,
                    message = gwRes.statusMessage,
                    orderId = order.id,
                    gatewayOrderId = gwRes.gatewayOrderId,
                    paymentUrl = resolvedLaunchUrl,
                    upiUri = gwRes.upiIntentUri,
                    amountInr = plan.priceInr
                )
            )
        )
    }

    private suspend fun handleUserWebSubmitRef(body: String, output: OutputStream) {
        val req = try { submitRefAdapter.fromJson(body) } catch (_: Exception) { null }
            ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid payment reference payload")))
        val res = subscriptionRepository.submitPaymentReference(req.orderId, req.gatewayRef, req.payerUpiOrNote)
        res.onSuccess {
            writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Payment reference submitted! Admin will approve & activate your plan shortly.")))
        }.onFailure { err ->
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, err.localizedMessage ?: "Failed to submit reference")))
        }
    }

    private suspend fun handleAdminLogin(body: String, output: OutputStream) {
        val fbUser = Firebase.auth.currentUser
        if (fbUser == null || !subscriptionRepository.checkIsAdmin(fbUser.uid, fbUser.email, fbUser.isEmailVerified)) {
            writeJson(output, 403, "Forbidden", loginRespAdapter.toJson(PinLoginResponse(false, message = "Separate Admin Portal is only available when an authorized Admin is signed in on the Android host.")))
            return
        }
        val req = try { loginReqAdapter.fromJson(body) } catch (_: Exception) { null }
        val provided = req?.pin?.trim().orEmpty()
        var waitSeconds: Long? = null
        var issuedToken: String? = null

        synchronized(adminPinLock) {
            val now = System.currentTimeMillis()
            if (now < adminLockoutUntilMillis) {
                waitSeconds = ((adminLockoutUntilMillis - now) / 1000L).coerceAtLeast(1L)
                return@synchronized
            }
            val expected = currentAdminPin
            val matches = expected.isNotEmpty() && MessageDigest.isEqual(
                provided.toByteArray(StandardCharsets.UTF_8),
                expected.toByteArray(StandardCharsets.UTF_8)
            )
            if (!matches) {
                failedAdminPinAttempts++
                if (failedAdminPinAttempts >= MAX_PIN_ATTEMPTS) {
                    adminLockoutUntilMillis = now + LOCKOUT_DURATION_MS
                    failedAdminPinAttempts = 0
                }
                return@synchronized
            }

            failedAdminPinAttempts = 0
            pruneExpiredSessions()
            if (adminSessions.size >= MAX_ACTIVE_SESSIONS) {
                adminSessions.entries.minByOrNull { it.value }?.key?.let { adminSessions.remove(it) }
            }
            val token = generateSessionToken()
            adminSessions[token] = now + SESSION_TTL_MS
            pruneExpiredSessions()
            issuedToken = token
        }

        if (waitSeconds != null) {
            writeJson(output, 429, "Too Many Requests", loginRespAdapter.toJson(PinLoginResponse(false, message = "Too many failed Admin PIN attempts. Wait ${waitSeconds}s.")))
            return
        }
        if (issuedToken == null) {
            writeJson(output, 401, "Unauthorized", loginRespAdapter.toJson(PinLoginResponse(false, message = "Incorrect 6-digit Admin Portal PIN.")))
            return
        }
        writeJson(output, 200, "OK", loginRespAdapter.toJson(PinLoginResponse(true, token = issuedToken)))
    }

    private suspend fun handleAdminRoute(req: HttpRequest, output: OutputStream) {
        if (!isAdminAuthorized(req.headers)) {
            writeJson(output, 401, "Unauthorized", actionRespAdapter.toJson(WebActionResponse(false, "Admin authentication required. Unlock with the 6-digit Admin PIN.")))
            return
        }
        val fbUser = Firebase.auth.currentUser
        if (fbUser == null || !subscriptionRepository.checkIsAdmin(fbUser.uid, fbUser.email, fbUser.isEmailVerified)) {
            writeJson(output, 403, "Forbidden", actionRespAdapter.toJson(WebActionResponse(false, "Host account is not a verified Admin.")))
            return
        }
        val adminEmail = fbUser.email.orEmpty().ifBlank { DefaultSubscriptionCatalog.BOOTSTRAPPED_ADMIN_EMAIL }

        try {
            when {
                req.method == "POST" && req.path == "/api/admin/logout" -> {
                    val authHeader = req.headers["authorization"].orEmpty()
                    if (authHeader.startsWith("Bearer ", ignoreCase = true)) {
                        adminSessions.remove(authHeader.substring(7).trim())
                        pruneExpiredSessions()
                    }
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Admin session locked")))
                }

                req.method == "GET" && req.path == "/api/admin/dashboard" -> {
                    val now = System.currentTimeMillis()
                    val subscribers = subscriptionRepository.getAllSubscribersSnapshot()
                    val orders = subscriptionRepository.getAllPaymentOrdersSnapshot()
                    val plans = subscriptionRepository.getAllPlansSnapshot().ifEmpty { DefaultSubscriptionCatalog.defaultPlans() }
                    val userGroups = subscriptionRepository.getUserGroupsSnapshot()
                    val billing = subscriptionRepository.getBillingConfigSnapshot()

                    val subDtos = subscribers.map { u ->
                        val eff = u.effectiveStatus(now)
                        WebAdminSubscriberDto(
                            userId = u.userId.ifBlank { u.id },
                            email = u.email,
                            displayName = u.displayName,
                            planId = u.planId,
                            planName = u.planName,
                            status = u.subscriptionStatus,
                            effectiveStatus = eff.name,
                            webAccessEnabled = u.webAccessEnabled,
                            mobileAccessEnabled = u.mobileAccessEnabled,
                            maxSchedules = u.maxSchedules,
                            maxBroadcastTargets = u.maxBroadcastTargets,
                            expiresAtEpochMs = u.expiresAtEpochMs,
                            expiresFormatted = if (u.expiresAtEpochMs > 0L) ScheduleUtils.formatTimestamp(u.expiresAtEpochMs) else "Not set",
                            remainingDays = u.remainingDays(now),
                            lastPaymentGateway = u.lastPaymentGateway,
                            lastPaymentRef = u.lastPaymentRef,
                            adminNote = u.adminNote,
                            userGroupId = u.userGroupId.ifBlank { "starter_clients" },
                            userGroupName = u.userGroupName.ifBlank { "Starter Clients" },
                            broadcastEnabled = u.broadcastEnabled,
                            reportsPollsEnabled = u.reportsPollsEnabled,
                            cloudSyncEnabled = u.cloudSyncEnabled
                        )
                    }
                    val dto = WebAdminDashboardDto(
                        adminEmail = adminEmail,
                        totalUsers = subscribers.size,
                        activePaidUsers = subscribers.count { it.effectiveStatus(now) == SubscriptionStatus.ACTIVE },
                        pendingPayments = orders.count { it.status == PaymentOrderStatus.PENDING.name || it.status == PaymentOrderStatus.SUBMITTED.name },
                        totalRevenueInr = orders.filter { it.status == PaymentOrderStatus.APPROVED.name }.sumOf { it.amountInr },
                        subscribers = subDtos,
                        orders = orders.map(::toOrderDto),
                        plans = plans.map(::toPlanDto),
                        userGroups = userGroups.map(::toUserGroupDto),
                        billingConfig = toBillingDto(billing)
                    )
                    writeJson(output, 200, "OK", adminDashAdapter.toJson(dto))
                }

                req.method == "POST" && req.path == "/api/admin/users/update" -> {
                    val payload = adminUpdateUserAdapter.fromJson(req.body)
                        ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid subscriber payload")))
                    val newExpiry = System.currentTimeMillis() + payload.validityDays.coerceIn(0L, 3650L) * 86_400_000L
                    val res = subscriptionRepository.updateUserSubscriptionByAdmin(
                        targetUserId = payload.userId,
                        planId = payload.planId,
                        planName = payload.planName,
                        status = SubscriptionStatus.fromRaw(payload.status),
                        webAccessEnabled = payload.webAccessEnabled,
                        mobileAccessEnabled = payload.mobileAccessEnabled,
                        maxSchedules = payload.maxSchedules,
                        maxBroadcastTargets = payload.maxBroadcastTargets,
                        expiresAtEpochMs = newExpiry,
                        adminNote = payload.adminNote,
                        userGroupId = payload.userGroupId,
                        userGroupName = payload.userGroupName,
                        broadcastEnabled = payload.broadcastEnabled,
                        reportsPollsEnabled = payload.reportsPollsEnabled,
                        cloudSyncEnabled = payload.cloudSyncEnabled
                    )
                    res.onSuccess {
                        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Updated subscriber entitlements in Firestore.")))
                    }.onFailure { err ->
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, err.localizedMessage ?: "Failed to update subscriber")))
                    }
                }

                req.method == "POST" && req.path == "/api/admin/user-groups" -> {
                    val payload = adminSaveGroupAdapter.fromJson(req.body)
                        ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid user group payload")))
                    val group = UserGroup(
                        id = payload.id,
                        name = payload.name,
                        description = payload.description,
                        webPanelEnabled = payload.webPanelEnabled,
                        mobileAppEnabled = payload.mobileAppEnabled,
                        broadcastEnabled = payload.broadcastEnabled,
                        reportsPollsEnabled = payload.reportsPollsEnabled,
                        cloudSyncEnabled = payload.cloudSyncEnabled,
                        maxSchedules = payload.maxSchedules,
                        maxBroadcastTargets = payload.maxBroadcastTargets,
                        sortOrder = payload.sortOrder
                    )
                    val res = subscriptionRepository.saveUserGroup(group)
                    res.onSuccess {
                        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Saved User Group \"${group.name}\".")))
                    }.onFailure { err ->
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, err.localizedMessage ?: "Save User Group failed")))
                    }
                }

                req.method == "DELETE" && req.path.startsWith("/api/admin/user-groups/") -> {
                    val encodedId = req.path.removePrefix("/api/admin/user-groups/").trim()
                    val groupId = try { URLDecoder.decode(encodedId, StandardCharsets.UTF_8.name()) } catch (_: Exception) { encodedId }
                    if (groupId.isBlank() || groupId == "starter_clients") {
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Cannot delete the default starter_clients group.")))
                        return
                    }
                    val res = subscriptionRepository.deleteUserGroup(groupId)
                    res.onSuccess {
                        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Deleted User Group \"$groupId\".")))
                    }.onFailure { err ->
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, err.localizedMessage ?: "Delete group failed")))
                    }
                }

                req.method == "POST" && req.path == "/api/admin/user-groups/assign" -> {
                    val payload = adminAssignGroupAdapter.fromJson(req.body)
                        ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid assign payload")))
                    val group = subscriptionRepository.getUserGroupsSnapshot().firstOrNull { it.id == payload.groupId }
                        ?: return writeJson(output, 404, "Not Found", actionRespAdapter.toJson(WebActionResponse(false, "User Group not found")))
                    val res = subscriptionRepository.applyUserGroupToSubscriber(payload.userId, group)
                    res.onSuccess {
                        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Assigned client to User Group \"${group.name}\" & updated feature options.")))
                    }.onFailure { err ->
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, err.localizedMessage ?: "Assign failed")))
                    }
                }

                req.method == "POST" && req.path == "/api/admin/user-groups/apply" -> {
                    val payload = adminApplyGroupAdapter.fromJson(req.body)
                        ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid apply payload")))
                    val group = subscriptionRepository.getUserGroupsSnapshot().firstOrNull { it.id == payload.groupId }
                        ?: return writeJson(output, 404, "Not Found", actionRespAdapter.toJson(WebActionResponse(false, "User Group not found")))
                    val res = subscriptionRepository.applyUserGroupToAllMembers(group)
                    res.onSuccess { count ->
                        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Applied \"${group.name}\" feature options to $count client(s).")))
                    }.onFailure { err ->
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, err.localizedMessage ?: "Bulk apply failed")))
                    }
                }

                req.method == "POST" && req.path == "/api/admin/payments/approve" -> {
                    val payload = adminOrderActionAdapter.fromJson(req.body)
                        ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid approval payload")))
                    val order = subscriptionRepository.getAllPaymentOrdersSnapshot().firstOrNull { it.id == payload.orderId }
                        ?: return writeJson(output, 404, "Not Found", actionRespAdapter.toJson(WebActionResponse(false, "Payment order not found")))
                    val res = subscriptionRepository.approvePaymentAndActivateSubscription(order, adminEmail, payload.remark)
                    res.onSuccess {
                        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Approved ₹${order.amountInr} & activated ${order.planName} for ${order.userEmail}.")))
                    }.onFailure { err ->
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, err.localizedMessage ?: "Approval failed")))
                    }
                }

                req.method == "POST" && req.path == "/api/admin/payments/reject" -> {
                    val payload = adminOrderActionAdapter.fromJson(req.body)
                        ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid rejection payload")))
                    val res = subscriptionRepository.rejectPaymentOrder(payload.orderId, adminEmail, payload.remark)
                    res.onSuccess {
                        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Payment order rejected.")))
                    }.onFailure { err ->
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, err.localizedMessage ?: "Rejection failed")))
                    }
                }

                req.method == "POST" && req.path == "/api/admin/payments/verify-razorpay" -> {
                    val payload = adminOrderActionAdapter.fromJson(req.body)
                        ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid Razorpay check payload")))
                    val check = paymentGatewayManager.verifyRazorpayPaymentLink(payload.orderId)
                    writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(check.ok && check.isPaid, check.message)))
                }

                req.method == "POST" && req.path == "/api/admin/plans" -> {
                    val payload = adminSavePlanAdapter.fromJson(req.body)
                        ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid plan payload")))
                    val plan = SubscriptionPlan(
                        id = payload.id,
                        name = payload.name,
                        tagline = payload.tagline,
                        priceInr = payload.priceInr,
                        durationDays = payload.durationDays,
                        webAccessEnabled = payload.webAccessEnabled,
                        mobileAccessEnabled = payload.mobileAccessEnabled,
                        maxSchedules = payload.maxSchedules,
                        maxBroadcastTargets = payload.maxBroadcastTargets,
                        featuresCsv = payload.featuresCsv,
                        active = payload.active,
                        sortOrder = payload.sortOrder
                    )
                    val res = subscriptionRepository.saveSubscriptionPlan(plan)
                    res.onSuccess {
                        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Saved plan \"${plan.name}\" (₹${plan.priceInr}).")))
                    }.onFailure { err ->
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, err.localizedMessage ?: "Save plan failed")))
                    }
                }

                req.method == "DELETE" && req.path.startsWith("/api/admin/plans/") -> {
                    val encodedId = req.path.removePrefix("/api/admin/plans/").trim()
                    val planId = try { URLDecoder.decode(encodedId, StandardCharsets.UTF_8.name()) } catch (_: Exception) { encodedId }
                    if (planId.isBlank() || planId == "free_trial") {
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Cannot delete the default free_trial plan.")))
                        return
                    }
                    val res = subscriptionRepository.deleteSubscriptionPlan(planId)
                    res.onSuccess {
                        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Deleted plan \"$planId\".")))
                    }.onFailure { err ->
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, err.localizedMessage ?: "Delete failed")))
                    }
                }

                req.method == "POST" && req.path == "/api/admin/billing-config" -> {
                    val payload = adminSaveBillingAdapter.fromJson(req.body)
                        ?: return writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, "Invalid gateway settings payload")))
                    val res = subscriptionRepository.saveBillingConfig(
                        BillingConfig(
                            merchantName = payload.merchantName,
                            upiVpa = payload.upiVpa,
                            upiEnabled = payload.upiEnabled,
                            razorpayEnabled = payload.razorpayEnabled,
                            payuEnabled = payload.payuEnabled,
                            payuTestMode = payload.payuTestMode,
                            supportEmail = payload.supportEmail,
                            trialDays = payload.trialDays
                        )
                    )
                    res.onSuccess {
                        writeJson(output, 200, "OK", actionRespAdapter.toJson(WebActionResponse(true, "Saved Indian payment gateway settings.")))
                    }.onFailure { err ->
                        writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, err.localizedMessage ?: "Save failed")))
                    }
                }

                else -> writeJson(output, 404, "Not Found", actionRespAdapter.toJson(WebActionResponse(false, "Admin endpoint not found")))
            }
        } catch (e: Exception) {
            writeJson(output, 400, "Bad Request", actionRespAdapter.toJson(WebActionResponse(false, e.localizedMessage ?: "Admin request error")))
        }
    }

    private fun extractId(path: String): Long =
        path.split("/").firstNotNullOfOrNull { it.toLongOrNull() } ?: -1L

    private fun writeHtml(output: OutputStream, html: String) {
        val bytes = html.toByteArray(StandardCharsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Content-Security-Policy: default-src 'self'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.ISO_8859_1))
        output.write(bytes)
        output.flush()
    }

    private fun writePayuLaunchHtml(output: OutputStream, html: String) {
        val bytes = html.toByteArray(StandardCharsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Content-Security-Policy: default-src 'self'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; form-action https://test.payu.in https://secure.payu.in; frame-ancestors 'none'\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.ISO_8859_1))
        output.write(bytes)
        output.flush()
    }

    private fun writeJson(output: OutputStream, code: Int, reason: String, json: String) {
        val bytes = json.toByteArray(StandardCharsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.ISO_8859_1))
        output.write(bytes)
        output.flush()
    }

    private fun writePdf(output: OutputStream, pdfBytes: ByteArray, fileName: String) {
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/pdf\r\n")
            append("Content-Disposition: attachment; filename=\"$fileName\"\r\n")
            append("Content-Length: ${pdfBytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.ISO_8859_1))
        output.write(pdfBytes)
        output.flush()
    }

    private fun resolveLocalIpv4Address(): String {
        return try {
            val candidates = mutableListOf<Pair<String, String>>()
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        candidates.add(iface.name.lowercase() to ip)
                    }
                }
            }
            candidates.firstOrNull { (name, _) -> name.startsWith("wlan") || name.startsWith("wifi") }?.second
                ?: candidates.firstOrNull { (_, ip) -> ip.startsWith("192.168.") || ip.startsWith("10.") }?.second
                ?: candidates.firstOrNull()?.second
                ?: "127.0.0.1"
        } catch (_: Exception) {
            "127.0.0.1"
        }
    }

    companion object {
        const val DEFAULT_PORT = 8765
        private const val SOCKET_TIMEOUT_MS = 10_000
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val MAX_BODY_BYTES = 64 * 1024
        private const val MAX_PIN_ATTEMPTS = 5
        private const val MAX_ACTIVE_SESSIONS = 20
        private const val LOCKOUT_DURATION_MS = 30_000L
        private const val SESSION_TTL_MS = 8 * 60 * 60 * 1000L // 8 hours
    }
}
