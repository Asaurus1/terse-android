package com.example

import android.content.Intent
import android.provider.CalendarContract
import com.example.data.ai.AiCoreTaskEngine
import com.example.data.integration.GoogleWorkspaceApiClient
import com.example.data.integration.GoogleWorkspaceLauncher
import com.example.data.integration.ResolvedHandoffTarget
import com.example.domain.ParsedTaskDraft
import com.example.domain.RecurrenceRule
import com.example.domain.TaskDestination
import com.example.domain.TaskHandoffMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GoogleWorkspaceHandoffTest {
    private val sampleDate = LocalDate.of(2026, 12, 21)
    private val sampleZone = ZoneId.of("America/Los_Angeles")

    private val calendarEvent = ParsedTaskDraft(
        rawInput = "Dentist Monday at 2:30pm for 45 min",
        title = "Dentist",
        date = sampleDate,
        time = LocalTime.of(14, 30),
        isAllDay = false,
        durationMinutes = 45,
        destination = TaskDestination.CALENDAR,
        recurrence = RecurrenceRule.WEEKLY,
        notes = "Downtown Clinic",
        hasExplicitDuration = true,
    )

    private val timedTask = ParsedTaskDraft(
        rawInput = "Call Maya Monday at 3pm",
        title = "Call Maya",
        date = sampleDate,
        time = LocalTime.of(15, 0),
        isAllDay = false,
        durationMinutes = 30,
        destination = TaskDestination.TASKS,
    )

    private val dateOnlyTask = ParsedTaskDraft(
        rawInput = "Buy milk Monday",
        title = "Buy milk",
        date = sampleDate,
        time = null,
        isAllDay = true,
        durationMinutes = 30,
        destination = TaskDestination.TASKS,
        notes = "Whole milk",
    )

    private val undatedTask = ParsedTaskDraft(
        rawInput = "Buy milk",
        title = "Buy milk",
        date = null,
        time = null,
        isAllDay = true,
        durationMinutes = 30,
        destination = TaskDestination.TASKS,
    )

    @Test
    fun calendarForDatedMode_routesDatedAndTimedTasksToCalendar() {
        assertEquals(
            ResolvedHandoffTarget.CALENDAR_INTENT,
            GoogleWorkspaceLauncher.resolveHandoffTarget(calendarEvent, TaskHandoffMode.CALENDAR_FOR_DATED),
        )
        assertEquals(
            ResolvedHandoffTarget.CALENDAR_INTENT,
            GoogleWorkspaceLauncher.resolveHandoffTarget(timedTask, TaskHandoffMode.CALENDAR_FOR_DATED),
        )
        assertEquals(
            ResolvedHandoffTarget.CALENDAR_INTENT,
            GoogleWorkspaceLauncher.resolveHandoffTarget(dateOnlyTask, TaskHandoffMode.CALENDAR_FOR_DATED),
        )
        assertEquals(
            ResolvedHandoffTarget.TASKS_SHARE_INTENT,
            GoogleWorkspaceLauncher.resolveHandoffTarget(undatedTask, TaskHandoffMode.CALENDAR_FOR_DATED),
        )
        assertEquals("Calendar", GoogleWorkspaceLauncher.describeHandoff(dateOnlyTask, TaskHandoffMode.CALENDAR_FOR_DATED).label)
        assertEquals("Tasks", GoogleWorkspaceLauncher.describeHandoff(undatedTask, TaskHandoffMode.CALENDAR_FOR_DATED).label)
        // Original classification is preserved inside Terse
        assertEquals(TaskDestination.TASKS, timedTask.destination)
        assertEquals(TaskDestination.TASKS, dateOnlyTask.destination)
    }

    @Test
    fun taskActionBetaMode_sendsTimeOfDayToCalendarAndDateOnlyToTaskAction() {
        assertEquals(
            ResolvedHandoffTarget.CALENDAR_INTENT,
            GoogleWorkspaceLauncher.resolveHandoffTarget(calendarEvent, TaskHandoffMode.TASK_ACTION_BETA),
        )
        assertEquals(
            ResolvedHandoffTarget.CALENDAR_INTENT,
            GoogleWorkspaceLauncher.resolveHandoffTarget(timedTask, TaskHandoffMode.TASK_ACTION_BETA),
        )
        assertEquals(
            ResolvedHandoffTarget.SPECIAL_TASK_ACTION_INTENT,
            GoogleWorkspaceLauncher.resolveHandoffTarget(dateOnlyTask, TaskHandoffMode.TASK_ACTION_BETA),
        )
        assertEquals(
            ResolvedHandoffTarget.TASKS_SHARE_INTENT,
            GoogleWorkspaceLauncher.resolveHandoffTarget(undatedTask, TaskHandoffMode.TASK_ACTION_BETA),
        )
        assertEquals("Task (exp)", GoogleWorkspaceLauncher.describeHandoff(dateOnlyTask, TaskHandoffMode.TASK_ACTION_BETA).label)
        assertEquals("Tasks", GoogleWorkspaceLauncher.describeHandoff(undatedTask, TaskHandoffMode.TASK_ACTION_BETA).label)
        assertEquals("Calendar", GoogleWorkspaceLauncher.describeHandoff(timedTask, TaskHandoffMode.TASK_ACTION_BETA).label)
    }

    @Test
    fun googleAccountMode_reservesCalendarApiForTimeOfDay() {
        assertEquals(
            ResolvedHandoffTarget.GOOGLE_CALENDAR_API,
            GoogleWorkspaceLauncher.resolveHandoffTarget(calendarEvent, TaskHandoffMode.GOOGLE_ACCOUNT),
        )
        assertEquals(
            ResolvedHandoffTarget.GOOGLE_CALENDAR_API,
            GoogleWorkspaceLauncher.resolveHandoffTarget(timedTask, TaskHandoffMode.GOOGLE_ACCOUNT),
        )
        assertEquals(
            ResolvedHandoffTarget.GOOGLE_TASKS_API,
            GoogleWorkspaceLauncher.resolveHandoffTarget(dateOnlyTask, TaskHandoffMode.GOOGLE_ACCOUNT),
        )
        assertEquals(
            ResolvedHandoffTarget.GOOGLE_TASKS_API,
            GoogleWorkspaceLauncher.resolveHandoffTarget(undatedTask, TaskHandoffMode.GOOGLE_ACCOUNT),
        )
    }

    @Test
    fun googleTasksDisabled_routesEverythingToCalendar() {
        listOf(TaskHandoffMode.CALENDAR_FOR_DATED, TaskHandoffMode.TASK_ACTION_BETA).forEach { mode ->
            assertEquals(
                ResolvedHandoffTarget.CALENDAR_INTENT,
                GoogleWorkspaceLauncher.resolveHandoffTarget(undatedTask, mode, googleTasksEnabled = false),
            )
            assertEquals(
                ResolvedHandoffTarget.CALENDAR_INTENT,
                GoogleWorkspaceLauncher.resolveHandoffTarget(dateOnlyTask, mode, googleTasksEnabled = false),
            )
            assertEquals(
                "Calendar",
                GoogleWorkspaceLauncher.describeHandoff(undatedTask, mode, googleTasksEnabled = false).label,
            )
        }
        assertEquals(
            ResolvedHandoffTarget.GOOGLE_CALENDAR_API,
            GoogleWorkspaceLauncher.resolveHandoffTarget(undatedTask, TaskHandoffMode.GOOGLE_ACCOUNT, googleTasksEnabled = false),
        )
        assertEquals(
            ResolvedHandoffTarget.GOOGLE_CALENDAR_API,
            GoogleWorkspaceLauncher.resolveHandoffTarget(dateOnlyTask, TaskHandoffMode.GOOGLE_ACCOUNT, googleTasksEnabled = false),
        )
    }

    @Test
    fun tasksApiPayload_setsDueDateRfc3339OnlyWhenDated() {
        val datedJson = GoogleWorkspaceApiClient.buildTasksApiPayload(dateOnlyTask)
        assertEquals("Buy milk", datedJson.getString("title"))
        assertEquals("Whole milk", datedJson.getString("notes"))
        assertEquals("2026-12-21T00:00:00.000Z", datedJson.getString("due"))

        val undatedJson = GoogleWorkspaceApiClient.buildTasksApiPayload(undatedTask)
        assertEquals("Buy milk", undatedJson.getString("title"))
        assertFalse(undatedJson.has("due"))
        assertFalse(undatedJson.has("notes"))
    }

    @Test
    fun calendarApiPayload_formatsTimedAndAllDayEvents() {
        val timedJson = GoogleWorkspaceApiClient.buildCalendarApiPayload(calendarEvent, sampleZone)
        assertEquals("Dentist", timedJson.getString("summary"))
        assertEquals("Downtown Clinic", timedJson.getString("description"))
        val start = timedJson.getJSONObject("start")
        val end = timedJson.getJSONObject("end")
        assertTrue(start.getString("dateTime").startsWith("2026-12-21T14:30:00"))
        assertTrue(end.getString("dateTime").startsWith("2026-12-21T15:15:00"))
        assertEquals("America/Los_Angeles", start.getString("timeZone"))
        assertEquals("RRULE:FREQ=WEEKLY", timedJson.getJSONArray("recurrence").getString(0))

        val allDayJson = GoogleWorkspaceApiClient.buildCalendarApiPayload(dateOnlyTask, sampleZone)
        assertEquals("2026-12-21", allDayJson.getJSONObject("start").getString("date"))
        assertEquals("2026-12-22", allDayJson.getJSONObject("end").getString("date"))
        assertFalse(allDayJson.has("recurrence"))
    }

    @Test
    fun specialTaskIntents_populateTitleNotesAndDate() {
        val gcalTaskIntent = GoogleWorkspaceLauncher.buildGoogleCalendarTaskInsertIntent(dateOnlyTask, sampleZone)
        assertEquals(GoogleWorkspaceLauncher.ACTION_GOOGLE_CALENDAR_TASK_INSERT, gcalTaskIntent.action)
        assertEquals("com.google.android.calendar", gcalTaskIntent.`package`)
        assertEquals("Buy milk", gcalTaskIntent.getStringExtra("title"))
        assertEquals("Whole milk", gcalTaskIntent.getStringExtra("description"))
        assertTrue(gcalTaskIntent.getBooleanExtra("allDay", false))
        assertTrue(gcalTaskIntent.getLongExtra("beginTime", 0L) > 0L)

        val insertIntent = GoogleWorkspaceLauncher.buildSpecialTaskInsertIntent(dateOnlyTask, sampleZone)
        assertEquals(Intent.ACTION_INSERT, insertIntent.action)
        assertEquals(GoogleWorkspaceLauncher.MIME_TASK, insertIntent.type)
        assertEquals("Buy milk", insertIntent.getStringExtra(CalendarContract.Events.TITLE))
        assertEquals("Whole milk", insertIntent.getStringExtra(CalendarContract.Events.DESCRIPTION))
        assertTrue(insertIntent.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false))
        assertTrue(insertIntent.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0L) > 0L)

        val createIntent = GoogleWorkspaceLauncher.buildCreateTaskActionIntent(dateOnlyTask)
        assertEquals(GoogleWorkspaceLauncher.ACTION_CREATE_TASK, createIntent.action)
        assertEquals("Buy milk", createIntent.getStringExtra("name"))
        assertEquals("Whole milk", createIntent.getStringExtra("description"))
        assertEquals("2026-12-21", createIntent.getStringExtra("dueDate"))
    }

    @Test
    fun tasksDetailsText_preservesOnlyNotesWithoutScheduleMetadata() {
        val details = GoogleWorkspaceLauncher.buildTasksDetailsText(dateOnlyTask)
        assertFalse(details.contains("All day"))
        assertFalse(details.contains("Dec 21"))
        assertEquals("Whole milk", details)

        assertEquals("Buy milk\nWhole milk", GoogleWorkspaceLauncher.buildTasksClipboardText(dateOnlyTask))
        assertEquals("Buy milk", GoogleWorkspaceLauncher.buildTasksClipboardText(undatedTask))
    }

    @Test
    fun sanitizeNanoSchedule_clearsHallucinatedMidnightAndDuration() {
        val dateOnlyFallback = dateOnlyTask.copy(rawInput = "feed the fish tomorrow")
        val sanitized = AiCoreTaskEngine.sanitizeNanoSchedule(
            rawInput = "feed the fish tomorrow",
            nanoTime = LocalTime.MIDNIGHT,
            nanoAllDay = false,
            nanoHasDuration = true,
            fallback = dateOnlyFallback,
        )
        assertTrue(sanitized.isAllDay)
        assertEquals(null, sanitized.time)
        assertFalse(sanitized.hasExplicitDuration)

        // Keeps explicit midnight when the user actually asked for it
        val explicitMidnight = AiCoreTaskEngine.sanitizeNanoSchedule(
            rawInput = "backup tomorrow at midnight",
            nanoTime = LocalTime.MIDNIGHT,
            nanoAllDay = false,
            nanoHasDuration = false,
            fallback = dateOnlyFallback,
        )
        assertFalse(explicitMidnight.isAllDay)
        assertEquals(LocalTime.MIDNIGHT, explicitMidnight.time)
    }

    @Test
    fun sanitizeNanoDateAndNotes_handlesSingleMultiAndZeroCandidates() {
        val today = LocalDate.of(2026, 12, 25) // Friday
        val nextTuesday = LocalDate.of(2026, 12, 29)
        val monday = LocalDate.of(2026, 12, 28)
        val nextThursday = LocalDate.of(2026, 12, 31)

        // Single unambiguous local match: trust deterministic local date math over wrong Nano date
        val singleCandidates = com.example.data.ai.LocalTaskParser.extractAllDateCandidates(
            "feed the fish next Tuesday",
            today,
        )
        assertEquals(1, singleCandidates.size)
        assertEquals(
            nextTuesday,
            AiCoreTaskEngine.sanitizeNanoDate(
                nanoDate = LocalDate.of(2026, 12, 24),
                fallbackDate = nextTuesday,
                dateCandidates = singleCandidates,
            ),
        )

        // Multi-date possessive prompt: "next thursday's" is tagged possessive; "on monday" is the scheduling date
        val multiCandidates = com.example.data.ai.LocalTaskParser.extractAllDateCandidates(
            "plan for next thursday's meeting on monday",
            today,
        )
        assertEquals(2, multiCandidates.size)
        assertTrue(multiCandidates.any { it.date == nextThursday && it.isPossessive })
        assertTrue(multiCandidates.any { it.date == monday && !it.isPossessive })
        // Even if Nano wrongly picks the possessive date (Thursday), sanitizeNanoDate picks Monday
        assertEquals(
            monday,
            AiCoreTaskEngine.sanitizeNanoDate(
                nanoDate = nextThursday,
                fallbackDate = monday,
                dateCandidates = multiCandidates,
            ),
        )
        val parsedThursdayMeeting = com.example.data.ai.LocalTaskParser.parse(
            "Plan next thursday's meeting on monday",
            now = today.atTime(12, 0),
        )
        assertEquals(monday, parsedThursdayMeeting.date)
        assertTrue(parsedThursdayMeeting.title.contains("thursday's", ignoreCase = true))

        // Multi-date possessive prompt with relative date at end: "Review next monday's slides tomorrow"
        val tomorrow = today.plusDays(1)
        val slidesCandidates = com.example.data.ai.LocalTaskParser.extractAllDateCandidates(
            "Review next monday's slides tomorrow",
            today,
        )
        assertEquals(2, slidesCandidates.size)
        assertTrue(slidesCandidates.any { it.date == tomorrow && !it.isPossessive })
        assertTrue(slidesCandidates.any { it.date == monday && it.isPossessive })
        assertEquals(
            tomorrow,
            AiCoreTaskEngine.sanitizeNanoDate(
                nanoDate = monday,
                fallbackDate = tomorrow,
                dateCandidates = slidesCandidates,
            ),
        )
        val parsedSlides = com.example.data.ai.LocalTaskParser.parse(
            "Review next monday's slides tomorrow",
            now = today.atTime(12, 0),
        )
        assertEquals(tomorrow, parsedSlides.date)
        assertTrue(parsedSlides.title.contains("monday's", ignoreCase = true))

        // Zero local candidates (gray area, e.g. "feed fish at 230" or "buy milk"): trust Nano directly
        val emptyCandidates = com.example.data.ai.LocalTaskParser.extractAllDateCandidates("feed fish at 230", today)
        assertTrue(emptyCandidates.isEmpty())
        assertEquals(
            today,
            AiCoreTaskEngine.sanitizeNanoDate(
                nanoDate = today,
                fallbackDate = null,
                dateCandidates = emptyCandidates,
            ),
        )
        assertEquals(
            null,
            AiCoreTaskEngine.sanitizeNanoDate(
                nanoDate = null,
                fallbackDate = null,
                dateCandidates = emptyCandidates,
            ),
        )

        // Strip leaked relative date phrase copied into notes by Nano
        val draftWithDateToken = dateOnlyTask.copy(
            rawInput = "feed the fish next Tuesday",
            notes = "",
            matchedTokens = listOf("next Tuesday"),
        )
        assertEquals(
            "",
            AiCoreTaskEngine.sanitizeNanoNotes("next Tuesday", draftWithDateToken),
        )
        assertEquals(
            "Use the flake food",
            AiCoreTaskEngine.sanitizeNanoNotes("Use the flake food", draftWithDateToken),
        )
    }
}
