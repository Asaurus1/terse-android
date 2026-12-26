package com.example.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

enum class TaskDestination(val label: String) {
    CALENDAR("Google Calendar"),
    TASKS("Google Tasks"),
}

enum class RecurrenceRule(val label: String, val rrule: String?) {
    NONE("One-time", null),
    DAILY("Daily", "FREQ=DAILY"),
    WEEKDAYS("Weekdays", "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"),
    WEEKLY("Weekly", "FREQ=WEEKLY"),
    MONTHLY("Monthly", "FREQ=MONTHLY"),
    YEARLY("Yearly", "FREQ=YEARLY"),
}

enum class ParseEngineSource(val shortLabel: String) {
    GEMINI_NANO("Gemini Nano · AICore"),
    ON_DEVICE_PARSER("On-Device Parser"),
}

enum class EngineModePref(val label: String) {
    AUTO("AICore → Local"),
    LOCAL_ONLY("Local parser only"),
}

enum class ThemeModePref(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

enum class TaskHandoffMode(val label: String) {
    CALENDAR_FOR_DATED("Calendar if dated"),
    TASK_ACTION_BETA("Task action (beta)"),
    GOOGLE_ACCOUNT("Google account"),
}

data class TempoPreferences(
    val defaultDurationMinutes: Int = 30,
    val morningHour: Int = 9,
    val afternoonHour: Int = 14,
    val eveningHour: Int = 18,
    val engineMode: EngineModePref = EngineModePref.AUTO,
    val devModeEnabled: Boolean = false,
    val simulateActionsEnabled: Boolean = false,
    val bottomLayoutEnabled: Boolean = false,
    val themeMode: ThemeModePref = ThemeModePref.SYSTEM,
    val handoffMode: TaskHandoffMode = TaskHandoffMode.CALENDAR_FOR_DATED,
    val googleTasksEnabled: Boolean = true,
    val experimentalDatedTasksEnabled: Boolean = false,
    val googleAccountConnected: Boolean = false,
) {
    val shouldSimulateActions: Boolean
        get() = devModeEnabled && simulateActionsEnabled
}

sealed interface AiCoreStatus {
    data object Checking : AiCoreStatus
    data object Available : AiCoreStatus
    data object Downloadable : AiCoreStatus
    data class Downloading(val bytesDownloaded: Long) : AiCoreStatus
    data class Unavailable(val reason: String) : AiCoreStatus
    data class Failed(val message: String) : AiCoreStatus
}

data class ParsedTaskDraft(
    val rawInput: String,
    val title: String,
    val date: LocalDate?,
    val time: LocalTime?,
    val isAllDay: Boolean,
    val durationMinutes: Int,
    val destination: TaskDestination,
    val recurrence: RecurrenceRule = RecurrenceRule.NONE,
    val notes: String = "",
    val engineSource: ParseEngineSource = ParseEngineSource.ON_DEVICE_PARSER,
    val matchedTokens: List<String> = emptyList(),
    val hasExplicitDuration: Boolean = false,
)

object ScheduleFormatters {
    private val dayFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")
    private val dayWithYearFormatter = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
    private val timeFormatter = DateTimeFormatter.ofPattern("h:mm a")

    fun formatDateLabel(date: LocalDate?, today: LocalDate = LocalDate.now()): String {
        if (date == null) return "No date"
        return when (date) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            today.minusDays(1) -> "Yesterday"
            else -> {
                if (date.year == today.year) date.format(dayFormatter)
                else date.format(dayWithYearFormatter)
            }
        }
    }

    fun formatTimeLabel(time: LocalTime?, isAllDay: Boolean): String {
        if (isAllDay) return "All day"
        if (time == null) return "No time"
        return time.format(timeFormatter)
    }

    fun formatDurationLabel(minutes: Int, isAllDay: Boolean): String {
        if (isAllDay) return "All day"
        return when {
            minutes < 60 -> "${minutes}m"
            minutes % 60 == 0 -> "${minutes / 60}h"
            else -> "${minutes / 60}h ${minutes % 60}m"
        }
    }

    fun formatRelativeHint(date: LocalDate?, time: LocalTime?, isAllDay: Boolean, today: LocalDate = LocalDate.now()): String {
        if (date == null) return "Unscheduled · pick a date to time-block"
        val daysBetween = ChronoUnit.DAYS.between(today, date)
        val dayPart = when {
            daysBetween == 0L -> "Today"
            daysBetween == 1L -> "Tomorrow"
            daysBetween > 1L && daysBetween < 14L -> "In $daysBetween days"
            daysBetween < 0L -> "${-daysBetween}d ago"
            else -> date.format(dayFormatter)
        }
        return if (isAllDay || time == null) {
            "$dayPart · All day"
        } else {
            "$dayPart · ${time.format(timeFormatter)}"
        }
    }
}
