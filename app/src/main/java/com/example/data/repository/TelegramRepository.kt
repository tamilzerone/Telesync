package com.example.data.repository

import com.example.data.model.DetectedTelegramChat
import com.example.data.model.ScheduleUtils
import com.example.data.remote.AnswerCallbackQueryRequest
import com.example.data.remote.DeleteMessageRequest
import com.example.data.remote.InlineKeyboardButton
import com.example.data.remote.InlineKeyboardMarkup
import com.example.data.remote.PinChatMessageRequest
import com.example.data.remote.SendMessageRequest
import com.example.data.remote.SendPollRequest
import com.example.data.remote.TelegramApiService
import com.example.data.remote.TelegramBotUser
import com.example.data.remote.TelegramErrorBody
import com.example.data.remote.TelegramMessage
import com.example.data.remote.TelegramUpdate
import com.squareup.moshi.Moshi
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

sealed interface TelegramApiResult<out T> {
    data class Success<T>(val data: T) : TelegramApiResult<T>
    data class Error(
        val message: String,
        val httpCode: Int? = null,
        val isRetryable: Boolean = false
    ) : TelegramApiResult<Nothing>
}

class TelegramRepository(
    private val apiService: TelegramApiService,
    private val moshi: Moshi
) {
    private val errorAdapter = moshi.adapter(TelegramErrorBody::class.java)

    suspend fun verifyBot(rawToken: String): TelegramApiResult<TelegramBotUser> {
        val cleanToken = ScheduleUtils.sanitizeBotToken(rawToken)
        if (!ScheduleUtils.isValidBotTokenFormat(cleanToken)) {
            return TelegramApiResult.Error(
                message = "Invalid bot token format. Expected <digits>:<alphanumeric> from @BotFather."
            )
        }
        return try {
            val url = TelegramApiService.buildEndpointUrl(cleanToken, "getMe")
            val response = apiService.getMe(url)
            val body = response.body()
            if (response.isSuccessful && body?.ok == true && body.result != null) {
                TelegramApiResult.Success(body.result)
            } else {
                TelegramApiResult.Error(
                    message = extractErrorMessage(
                        rawBody = response.errorBody()?.string(),
                        httpCode = response.code(),
                        parsedDescription = body?.description
                    ),
                    httpCode = response.code(),
                    isRetryable = isRetryableHttpCode(response.code())
                )
            }
        } catch (e: IOException) {
            TelegramApiResult.Error(
                message = formatNetworkError("verifying bot", e),
                isRetryable = true
            )
        } catch (e: IllegalArgumentException) {
            TelegramApiResult.Error(
                message = "Could not build Telegram API request URL. Check that your bot token contains no spaces or special characters."
            )
        } catch (e: Exception) {
            TelegramApiResult.Error(
                message = "Unexpected error verifying bot: ${redactSensitiveTokens(e.localizedMessage) ?: "unknown error"}"
            )
        }
    }

    suspend fun sendMessage(
        rawToken: String,
        rawChatId: String,
        text: String,
        messageThreadId: Int? = null,
        parseMode: String? = null,
        disableNotification: Boolean = false,
        actionButtons: List<String> = emptyList(),
        callbackScheduleId: Long? = null
    ): TelegramApiResult<Long> {
        val cleanToken = ScheduleUtils.sanitizeBotToken(rawToken)
        val cleanChatId = ScheduleUtils.sanitizeChatId(rawChatId)
        if (!ScheduleUtils.isValidBotTokenFormat(cleanToken)) {
            return TelegramApiResult.Error(
                message = "Bot token is missing or invalid. Update it in Setup."
            )
        }
        if (cleanChatId.isBlank()) {
            return TelegramApiResult.Error(
                message = "Target Telegram Chat ID is empty."
            )
        }
        if (text.isBlank()) {
            return TelegramApiResult.Error(
                message = "Reminder message cannot be empty."
            )
        }
        val cleanButtons = actionButtons
            .map { it.trim().take(36) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(6)
        val replyMarkup = if (cleanButtons.isNotEmpty()) {
            val sid = callbackScheduleId ?: 0L
            val rows = cleanButtons.chunked(3).map { rowLabels ->
                rowLabels.map { label ->
                    val safeData = "ack:$sid:${label.replace(":", " ").take(44)}"
                    InlineKeyboardButton(text = label, callbackData = safeData)
                }
            }
            InlineKeyboardMarkup(inlineKeyboard = rows)
        } else {
            null
        }
        return try {
            val url = TelegramApiService.buildEndpointUrl(cleanToken, "sendMessage")
            val response = apiService.sendMessage(
                url = url,
                request = SendMessageRequest(
                    chatId = cleanChatId,
                    text = text,
                    messageThreadId = messageThreadId?.takeIf { it > 0 },
                    parseMode = parseMode,
                    disableNotification = disableNotification,
                    replyMarkup = replyMarkup
                )
            )
            val body = response.body()
            if (response.isSuccessful && body?.ok == true && body.result != null) {
                TelegramApiResult.Success(body.result.messageId)
            } else {
                TelegramApiResult.Error(
                    message = extractErrorMessage(
                        rawBody = response.errorBody()?.string(),
                        httpCode = response.code(),
                        parsedDescription = body?.description
                    ),
                    httpCode = response.code(),
                    isRetryable = isRetryableHttpCode(response.code())
                )
            }
        } catch (e: IOException) {
            TelegramApiResult.Error(
                message = formatNetworkError("sending message", e),
                isRetryable = true
            )
        } catch (e: IllegalArgumentException) {
            TelegramApiResult.Error(
                message = "Could not build Telegram sendMessage URL. Check that your bot token has no spaces or invalid characters."
            )
        } catch (e: Exception) {
            TelegramApiResult.Error(
                message = "Failed to send message: ${redactSensitiveTokens(e.localizedMessage) ?: "unknown error"}"
            )
        }
    }

    suspend fun answerCallbackQuery(
        rawToken: String,
        callbackQueryId: String,
        text: String? = null
    ): TelegramApiResult<Boolean> {
        val cleanToken = ScheduleUtils.sanitizeBotToken(rawToken)
        if (!ScheduleUtils.isValidBotTokenFormat(cleanToken) || callbackQueryId.isBlank()) {
            return TelegramApiResult.Error("Invalid callback query parameters.")
        }
        return try {
            val url = TelegramApiService.buildEndpointUrl(cleanToken, "answerCallbackQuery")
            val response = apiService.answerCallbackQuery(
                url = url,
                request = AnswerCallbackQueryRequest(
                    callbackQueryId = callbackQueryId,
                    text = text?.take(180),
                    showAlert = false
                )
            )
            val body = response.body()
            if (response.isSuccessful && body?.ok == true) {
                TelegramApiResult.Success(true)
            } else {
                TelegramApiResult.Error(
                    message = extractErrorMessage(
                        rawBody = response.errorBody()?.string(),
                        httpCode = response.code(),
                        parsedDescription = body?.description
                    ),
                    httpCode = response.code()
                )
            }
        } catch (e: Exception) {
            TelegramApiResult.Error("Callback ack failed: ${redactSensitiveTokens(e.localizedMessage) ?: "unknown error"}")
        }
    }

    suspend fun pinChatMessage(
        rawToken: String,
        rawChatId: String,
        messageId: Long,
        disableNotification: Boolean = true
    ): TelegramApiResult<Boolean> {
        val cleanToken = ScheduleUtils.sanitizeBotToken(rawToken)
        val cleanChatId = ScheduleUtils.sanitizeChatId(rawChatId)
        if (!ScheduleUtils.isValidBotTokenFormat(cleanToken) || cleanChatId.isBlank()) {
            return TelegramApiResult.Error("Invalid credentials for pinning message.")
        }
        return try {
            val url = TelegramApiService.buildEndpointUrl(cleanToken, "pinChatMessage")
            val response = apiService.pinChatMessage(
                url = url,
                request = PinChatMessageRequest(
                    chatId = cleanChatId,
                    messageId = messageId,
                    disableNotification = disableNotification
                )
            )
            val body = response.body()
            if (response.isSuccessful && body?.ok == true) {
                TelegramApiResult.Success(true)
            } else {
                TelegramApiResult.Error(
                    message = extractErrorMessage(
                        rawBody = response.errorBody()?.string(),
                        httpCode = response.code(),
                        parsedDescription = body?.description
                    ),
                    httpCode = response.code()
                )
            }
        } catch (e: IOException) {
            TelegramApiResult.Error(formatNetworkError("pinning message", e), isRetryable = true)
        } catch (e: Exception) {
            TelegramApiResult.Error("Pin failed: ${redactSensitiveTokens(e.localizedMessage) ?: "unknown error"}")
        }
    }

    suspend fun deleteMessage(
        rawToken: String,
        rawChatId: String,
        messageId: Long
    ): TelegramApiResult<Boolean> {
        val cleanToken = ScheduleUtils.sanitizeBotToken(rawToken)
        val cleanChatId = ScheduleUtils.sanitizeChatId(rawChatId)
        if (!ScheduleUtils.isValidBotTokenFormat(cleanToken) || cleanChatId.isBlank()) {
            return TelegramApiResult.Error("Invalid credentials for deleting message.")
        }
        return try {
            val url = TelegramApiService.buildEndpointUrl(cleanToken, "deleteMessage")
            val response = apiService.deleteMessage(
                url = url,
                request = DeleteMessageRequest(
                    chatId = cleanChatId,
                    messageId = messageId
                )
            )
            val body = response.body()
            if (response.isSuccessful && body?.ok == true) {
                TelegramApiResult.Success(true)
            } else {
                TelegramApiResult.Error(
                    message = extractErrorMessage(
                        rawBody = response.errorBody()?.string(),
                        httpCode = response.code(),
                        parsedDescription = body?.description
                    ),
                    httpCode = response.code()
                )
            }
        } catch (e: IOException) {
            TelegramApiResult.Error(formatNetworkError("deleting message", e), isRetryable = true)
        } catch (e: Exception) {
            TelegramApiResult.Error("Delete failed: ${redactSensitiveTokens(e.localizedMessage) ?: "unknown error"}")
        }
    }

    suspend fun sendPoll(
        rawToken: String,
        rawChatId: String,
        question: String,
        options: List<String>,
        isAnonymous: Boolean = false,
        allowsMultipleAnswers: Boolean = false,
        messageThreadId: Int? = null,
        disableNotification: Boolean = false
    ): TelegramApiResult<TelegramMessage> {
        val cleanToken = ScheduleUtils.sanitizeBotToken(rawToken)
        val cleanChatId = ScheduleUtils.sanitizeChatId(rawChatId)
        val cleanOptions = options.map { it.trim() }.filter { it.isNotEmpty() }.take(10)
        if (!ScheduleUtils.isValidBotTokenFormat(cleanToken)) {
            return TelegramApiResult.Error("Bot token is missing or invalid. Update it in Setup.")
        }
        if (cleanChatId.isBlank()) {
            return TelegramApiResult.Error("Target Telegram Chat ID is empty.")
        }
        if (question.isBlank() || cleanOptions.size < 2) {
            return TelegramApiResult.Error("Poll requires a question and at least 2 options.")
        }
        return try {
            val url = TelegramApiService.buildEndpointUrl(cleanToken, "sendPoll")
            val response = apiService.sendPoll(
                url = url,
                request = SendPollRequest(
                    chatId = cleanChatId,
                    question = question.take(300),
                    options = cleanOptions.map { it.take(100) },
                    isAnonymous = isAnonymous,
                    allowsMultipleAnswers = allowsMultipleAnswers,
                    messageThreadId = messageThreadId?.takeIf { it > 0 },
                    disableNotification = disableNotification
                )
            )
            val body = response.body()
            if (response.isSuccessful && body?.ok == true && body.result != null) {
                TelegramApiResult.Success(body.result)
            } else {
                TelegramApiResult.Error(
                    message = extractErrorMessage(
                        rawBody = response.errorBody()?.string(),
                        httpCode = response.code(),
                        parsedDescription = body?.description
                    ),
                    httpCode = response.code(),
                    isRetryable = isRetryableHttpCode(response.code())
                )
            }
        } catch (e: IOException) {
            TelegramApiResult.Error(
                message = formatNetworkError("sending poll", e),
                isRetryable = true
            )
        } catch (e: Exception) {
            TelegramApiResult.Error("Failed to send poll: ${redactSensitiveTokens(e.localizedMessage) ?: "unknown error"}")
        }
    }

    suspend fun fetchUpdates(
        rawToken: String,
        offset: Long? = null
    ): TelegramApiResult<List<TelegramUpdate>> {
        val cleanToken = ScheduleUtils.sanitizeBotToken(rawToken)
        if (!ScheduleUtils.isValidBotTokenFormat(cleanToken)) {
            return TelegramApiResult.Error("Enter a valid Bot Token first.")
        }
        return try {
            val url = TelegramApiService.buildEndpointUrl(cleanToken, "getUpdates")
            val response = apiService.getUpdates(
                url = url,
                offset = offset?.takeIf { it > 0L },
                limit = 100
            )
            val body = response.body()
            if (response.isSuccessful && body?.ok == true) {
                TelegramApiResult.Success(body.result.orEmpty())
            } else {
                TelegramApiResult.Error(
                    message = extractErrorMessage(
                        rawBody = response.errorBody()?.string(),
                        httpCode = response.code(),
                        parsedDescription = body?.description
                    ),
                    httpCode = response.code(),
                    isRetryable = isRetryableHttpCode(response.code())
                )
            }
        } catch (e: IOException) {
            TelegramApiResult.Error(
                message = formatNetworkError("polling updates", e),
                isRetryable = true
            )
        } catch (e: Exception) {
            TelegramApiResult.Error("Failed to poll updates: ${redactSensitiveTokens(e.localizedMessage) ?: "unknown error"}")
        }
    }

    suspend fun detectRecentChats(rawToken: String): TelegramApiResult<List<DetectedTelegramChat>> {
        val cleanToken = ScheduleUtils.sanitizeBotToken(rawToken)
        if (!ScheduleUtils.isValidBotTokenFormat(cleanToken)) {
            return TelegramApiResult.Error(
                message = "Enter a valid Bot Token first to detect recent groups."
            )
        }
        return try {
            val url = TelegramApiService.buildEndpointUrl(cleanToken, "getUpdates")
            val response = apiService.getUpdates(url = url, offset = null, limit = 50)
            val body = response.body()
            if (response.isSuccessful && body?.ok == true) {
                val chats = body.result.orEmpty()
                    .mapNotNull { update ->
                        update.message?.chat
                            ?: update.channelPost?.chat
                            ?: update.myChatMember?.chat
                    }
                    .distinctBy { it.id }
                    .map { chat ->
                        val displayName = chat.title
                            ?: chat.username?.let { "@$it" }
                            ?: chat.firstName
                            ?: "Chat ${chat.id}"
                        DetectedTelegramChat(
                            chatId = chat.id.toString(),
                            title = displayName,
                            type = chat.type
                        )
                    }
                TelegramApiResult.Success(chats)
            } else {
                TelegramApiResult.Error(
                    message = extractErrorMessage(
                        rawBody = response.errorBody()?.string(),
                        httpCode = response.code(),
                        parsedDescription = body?.description
                    ),
                    httpCode = response.code(),
                    isRetryable = isRetryableHttpCode(response.code())
                )
            }
        } catch (e: IOException) {
            TelegramApiResult.Error(
                message = formatNetworkError("detecting recent chats", e),
                isRetryable = true
            )
        } catch (e: Exception) {
            TelegramApiResult.Error(
                message = "Could not detect groups: ${redactSensitiveTokens(e.localizedMessage) ?: "unknown error"}"
            )
        }
    }

    private fun extractErrorMessage(
        rawBody: String?,
        httpCode: Int,
        parsedDescription: String? = null
    ): String {
        val inlineDesc = redactSensitiveTokens(parsedDescription)
        if (!inlineDesc.isNullOrBlank()) {
            return "HTTP $httpCode — Telegram API: $inlineDesc"
        }
        if (!rawBody.isNullOrBlank()) {
            try {
                val parsed = errorAdapter.fromJson(rawBody)
                val desc = redactSensitiveTokens(parsed?.description)
                if (!desc.isNullOrBlank()) {
                    return "HTTP $httpCode — Telegram API: $desc"
                }
            } catch (_: Exception) {
                // Fall through to status-specific HTTP message
            }
        }
        return when (httpCode) {
            400 -> "HTTP 400 (Bad Request): Check Chat ID, Topic ID, and message formatting."
            401 -> "HTTP 401 (Unauthorized): Bot token was rejected by Telegram."
            403 -> "HTTP 403 (Forbidden): Bot was blocked, removed, or lacks permission in this chat."
            404 -> "HTTP 404 (Not Found): Bot token was rejected or Telegram endpoint not found."
            429 -> "HTTP 429 (Too Many Requests): Rate limited by Telegram; retry shortly."
            in 500..599 -> "HTTP $httpCode (Telegram Server Error): Temporary Telegram service issue."
            else -> "HTTP $httpCode: Telegram API request failed."
        }
    }

    private fun formatNetworkError(action: String, e: IOException): String {
        return when (e) {
            is UnknownHostException ->
                "Network error while $action: Unable to resolve api.telegram.org. Check your internet connection or VPN/firewall."
            is SocketTimeoutException ->
                "Network timeout while $action: Telegram API did not respond in time. Please try again."
            is ConnectException ->
                "Connection failed while $action: Could not connect to api.telegram.org."
            is SSLException ->
                "Secure TLS connection failed while $action. Check your device date/time or network proxy."
            else -> {
                val detail = redactSensitiveTokens(e.localizedMessage) ?: "network unreachable"
                "Network error while $action: $detail"
            }
        }
    }

    private fun isRetryableHttpCode(code: Int): Boolean = code == 429 || code in 500..599

    companion object {
        private val BOT_TOKEN_PATTERN = Regex("bot\\d{5,}:[A-Za-z0-9_-]{20,}", RegexOption.IGNORE_CASE)
        private val RAW_TOKEN_PATTERN = Regex("\\b\\d{5,}:[A-Za-z0-9_-]{20,}\\b")

        fun redactSensitiveTokens(input: String?): String? {
            if (input.isNullOrBlank()) return null
            return input
                .replace(BOT_TOKEN_PATTERN, "bot[REDACTED]")
                .replace(RAW_TOKEN_PATTERN, "[REDACTED]")
        }
    }
}
