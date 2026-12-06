package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.IntervalUnit
import com.example.data.model.IsoWeekday
import com.example.data.model.ScheduleType
import com.example.data.model.ScheduleUtils

@Entity(tableName = "reminder_schedules")
data class ReminderScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val message: String,
    val scheduleType: String = ScheduleType.REMINDER.name,
    val chatIdOverride: String = "",
    val groupId: Long? = null,
    val messageThreadId: Int? = null,
    val intervalValue: Long = 1L,
    val intervalUnit: String = IntervalUnit.DAYS.name,
    val startHour: Int = 9,
    val startMinute: Int = 0,
    val activeDaysCsv: String = "1,2,3,4,5",
    val parseMode: String = "NONE",
    val silentNotification: Boolean = false,
    val autoPin: Boolean = false,
    val deletePreviousMessage: Boolean = false,
    val lastTelegramMessageId: Long? = null,
    val skipNextRun: Boolean = false,
    // Report Collector & Missing-Submission Follow-Up Nudge fields
    val autoNudgeEnabled: Boolean = false,
    val nudgeDelayMinutes: Int = 60,
    val nudgeMessage: String = "Friendly reminder: Please reply with your update for {{schedule}} when you have a moment!",
    val managerSummaryChatId: String = "",
    // Check-In Poll (sendPoll) fields
    val pollOptionsSerialized: String = "In Office||Work From Home||On Leave",
    val pollIsAnonymous: Boolean = false,
    val pollAllowsMultipleAnswers: Boolean = false,
    // Interactive Acknowledge / Done inline buttons (|| separated, e.g. "Mark Done||Acknowledged||Need 15m")
    val actionButtonsSerialized: String = "",
    // Multi-Group & Multi-User Broadcast extra saved recipient IDs (CSV of TelegramGroupEntity.id)
    val extraRecipientIdsCsv: String = "",
    val isEnabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val lastSentAt: Long? = null,
    val sentCount: Int = 0,
    val lastStatus: String? = null,
    val lastError: String? = null
) {
    fun intervalUnitEnum(): IntervalUnit = IntervalUnit.fromName(intervalUnit)

    fun scheduleTypeEnum(): ScheduleType = ScheduleType.fromName(scheduleType)

    fun activeDaysSet(): Set<Int> = IsoWeekday.parseCsv(activeDaysCsv)

    fun pollOptionsList(): List<String> =
        pollOptionsSerialized.split("||").map { it.trim() }.filter { it.isNotEmpty() }

    fun actionButtonsList(): List<String> =
        actionButtonsSerialized.split("||").map { it.trim() }.filter { it.isNotEmpty() }.take(6)

    fun extraRecipientIdsSet(): Set<Long> =
        extraRecipientIdsCsv.split(",").mapNotNull { it.trim().toLongOrNull() }.filter { it > 0L }.toSet()

    fun totalIntervalMinutes(): Long =
        intervalUnitEnum().toTotalMinutes(intervalValue)
            .coerceAtLeast(ScheduleUtils.MIN_WORKMANAGER_MINUTES)
}

@Entity(tableName = "delivery_logs")
data class DeliveryLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val scheduleId: Long?,
    val scheduleTitle: String,
    val chatId: String,
    val messagePreview: String,
    val status: String,
    val telegramMessageId: Long? = null,
    val detail: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "telegram_groups")
data class TelegramGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val chatId: String,
    val targetType: String = "GROUP", // "GROUP" or "INDIVIDUAL"
    val topicId: Int? = null,
    val topicName: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "message_templates")
data class MessageTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val category: String = "Office",
    val body: String,
    val parseMode: String = "NONE",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "holiday_dates")
data class HolidayDateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dateIso: String,
    val label: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "team_members")
data class TeamMemberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val telegramUserId: String,
    val username: String = "",
    val department: String = "Office",
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "collected_reports")
data class CollectedReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val scheduleId: Long?,
    val scheduleTitle: String,
    val senderUserId: String,
    val senderName: String,
    val senderUsername: String = "",
    val chatId: String,
    val telegramMessageId: Long,
    val responseText: String,
    val receivedAt: Long
)

@Entity(tableName = "poll_records")
data class PollRecordEntity(
    @PrimaryKey val pollId: String,
    val scheduleId: Long?,
    val scheduleTitle: String,
    val chatId: String,
    val telegramMessageId: Long,
    val question: String,
    val optionsSerialized: String,
    val voteCountsSerialized: String,
    val totalVoters: Int = 0,
    val isClosed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun optionsList(): List<String> =
        optionsSerialized.split("||").map { it.trim() }.filter { it.isNotEmpty() }

    fun voteCountsList(): List<Int> =
        voteCountsSerialized.split(",").mapNotNull { it.trim().toIntOrNull() }
}

@Entity(tableName = "ack_records")
data class AckRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val callbackQueryId: String,
    val scheduleId: Long?,
    val scheduleTitle: String,
    val userId: String,
    val userName: String,
    val userUsername: String = "",
    val actionLabel: String,
    val chatId: String,
    val telegramMessageId: Long? = null,
    val clickedAt: Long = System.currentTimeMillis()
)
