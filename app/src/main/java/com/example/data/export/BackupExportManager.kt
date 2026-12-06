package com.example.data.export

import com.example.data.local.DeliveryLogEntity
import com.example.data.local.HolidayDateEntity
import com.example.data.local.MessageTemplateEntity
import com.example.data.local.ReminderScheduleEntity
import com.example.data.local.TelegramGroupEntity
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@JsonClass(generateAdapter = true)
data class ScheduleBackupItem(
    val title: String,
    val message: String,
    val chatIdOverride: String = "",
    val messageThreadId: Int? = null,
    val intervalValue: Long = 1L,
    val intervalUnit: String = "DAYS",
    val startHour: Int = 9,
    val startMinute: Int = 0,
    val activeDaysCsv: String = "1,2,3,4,5",
    val parseMode: String = "NONE",
    val silentNotification: Boolean = false,
    val autoPin: Boolean = false,
    val deletePreviousMessage: Boolean = false,
    val isEnabled: Boolean = true
)

@JsonClass(generateAdapter = true)
data class GroupBackupItem(
    val name: String,
    val chatId: String,
    val targetType: String = "GROUP",
    val topicId: Int? = null,
    val topicName: String = ""
)

@JsonClass(generateAdapter = true)
data class TemplateBackupItem(
    val name: String,
    val category: String = "Office",
    val body: String,
    val parseMode: String = "NONE"
)

@JsonClass(generateAdapter = true)
data class HolidayBackupItem(
    val dateIso: String,
    val label: String
)

/**
 * Portable JSON backup bundle for sharing office schedules with teammates.
 * Intentionally excludes bot credentials (Bot Token) for security.
 */
@JsonClass(generateAdapter = true)
data class TelePulseBackupPayload(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val schedules: List<ScheduleBackupItem> = emptyList(),
    val groups: List<GroupBackupItem> = emptyList(),
    val templates: List<TemplateBackupItem> = emptyList(),
    val holidays: List<HolidayBackupItem> = emptyList()
)

class BackupExportManager(moshi: Moshi) {
    private val backupAdapter = moshi.adapter(TelePulseBackupPayload::class.java).indent("  ")

    fun serializeBackupJson(
        schedules: List<ReminderScheduleEntity>,
        groups: List<TelegramGroupEntity>,
        templates: List<MessageTemplateEntity>,
        holidays: List<HolidayDateEntity>
    ): String {
        val payload = TelePulseBackupPayload(
            schedules = schedules.map {
                ScheduleBackupItem(
                    title = it.title,
                    message = it.message,
                    chatIdOverride = it.chatIdOverride,
                    messageThreadId = it.messageThreadId,
                    intervalValue = it.intervalValue,
                    intervalUnit = it.intervalUnit,
                    startHour = it.startHour,
                    startMinute = it.startMinute,
                    activeDaysCsv = it.activeDaysCsv,
                    parseMode = it.parseMode,
                    silentNotification = it.silentNotification,
                    autoPin = it.autoPin,
                    deletePreviousMessage = it.deletePreviousMessage,
                    isEnabled = it.isEnabled
                )
            },
            groups = groups.map {
                GroupBackupItem(
                    name = it.name,
                    chatId = it.chatId,
                    targetType = it.targetType,
                    topicId = it.topicId,
                    topicName = it.topicName
                )
            },
            templates = templates.map {
                TemplateBackupItem(
                    name = it.name,
                    category = it.category,
                    body = it.body,
                    parseMode = it.parseMode
                )
            },
            holidays = holidays.map {
                HolidayBackupItem(
                    dateIso = it.dateIso,
                    label = it.label
                )
            }
        )
        return backupAdapter.toJson(payload)
    }

