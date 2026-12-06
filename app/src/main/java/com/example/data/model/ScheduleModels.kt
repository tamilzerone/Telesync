package com.example.data.model

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class IntervalUnit(val label: String, val shortLabel: String, val toMinutesFactor: Long) {
    MINUTES("Minutes", "min", 1L),
    HOURS("Hours", "hr", 60L),
    DAYS("Days", "day", 1440L);

    fun toTotalMinutes(value: Long): Long = (value.coerceAtLeast(1L)) * toMinutesFactor

    companion object {
        fun fromName(name: String): IntervalUnit =
            entries.firstOrNull { it.name == name } ?: HOURS
    }
}

enum class TelegramParseMode(val label: String, val apiValue: String?) {
    NONE("Plain Text", null),
    HTML("HTML", "HTML"),
    MARKDOWN_V2("MarkdownV2", "MarkdownV2");

    companion object {
        fun fromName(name: String): TelegramParseMode =
            entries.firstOrNull { it.name == name } ?: NONE
    }
}

enum class DeliveryStatus(val label: String) {
    SENT("Sent"),
    FAILED("Failed"),
    SKIPPED("Skipped");

    companion object {
        fun fromName(name: String?): DeliveryStatus? =
            entries.firstOrNull { it.name == name }
    }
}

enum class ScheduleType(val label: String, val badge: String) {
    REMINDER("Text Reminder", "REMINDER"),
    REPORT_COLLECTOR("Report Collector", "REPORT"),
    POLL("Check-In Poll", "POLL");

    companion object {
        fun fromName(name: String?): ScheduleType =
            entries.firstOrNull { it.name == name } ?: REMINDER
    }
}

data class PollPreset(
    val title: String,
    val question: String,
    val options: List<String>
)

object OfficePollPresets {
    val defaults = listOf(
        PollPreset(
            title = "Morning Attendance Check-In",
            question = "Good morning! Where are you working from today ({{date}})?",
            options = listOf("In Office", "Work From Home", "On Leave", "Half Day")
        ),
        PollPreset(
            title = "Office Lunch Headcount",
            question = "Team lunch headcount for {{day}} ({{date}}) — who's joining?",
            options = listOf("Joining Team Lunch", "Bringing Own Lunch", "Out of Office")
        ),
        PollPreset(
            title = "Standup Readiness",
            question = "Daily Standup status check ({{time}}):",
            options = listOf("On Track", "Need Help / Blocked", "Async Update Only")
        )
    )
}

/**
 * ISO-8601 style weekday indices: 1 = Monday .. 7 = Sunday.
 */
enum class IsoWeekday(val isoNumber: Int, val shortLetter: String, val shortName: String) {
    MONDAY(1, "M", "Mon"),
    TUESDAY(2, "T", "Tue"),
    WEDNESDAY(3, "W", "Wed"),
    THURSDAY(4, "T", "Thu"),
    FRIDAY(5, "F", "Fri"),
    SATURDAY(6, "S", "Sat"),
    SUNDAY(7, "S", "Sun");

    companion object {
        val ALL_DAYS: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7)
        val WEEKDAYS: Set<Int> = setOf(1, 2, 3, 4, 5)
        val MWF: Set<Int> = setOf(1, 3, 5)

        fun fromCalendarDay(calendarDayOfWeek: Int): Int = when (calendarDayOfWeek) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            Calendar.SUNDAY -> 7
            else -> 1
        }

        fun parseCsv(csv: String): Set<Int> {
            val parsed = csv.split(",")
                .mapNotNull { it.trim().toIntOrNull() }
                .filter { it in 1..7 }
                .toSet()
            return parsed.ifEmpty { WEEKDAYS }
        }

        fun toCsv(days: Set<Int>): String =
            days.filter { it in 1..7 }.sorted().ifEmpty { WEEKDAYS.toList() }.joinToString(",")

        fun formatSummary(days: Set<Int>): String {
            val clean = days.filter { it in 1..7 }.toSet()
            return when {
                clean == ALL_DAYS -> "Every day"
                clean == WEEKDAYS -> "Mon–Fri"
                clean == setOf(6, 7) -> "Weekends"
                clean.isEmpty() -> "Mon–Fri"
                else -> entries.filter { it.isoNumber in clean }.joinToString(", ") { it.shortName }
            }
        }
    }
}

data class BotConfig(
    val botToken: String = "",
    val defaultChatId: String = "",
    val botUsername: String = "",
    val botDisplayName: String = "",
    val notifyOnSend: Boolean = true,
    val isSchedulerPaused: Boolean = false
) {
    val hasToken: Boolean get() = botToken.isNotBlank()
    val hasDefaultChat: Boolean get() = defaultChatId.isNotBlank()
    val isReady: Boolean get() = hasToken && hasDefaultChat
}

data class DetectedTelegramChat(
    val chatId: String,
    val title: String,
    val type: String
)

object ScheduleUtils {
    const val MIN_WORKMANAGER_MINUTES = 15L

    private val botTokenRegex = Regex("^\\d{5,}:[A-Za-z0-9_-]{20,}$")
    private val chatIdRegex = Regex("^(-?\\d{5,}|@[A-Za-z][A-Za-z0-9_]{3,})$")

    fun sanitizeBotToken(raw: String): String =
        raw.replace("\r", "").replace("\n", "").trim()

    fun sanitizeChatId(raw: String): String =
        raw.replace("\r", "").replace("\n", "").trim()

    fun isValidBotTokenFormat(token: String): Boolean =
        botTokenRegex.matches(sanitizeBotToken(token))

    fun isValidChatIdFormat(chatId: String): Boolean =
        chatIdRegex.matches(sanitizeChatId(chatId))

