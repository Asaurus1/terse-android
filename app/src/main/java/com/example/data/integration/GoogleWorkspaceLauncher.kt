package com.example.data.integration

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import com.example.domain.ParsedTaskDraft
import com.example.domain.TaskDestination
import com.example.domain.TaskHandoffMode
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class ResolvedHandoffTarget {
    CALENDAR_INTENT,
    TASKS_SHARE_INTENT,
    SPECIAL_TASK_ACTION_INTENT,
    GOOGLE_TASKS_API,
    GOOGLE_CALENDAR_API,
}

sealed interface LaunchOutcome {
    data object OpenedNativeCalendar : LaunchOutcome
    data object OpenedWebCalendar : LaunchOutcome
    data object OpenedNativeTasks : LaunchOutcome
    data object OpenedWebTasks : LaunchOutcome
    data object OpenedTaskAction : LaunchOutcome
    data object AddedViaTasksApi : LaunchOutcome
    data object AddedViaCalendarApi : LaunchOutcome
    data object NeedsGoogleAuth : LaunchOutcome
    data class ApiError(val message: String) : LaunchOutcome
    data object CopiedFallback : LaunchOutcome
}

object GoogleWorkspaceLauncher {
    private const val PKG_GOOGLE_CALENDAR = "com.google.android.calendar"
    private const val PKG_GOOGLE_TASKS = "com.google.android.apps.tasks"

    private val webDateFmt = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val webDateTimeFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    const val ACTION_GOOGLE_CALENDAR_TASK_INSERT = "com.google.android.calendar.TASK_INSERT"
    const val MIME_TASK = "vnd.android.cursor.item/task"
    const val ACTION_CREATE_TASK = "actions.intent.CREATE_TASK"

    data class HandoffPreview(
        val target: ResolvedHandoffTarget,
        val label: String,
        val isCalendarStyle: Boolean,
    )

    /**
     * Pure routing function choosing the handoff transport based on the user's selected mode
     * and the actual capabilities of each Android / Google endpoint.
     */
    fun resolveHandoffTarget(
        draft: ParsedTaskDraft,
        mode: TaskHandoffMode,
        googleTasksEnabled: Boolean = true,
    ): ResolvedHandoffTarget {
        if (!googleTasksEnabled) {
            return if (mode == TaskHandoffMode.GOOGLE_ACCOUNT) {
                ResolvedHandoffTarget.GOOGLE_CALENDAR_API
            } else {
                ResolvedHandoffTarget.CALENDAR_INTENT
            }
        }

        val hasDate = draft.date != null
        val hasTimeOfDay = !draft.isAllDay && draft.time != null

        if (draft.destination == TaskDestination.CALENDAR) {
            return if (mode == TaskHandoffMode.GOOGLE_ACCOUNT) {
                ResolvedHandoffTarget.GOOGLE_CALENDAR_API
            } else {
                ResolvedHandoffTarget.CALENDAR_INTENT
            }
        }

        return when (mode) {
            TaskHandoffMode.CALENDAR_FOR_DATED -> {
                if (hasDate) ResolvedHandoffTarget.CALENDAR_INTENT
                else ResolvedHandoffTarget.TASKS_SHARE_INTENT
            }
            TaskHandoffMode.TASK_ACTION_BETA -> {
                when {
                    hasTimeOfDay -> ResolvedHandoffTarget.CALENDAR_INTENT
                    hasDate -> ResolvedHandoffTarget.SPECIAL_TASK_ACTION_INTENT
                    else -> ResolvedHandoffTarget.TASKS_SHARE_INTENT
                }
            }
            TaskHandoffMode.GOOGLE_ACCOUNT -> {
                if (hasTimeOfDay) ResolvedHandoffTarget.GOOGLE_CALENDAR_API
                else ResolvedHandoffTarget.GOOGLE_TASKS_API
            }
        }
    }

    /**
     * User-facing preview metadata matching where [draft] will actually be sent under [mode].
     */
    fun describeHandoff(
        draft: ParsedTaskDraft,
        mode: TaskHandoffMode,
        googleTasksEnabled: Boolean = true,
    ): HandoffPreview {
        val target = resolveHandoffTarget(draft, mode, googleTasksEnabled)
        return when (target) {
            ResolvedHandoffTarget.CALENDAR_INTENT,
            ResolvedHandoffTarget.GOOGLE_CALENDAR_API -> HandoffPreview(
                target = target,
                label = "Calendar",
                isCalendarStyle = true,
            )
            ResolvedHandoffTarget.SPECIAL_TASK_ACTION_INTENT -> HandoffPreview(
                target = target,
                label = "Task (exp)",
                isCalendarStyle = false,
            )
            ResolvedHandoffTarget.TASKS_SHARE_INTENT,
            ResolvedHandoffTarget.GOOGLE_TASKS_API -> HandoffPreview(
                target = target,
                label = "Tasks",
                isCalendarStyle = false,
            )
        }
    }