    fun parseBackupJson(rawJson: String): TelePulseBackupPayload? {
        if (rawJson.length > MAX_BACKUP_CHARS) return null
        val parsed = try {
            backupAdapter.fromJson(rawJson)
        } catch (_: Exception) {
            null
        } ?: return null

        val isoDateRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")
        val validIntervalUnits = setOf("MINUTES", "HOURS", "DAYS")
        val validParseModes = setOf("NONE", "HTML", "MARKDOWN_V2")
        val validTargetTypes = setOf("GROUP", "INDIVIDUAL")

        val sanitizedSchedules = parsed.schedules
            .take(MAX_IMPORT_ITEMS)
            .filter { s ->
                s.title.isNotBlank() &&
                    s.message.isNotBlank() &&
                    (s.chatIdOverride.isBlank() || com.example.data.model.ScheduleUtils.isValidChatIdFormat(s.chatIdOverride))
            }
            .map { s ->
                s.copy(
                    title = s.title.trim().take(120),
                    message = s.message.trim().take(4000),
                    chatIdOverride = s.chatIdOverride.trim().take(64),
                    messageThreadId = s.messageThreadId?.takeIf { it > 0 },
                    intervalValue = s.intervalValue.coerceIn(1L, 3650L),
                    intervalUnit = if (s.intervalUnit in validIntervalUnits) s.intervalUnit else "DAYS",
                    startHour = s.startHour.coerceIn(0, 23),
                    startMinute = s.startMinute.coerceIn(0, 59),
                    activeDaysCsv = com.example.data.model.IsoWeekday.toCsv(
                        com.example.data.model.IsoWeekday.parseCsv(s.activeDaysCsv)
                    ),
                    parseMode = if (s.parseMode in validParseModes) s.parseMode else "NONE"
                )
            }

        val sanitizedGroups = parsed.groups
            .take(MAX_IMPORT_ITEMS)
            .filter { g ->
                g.name.isNotBlank() && com.example.data.model.ScheduleUtils.isValidChatIdFormat(g.chatId)
            }
            .map { g ->
                g.copy(
                    name = g.name.trim().take(80),
                    chatId = g.chatId.trim().take(64),
                    targetType = if (g.targetType in validTargetTypes) g.targetType else "GROUP",
                    topicId = g.topicId?.takeIf { it > 0 },
                    topicName = g.topicName.trim().take(80)
                )
            }

        val sanitizedTemplates = parsed.templates
            .take(MAX_IMPORT_ITEMS)
            .filter { it.name.isNotBlank() && it.body.isNotBlank() }
            .map { t ->
                t.copy(
                    name = t.name.trim().take(80),
                    category = t.category.trim().ifBlank { "Office" }.take(40),
                    body = t.body.trim().take(4000),
                    parseMode = if (t.parseMode in validParseModes) t.parseMode else "NONE"
                )
            }

        val sanitizedHolidays = parsed.holidays
            .take(MAX_IMPORT_ITEMS)
            .filter { isoDateRegex.matches(it.dateIso.trim()) }
            .map { h ->
                h.copy(
                    dateIso = h.dateIso.trim(),
                    label = h.label.trim().ifBlank { "Company Holiday" }.take(80)
                )
            }

        return parsed.copy(
            schedules = sanitizedSchedules,
            groups = sanitizedGroups,
            templates = sanitizedTemplates,
            holidays = sanitizedHolidays
        )
    }

    fun serializeLogsCsv(logs: List<DeliveryLogEntity>): String {
        val isoFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("Timestamp,Schedule,Chat ID,Status,Telegram Message ID,Detail,Message Preview")
        for (log in logs) {
            val formattedTime = isoFormatter.format(Date(log.timestamp))
            sb.append(csvCell(formattedTime)).append(',')
            sb.append(csvCell(log.scheduleTitle)).append(',')
            sb.append(csvCell(log.chatId)).append(',')
            sb.append(csvCell(log.status)).append(',')
            sb.append(csvCell(log.telegramMessageId?.toString().orEmpty())).append(',')
            sb.append(csvCell(log.detail)).append(',')
            sb.appendLine(csvCell(log.messagePreview))
        }
        return sb.toString()
    }

    fun serializeCollectedReportsCsv(reports: List<com.example.data.local.CollectedReportEntity>): String {
        val isoFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("Received At,Prompt Schedule,Sender Name,Telegram User ID,Username,Chat ID,Response")
        for (report in reports) {
            val formattedTime = isoFormatter.format(Date(report.receivedAt))
            sb.append(csvCell(formattedTime)).append(',')
            sb.append(csvCell(report.scheduleTitle)).append(',')
            sb.append(csvCell(report.senderName)).append(',')
            sb.append(csvCell(report.senderUserId)).append(',')
            sb.append(csvCell(report.senderUsername)).append(',')
            sb.append(csvCell(report.chatId)).append(',')
            sb.appendLine(csvCell(report.responseText))
        }
        return sb.toString()
    }

    internal fun csvCell(raw: String): String {
        // Neutralize spreadsheet formula injection including leading whitespace/tab/CR variants
        val trimmedStart = raw.trimStart { it == ' ' || it == '\t' || it == '\r' || it == '\n' }
        val needsQuotePrefix = raw.isNotEmpty() && (
            raw[0] == '\t' || raw[0] == '\r' ||
                (trimmedStart.isNotEmpty() && trimmedStart[0] in listOf('=', '+', '-', '@'))
            )
        val safe = if (needsQuotePrefix) "'$raw" else raw
        val escaped = safe.replace("\"", "\"\"").replace("\r", " ").replace("\n", " ")
        return "\"$escaped\""
    }

    companion object {
        const val MAX_BACKUP_BYTES = 2 * 1024 * 1024 // 2 MB cap on JSON backup import
        private const val MAX_BACKUP_CHARS = 2 * 1024 * 1024
        private const val MAX_IMPORT_ITEMS = 200
    }
}