    fun formatCadence(intervalValue: Long, unit: IntervalUnit): String {
        val plural = if (intervalValue == 1L) unit.shortLabel else "${unit.shortLabel}s"
        return when {
            unit == IntervalUnit.DAYS && intervalValue == 1L -> "Daily"
            unit == IntervalUnit.DAYS && intervalValue == 7L -> "Weekly"
            else -> "Every $intervalValue $plural"
        }
    }

    fun formatClockTime(hour: Int, minute: Int): String {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        return String.format(Locale.US, "%02d:%02d", h, m)
    }

    fun toIsoDate(millis: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return fmt.format(Date(millis))
    }

    fun formatIsoDatePretty(dateIso: String): String {
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val parsed = parser.parse(dateIso) ?: return dateIso
            SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault()).format(parsed)
        } catch (_: Exception) {
            dateIso
        }
    }

    fun formatTimestamp(millis: Long): String {
        val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
        return fmt.format(Date(millis))
    }

    fun expandMessageTemplate(
        template: String,
        scheduleTitle: String,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val now = Date(nowMillis)
        val dateStr = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(now)
        val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        val dayStr = SimpleDateFormat("EEEE", Locale.getDefault()).format(now)
        return template
            .replace("{{date}}", dateStr)
            .replace("{{time}}", timeStr)
            .replace("{{day}}", dayStr)
            .replace("{{schedule}}", scheduleTitle)
    }

    fun isoWeekdayOf(millis: Long): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        return IsoWeekday.fromCalendarDay(cal.get(Calendar.DAY_OF_WEEK))
    }

    fun isDateAllowed(
        millis: Long,
        activeDays: Set<Int>,
        holidayDatesIso: Set<String>
    ): Boolean {
        val day = isoWeekdayOf(millis)
        if (day !in activeDays) return false
        if (holidayDatesIso.isNotEmpty() && toIsoDate(millis) in holidayDatesIso) return false
        return true
    }

    /**
     * Computes initial delay until the next occurrence of [startHour]:[startMinute]
     * anchored to the recurring interval.
     */
    fun computeInitialDelayMillis(
        startHour: Int,
        startMinute: Int,
        intervalMinutes: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val safeIntervalMinutes = intervalMinutes.coerceAtLeast(MIN_WORKMANAGER_MINUTES)
        val target = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, startHour.coerceIn(0, 23))
            set(Calendar.MINUTE, startMinute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val intervalMs = TimeUnit.MINUTES.toMillis(safeIntervalMinutes)
        if (target.timeInMillis <= nowMillis) {
            if (safeIntervalMinutes >= 1440L) {
                target.add(Calendar.DAY_OF_YEAR, 1)
            } else {
                val diff = nowMillis - target.timeInMillis
                val steps = (diff / intervalMs) + 1L
                target.timeInMillis += steps * intervalMs
            }
        }
        return (target.timeInMillis - nowMillis).coerceAtLeast(0L)
    }

    /**
     * Computes the next actual dispatch epoch millis respecting:
     * - custom recurring interval & clock anchor
     * - custom active days of week
     * - company holiday skip dates
     * - optional one-time snooze ([skipNextRun])
     */
    fun computeNextRunTimestampMillis(
        startHour: Int,
        startMinute: Int,
        intervalMinutes: Long,
        activeDays: Set<Int>,
        holidayDatesIso: Set<String> = emptySet(),
        skipNextRun: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val safeIntervalMinutes = intervalMinutes.coerceAtLeast(MIN_WORKMANAGER_MINUTES)
        val intervalMs = TimeUnit.MINUTES.toMillis(safeIntervalMinutes)
        var candidate = nowMillis + computeInitialDelayMillis(
            startHour = startHour,
            startMinute = startMinute,
            intervalMinutes = safeIntervalMinutes,
            nowMillis = nowMillis
        )
        var remainingSkips = if (skipNextRun) 1 else 0
        var guard = 0
        while (guard < 2500) {
            if (isDateAllowed(candidate, activeDays, holidayDatesIso)) {
                if (remainingSkips == 0) {
                    return candidate
                }
                remainingSkips--
            }
            candidate += intervalMs
            guard++
        }
        return candidate
    }

    fun formatStatusTimestamp(millis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val targetCal = Calendar.getInstance().apply { timeInMillis = millis }
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val timePart = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))

        val sameYear = targetCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR)
        val dayDiff = if (sameYear) {
            targetCal.get(Calendar.DAY_OF_YEAR) - nowCal.get(Calendar.DAY_OF_YEAR)
        } else {
            Int.MAX_VALUE
        }

        return when (dayDiff) {
            0 -> "Today, $timePart"
            1 -> "Tomorrow, $timePart"
            -1 -> "Yesterday, $timePart"
            else -> SimpleDateFormat("EEE, MMM d • HH:mm", Locale.getDefault()).format(Date(millis))
        }
    }

    fun formatRelativeTime(targetMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val diffMs = targetMillis - nowMillis
        val absMinutes = kotlin.math.abs(diffMs) / 60_000L
        return when {
            absMinutes < 1L -> if (diffMs >= 0L) "in <1 min" else "just now"
            absMinutes < 60L -> if (diffMs >= 0L) "in ${absMinutes}m" else "${absMinutes}m ago"
            absMinutes < 1440L -> {
                val hours = absMinutes / 60L
                val mins = absMinutes % 60L
                val span = if (mins == 0L) "${hours}h" else "${hours}h ${mins}m"
                if (diffMs >= 0L) "in $span" else "$span ago"
            }
            else -> {
                val days = absMinutes / 1440L
                val span = if (days == 1L) "1 day" else "$days days"
                if (diffMs >= 0L) "in $span" else "$span ago"
            }
        }
    }
}