    fun buildSpecialTaskInsertIntent(
        draft: ParsedTaskDraft,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Intent = Intent(Intent.ACTION_INSERT).apply {
        type = MIME_TASK
        putExtra(CalendarContract.Events.TITLE, draft.title)
        if (draft.notes.isNotBlank()) {
            putExtra(CalendarContract.Events.DESCRIPTION, draft.notes)
        }
        draft.date?.let { date ->
            val beginMillis = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val endMillis = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMillis)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMillis)
            putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
        }
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun buildCreateTaskActionIntent(draft: ParsedTaskDraft): Intent =
        Intent(ACTION_CREATE_TASK).apply {
            putExtra("name", draft.title)
            if (draft.notes.isNotBlank()) {
                putExtra("description", draft.notes)
            }
            draft.date?.let { date ->
                putExtra("dueDate", date.format(DateTimeFormatter.ISO_LOCAL_DATE))
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildGoogleCalendarTaskInsertIntent(
        draft: ParsedTaskDraft,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Intent = Intent(ACTION_GOOGLE_CALENDAR_TASK_INSERT).apply {
        setPackage(PKG_GOOGLE_CALENDAR)
        putExtra("title", draft.title)
        if (draft.notes.isNotBlank()) {
            putExtra("description", draft.notes)
        }
        draft.date?.let { date ->
            val beginMillis = date.atStartOfDay(zone).toInstant().toEpochMilli()
            putExtra("beginTime", beginMillis)
            putExtra("allDay", true)
        }
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * Experimental handoff for undated or date-only tasks:
     * 1) Google Calendar's internal `com.google.android.calendar.TASK_INSERT` (Tasker workaround)
     * 2) `ACTION_INSERT` with `vnd.android.cursor.item/task`
     * 3) Assistant `actions.intent.CREATE_TASK`
     * 4) Fallback to Calendar `ACTION_INSERT` if dated, or Tasks plain-text share (without schedule notes) if undated.
     */
    fun launchSpecialTaskAction(context: Context, draft: ParsedTaskDraft): LaunchOutcome {
        val pm = context.packageManager
        val gcalTaskIntent = buildGoogleCalendarTaskInsertIntent(draft)
        val gcalTaskMatch = gcalTaskIntent.resolveActivity(pm)
        if (gcalTaskMatch != null) {
            val result = runCatching { context.startActivity(gcalTaskIntent) }
            com.example.data.ai.TempoLogBuffer.log(
                "TaskAction",
                "$ACTION_GOOGLE_CALENDAR_TASK_INSERT -> ${gcalTaskMatch.packageName} ok=${result.isSuccess}" +
                    (result.exceptionOrNull()?.let { " err=${it::class.simpleName}: ${it.message}" }.orEmpty()),
            )
            if (result.isSuccess) return LaunchOutcome.OpenedTaskAction
        } else {
            com.example.data.ai.TempoLogBuffer.log("TaskAction", "No handler for $ACTION_GOOGLE_CALENDAR_TASK_INSERT")
        }

        val insertTaskIntent = buildSpecialTaskInsertIntent(draft)
        val insertMatch = insertTaskIntent.resolveActivity(pm)
        if (insertMatch != null) {
            val ok = runCatching { context.startActivity(insertTaskIntent) }.isSuccess
            com.example.data.ai.TempoLogBuffer.log("TaskAction", "ACTION_INSERT ($MIME_TASK) -> ${insertMatch.packageName} ok=$ok")
            if (ok) return LaunchOutcome.OpenedTaskAction
        } else {
            com.example.data.ai.TempoLogBuffer.log("TaskAction", "No handler for ACTION_INSERT ($MIME_TASK)")
        }

        val createTaskIntent = buildCreateTaskActionIntent(draft)
        val createMatch = createTaskIntent.resolveActivity(pm)
        if (createMatch != null) {
            val ok = runCatching { context.startActivity(createTaskIntent) }.isSuccess
            com.example.data.ai.TempoLogBuffer.log("TaskAction", "$ACTION_CREATE_TASK -> ${createMatch.packageName} ok=$ok")
            if (ok) return LaunchOutcome.OpenedTaskAction
        } else {
            com.example.data.ai.TempoLogBuffer.log("TaskAction", "No handler for $ACTION_CREATE_TASK")
        }

        val fallback = if (draft.date != null) "Calendar ACTION_INSERT" else "Tasks ACTION_SEND"
        com.example.data.ai.TempoLogBuffer.log("TaskAction", "Falling back to $fallback")
        return if (draft.date != null) {
            launchCalendarInsert(context, draft)
        } else {
            launchGoogleTasksHandoff(context, draft)
        }
    }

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

    fun launchGoogleTasksHandoff(
        context: Context,
        draft: ParsedTaskDraft,
    ): LaunchOutcome {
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
            com.example.data.ai.TempoLogBuffer.log("TasksShare", "Launching ACTION_SEND -> $PKG_GOOGLE_TASKS")
            return runCatching {
                context.startActivity(tasksShareIntent)
                LaunchOutcome.OpenedNativeTasks
            }.getOrElse {
                com.example.data.ai.TempoLogBuffer.log("TasksShare", "ACTION_SEND failed: ${it.message}")
                openWebTasks(context)
            }
        }
        com.example.data.ai.TempoLogBuffer.log("TasksShare", "No ACTION_SEND handler on $PKG_GOOGLE_TASKS")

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

    internal fun buildTasksDetailsText(draft: ParsedTaskDraft): String = draft.notes.trim()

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
