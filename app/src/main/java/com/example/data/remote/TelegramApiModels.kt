package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class InlineKeyboardButton(
    @Json(name = "text") val text: String,
    @Json(name = "callback_data") val callbackData: String
)

@JsonClass(generateAdapter = true)
data class InlineKeyboardMarkup(
    @Json(name = "inline_keyboard") val inlineKeyboard: List<List<InlineKeyboardButton>>
)

@JsonClass(generateAdapter = true)
data class SendMessageRequest(
    @Json(name = "chat_id") val chatId: String,
    @Json(name = "text") val text: String,
    @Json(name = "message_thread_id") val messageThreadId: Int? = null,
    @Json(name = "parse_mode") val parseMode: String? = null,
    @Json(name = "disable_notification") val disableNotification: Boolean = false,
    @Json(name = "reply_markup") val replyMarkup: InlineKeyboardMarkup? = null
)

@JsonClass(generateAdapter = true)
data class AnswerCallbackQueryRequest(
    @Json(name = "callback_query_id") val callbackQueryId: String,
    @Json(name = "text") val text: String? = null,
    @Json(name = "show_alert") val showAlert: Boolean = false
)

@JsonClass(generateAdapter = true)
data class SendPollRequest(
    @Json(name = "chat_id") val chatId: String,
    @Json(name = "question") val question: String,
    @Json(name = "options") val options: List<String>,
    @Json(name = "is_anonymous") val isAnonymous: Boolean = false,
    @Json(name = "allows_multiple_answers") val allowsMultipleAnswers: Boolean = false,
    @Json(name = "message_thread_id") val messageThreadId: Int? = null,
    @Json(name = "disable_notification") val disableNotification: Boolean = false
)

@JsonClass(generateAdapter = true)
data class PinChatMessageRequest(
    @Json(name = "chat_id") val chatId: String,
    @Json(name = "message_id") val messageId: Long,
    @Json(name = "disable_notification") val disableNotification: Boolean = true
)

@JsonClass(generateAdapter = true)
data class DeleteMessageRequest(
    @Json(name = "chat_id") val chatId: String,
    @Json(name = "message_id") val messageId: Long
)

@JsonClass(generateAdapter = true)
data class TelegramResponse<T>(
    @Json(name = "ok") val ok: Boolean = false,
    @Json(name = "result") val result: T? = null,
    @Json(name = "error_code") val errorCode: Int? = null,
    @Json(name = "description") val description: String? = null
)

@JsonClass(generateAdapter = true)
data class TelegramErrorBody(
    @Json(name = "ok") val ok: Boolean = false,
    @Json(name = "error_code") val errorCode: Int? = null,
    @Json(name = "description") val description: String? = null
)

@JsonClass(generateAdapter = true)
data class TelegramBotUser(
    @Json(name = "id") val id: Long,
    @Json(name = "is_bot") val isBot: Boolean = true,
    @Json(name = "first_name") val firstName: String,
    @Json(name = "last_name") val lastName: String? = null,
    @Json(name = "username") val username: String? = null
) {
    fun displayName(): String = listOfNotNull(firstName, lastName).joinToString(" ").ifBlank {
        username?.let { "@$it" } ?: "User $id"
    }
}

@JsonClass(generateAdapter = true)
data class TelegramChat(
    @Json(name = "id") val id: Long,
    @Json(name = "type") val type: String,
    @Json(name = "title") val title: String? = null,
    @Json(name = "username") val username: String? = null,
    @Json(name = "first_name") val firstName: String? = null
)

@JsonClass(generateAdapter = true)
data class TelegramPollOption(
    @Json(name = "text") val text: String,
    @Json(name = "voter_count") val voterCount: Int = 0
)

@JsonClass(generateAdapter = true)
data class TelegramPoll(
    @Json(name = "id") val id: String,
    @Json(name = "question") val question: String = "",
    @Json(name = "options") val options: List<TelegramPollOption> = emptyList(),
    @Json(name = "total_voter_count") val totalVoterCount: Int = 0,
    @Json(name = "is_closed") val isClosed: Boolean = false
)

@JsonClass(generateAdapter = true)
data class TelegramReplyMessage(
    @Json(name = "message_id") val messageId: Long,
    @Json(name = "text") val text: String? = null
)

@JsonClass(generateAdapter = true)
data class TelegramMessage(
    @Json(name = "message_id") val messageId: Long,
    @Json(name = "date") val date: Long = 0L,
    @Json(name = "from") val from: TelegramBotUser? = null,
    @Json(name = "chat") val chat: TelegramChat? = null,
    @Json(name = "text") val text: String? = null,
    @Json(name = "reply_to_message") val replyToMessage: TelegramReplyMessage? = null,
    @Json(name = "poll") val poll: TelegramPoll? = null
)

@JsonClass(generateAdapter = true)
data class TelegramChatMemberUpdated(
    @Json(name = "chat") val chat: TelegramChat
)

@JsonClass(generateAdapter = true)
data class TelegramCallbackQuery(
    @Json(name = "id") val id: String,
    @Json(name = "from") val from: TelegramBotUser? = null,
    @Json(name = "message") val message: TelegramMessage? = null,
    @Json(name = "data") val data: String? = null
)

@JsonClass(generateAdapter = true)
data class TelegramUpdate(
    @Json(name = "update_id") val updateId: Long,
    @Json(name = "message") val message: TelegramMessage? = null,
    @Json(name = "channel_post") val channelPost: TelegramMessage? = null,
    @Json(name = "my_chat_member") val myChatMember: TelegramChatMemberUpdated? = null,
    @Json(name = "poll") val poll: TelegramPoll? = null,
    @Json(name = "callback_query") val callbackQuery: TelegramCallbackQuery? = null
)
