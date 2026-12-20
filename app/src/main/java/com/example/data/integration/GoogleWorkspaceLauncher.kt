package com.example.data.integration

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import com.example.domain.ParsedTaskDraft
import com.example.domain.RecurrenceRule
import com.example.domain.ScheduleFormatters
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

sealed interface LaunchOutcome {
    data object OpenedNativeCalendar : LaunchOutcome
    data object OpenedWebCalendar : LaunchOutcome
    data object OpenedNativeTasks : LaunchOutcome
    data object OpenedWebTasks : LaunchOutcome
    data object CopiedFallback : LaunchOutcome
}

object GoogleWorkspaceLauncher {
    private const val PKG_GOOGLE_CALENDAR = "com.google.android.calendar"
    private const val PKG_GOOGLE_TASKS = "com.google.android.apps.tasks"

    private val webDateFmt = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val webDateTimeFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    fun launchCalendarInsert(context: Context, draft: ParsedTaskDraft): LaunchOutcome {
        val zone = ZoneId.systemDefault()
        val effectiveDate = draft.date ?: LocalDate.now()
        val isAllDay = draft.isAllDay || draft.time == null

        val beginMillis: Long
        val endMillis: Long
        if (isAllDay) {
            beginMillis = effectiveDate.atStartOfDay(zone).toInstant().toEpochMilli()
            endMillis = effectiveDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        } else {
            val start = LocalDateTime.of(effectiveDate, draft.time)
            val end = start.plusMinutes(draft.durationMinutes.toLong())
            beginMillis = start.atZone(zone).toInstant().toEpochMilli()
            endMillis = end.atZone(zone).toInstant().toEpochMilli()
        }

        val baseIntent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, draft.title)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMillis)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMillis)
            putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, isAllDay)
            if (draft.notes.isNotBlank()) {
                putExtra(CalendarContract.Events.DESCRIPTION, draft.notes)
                putExtra(CalendarContract.Events.EVENT_LOCATION, draft.notes)
            }
            draft.recurrence.rrule?.let { rrule ->
                putExtra(CalendarContract.Events.RRULE, rrule)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        // Prefer Google Calendar explicitly if available
        val googleCalIntent = Intent(baseIntent).setPackage(PKG_GOOGLE_CALENDAR)
        if (googleCalIntent.resolveActivity(context.packageManager) != null) {
            return runCatching {
                context.startActivity(googleCalIntent)
                LaunchOutcome.OpenedNativeCalendar
            }.getOrElse {
                openWebCalendar(context, draft, effectiveDate, isAllDay)
            }
        }

        // Fall back to any installed calendar handler
        if (baseIntent.resolveActivity(context.packageManager) != null) {
            return runCatching {
                context.startActivity(baseIntent)
                LaunchOutcome.OpenedNativeCalendar
            }.getOrElse {
                openWebCalendar(context, draft, effectiveDate, isAllDay)
            }
        }

        return openWebCalendar(context, draft, effectiveDate, isAllDay)
    }

    fun launchGoogleTasksHandoff(context: Context, draft: ParsedTaskDraft): LaunchOutcome {
        val summaryText = buildTasksClipboardText(draft)
        copyToClipboard(context, "Terse Task", summaryText)

        val detailsText = buildTasksDetailsText(draft)
        val tasksShareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            if (detailsText.isNotBlank()) {
                putExtra(Intent.EXTRA_SUBJECT, draft.title)
                putExtra(Intent.EXTRA_TEXT, detailsText)
            } else {
                putExtra(Intent.EXTRA_TEXT, draft.title)
            }
            setPackage(PKG_GOOGLE_TASKS)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        if (tasksShareIntent.resolveActivity(context.packageManager) != null) {
            return runCatching {
                context.startActivity(tasksShareIntent)
                LaunchOutcome.OpenedNativeTasks
            }.getOrElse {
                openWebTasks(context)
            }
        }

        // Try launching Google Tasks directly
        val launchIntent = context.packageManager.getLaunchIntentForPackage(PKG_GOOGLE_TASKS)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(launchIntent)
                LaunchOutcome.OpenedNativeTasks
            }.getOrElse {
                openWebTasks(context)
            }
        }

        return openWebTasks(context)
    }

    fun openCalendarApp(context: Context): LaunchOutcome {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(PKG_GOOGLE_CALENDAR)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(launchIntent)
                LaunchOutcome.OpenedNativeCalendar
            }.getOrElse {
                openCalendarHomeWeb(context)
            }
        }
        val genericCalIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_CALENDAR)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (genericCalIntent.resolveActivity(context.packageManager) != null) {
            return runCatching {
                context.startActivity(genericCalIntent)
                LaunchOutcome.OpenedNativeCalendar
            }.getOrElse {
                openCalendarHomeWeb(context)
            }
        }
        return openCalendarHomeWeb(context)
    }

    fun isTasksAppInstalled(context: Context): Boolean {
        val pm = context.packageManager
        if (pm.getLaunchIntentForPackage(PKG_GOOGLE_TASKS) != null) return true
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            setPackage(PKG_GOOGLE_TASKS)
        }
        return shareIntent.resolveActivity(pm) != null
    }

    fun openTasksApp(context: Context): LaunchOutcome {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(PKG_GOOGLE_TASKS)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(launchIntent)
                LaunchOutcome.OpenedNativeTasks
            }.getOrElse {
                openWebTasks(context)
            }
        }
        return openWebTasks(context)
    }

    private fun openCalendarHomeWeb(context: Context): LaunchOutcome {
        val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://calendar.google.com/")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(browserIntent)
            LaunchOutcome.OpenedWebCalendar
        }.getOrElse {
            LaunchOutcome.CopiedFallback
        }
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun buildTasksClipboardText(draft: ParsedTaskDraft): String {
        val details = buildTasksDetailsText(draft)
        return if (details.isBlank()) draft.title else "${draft.title}\n$details"
    }

    private fun buildTasksDetailsText(draft: ParsedTaskDraft): String {
        val parts = mutableListOf<String>()
        val dateStr = draft.date?.let { ScheduleFormatters.formatDateLabel(it) }
        val timeStr = if (draft.isAllDay) "All day" else draft.time?.let { ScheduleFormatters.formatTimeLabel(it, false) }
        val whenParts = listOfNotNull(dateStr, timeStr).joinToString(" · ")
        if (whenParts.isNotBlank()) parts += whenParts
        if (draft.recurrence != RecurrenceRule.NONE) parts += "Repeats ${draft.recurrence.label}"
        if (draft.notes.isNotBlank()) parts += draft.notes
        return parts.joinToString("\n")
    }

    private fun openWebCalendar(
        context: Context,
        draft: ParsedTaskDraft,
        effectiveDate: LocalDate,
        isAllDay: Boolean,
    ): LaunchOutcome {
        val datesParam = if (isAllDay) {
            "${effectiveDate.format(webDateFmt)}/${effectiveDate.plusDays(1).format(webDateFmt)}"
        } else {
            val start = LocalDateTime.of(effectiveDate, draft.time)
            val end = start.plusMinutes(draft.durationMinutes.toLong())
            "${start.format(webDateTimeFmt)}/${end.format(webDateTimeFmt)}"
        }
        val titleEnc = encode(draft.title)
        val detailsEnc = encode(draft.notes)
        val recurParam = draft.recurrence.rrule?.let { "&recur=${encode("RRULE:$it")}" }.orEmpty()
        val url = "https://calendar.google.com/calendar/render?action=TEMPLATE&text=$titleEnc&dates=$datesParam&details=$detailsEnc$recurParam"

        val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(browserIntent)
            LaunchOutcome.OpenedWebCalendar
        }.getOrElse {
            copyToClipboard(context, "Terse Event", buildTasksClipboardText(draft))
            LaunchOutcome.CopiedFallback
        }
    }

    private fun openWebTasks(context: Context): LaunchOutcome {
        val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://tasks.google.com/")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(browserIntent)
            LaunchOutcome.OpenedWebTasks
        }.getOrElse {
            LaunchOutcome.CopiedFallback
        }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.toString())
}
