package com.example

import com.example.data.ai.LocalTaskParser
import com.example.domain.RecurrenceRule
import com.example.domain.TaskDestination
import com.example.domain.TempoPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class LocalTaskParserTest {
    private val fixedNow = LocalDateTime.of(2026, 12, 18, 8, 0) // Friday, Dec 18, 2026 8:00 AM
    private val prefs = TempoPreferences()

    @Test
    fun parsesCalendarAppointmentWithDuration() {
        val draft = LocalTaskParser.parse("Dentist next Tuesday at 2:30pm for 45 min", prefs, fixedNow)
        assertEquals("Dentist", draft.title)
        assertEquals(LocalDate.of(2026, 12, 22), draft.date)
        assertEquals(LocalTime.of(14, 30), draft.time)
        assertFalse(draft.isAllDay)
        assertTrue(draft.hasExplicitDuration)
        assertEquals(45, draft.durationMinutes)
        assertEquals(TaskDestination.CALENDAR, draft.destination)
    }

    @Test
    fun parsesForAnHourAndDefaultsToCalendar() {
        val draft = LocalTaskParser.parse("Some event at 9 for an hour", prefs, fixedNow)
        assertEquals("Some event", draft.title)
        assertEquals(LocalDate.of(2026, 12, 18), draft.date)
        assertEquals(LocalTime.of(9, 0), draft.time)
        assertTrue(draft.hasExplicitDuration)
        assertEquals(60, draft.durationMinutes)
        assertEquals(TaskDestination.CALENDAR, draft.destination)
    }

    @Test
    fun parsesTimeRangeAndDefaultsToCalendar() {
        val draft = LocalTaskParser.parse("Some event at 9-10:30am", prefs, fixedNow)
        assertEquals("Some event", draft.title)
        assertEquals(LocalDate.of(2026, 12, 18), draft.date)
        assertEquals(LocalTime.of(9, 0), draft.time)
        assertTrue(draft.hasExplicitDuration)
        assertEquals(90, draft.durationMinutes)
        assertEquals(TaskDestination.CALENDAR, draft.destination)
    }

    @Test
    fun parsesCrossNoonRange() {
        val draft = LocalTaskParser.parse("Design review 11-1pm", prefs, fixedNow)
        assertEquals("Design review", draft.title)
        assertEquals(LocalTime.of(11, 0), draft.time)
        assertEquals(120, draft.durationMinutes)
        assertEquals(TaskDestination.CALENDAR, draft.destination)
    }

    @Test
    fun parsesNoDurationEventAsTask() {
        val draft = LocalTaskParser.parse("Team standup every weekday at 9:30am", prefs, fixedNow)
        assertEquals("Team standup", draft.title)
        assertEquals(LocalTime.of(9, 30), draft.time)
        assertFalse(draft.hasExplicitDuration)
        assertEquals(RecurrenceRule.WEEKDAYS, draft.recurrence)
        assertEquals(TaskDestination.TASKS, draft.destination)
    }

    @Test
    fun parsesHalfHourAndHourAndHalfDurations() {
        val half = LocalTaskParser.parse("Coffee chat at 10 for half an hour", prefs, fixedNow)
        assertEquals(30, half.durationMinutes)
        assertEquals(TaskDestination.CALENDAR, half.destination)

        val ninety = LocalTaskParser.parse("Workshop at 2pm for an hour and a half", prefs, fixedNow)
        assertEquals(90, ninety.durationMinutes)
        assertEquals(LocalTime.of(14, 0), ninety.time)
        assertEquals(TaskDestination.CALENDAR, ninety.destination)
    }

    @Test
    fun parsesMonthlyOrdinalTask() {
        val draft = LocalTaskParser.parse("Pay rent on the 1st every month", prefs, fixedNow)
        assertEquals("Pay rent", draft.title)
        assertEquals(LocalDate.of(2027, 1, 1), draft.date)
        assertTrue(draft.isAllDay)
        assertFalse(draft.hasExplicitDuration)
        assertEquals(RecurrenceRule.MONTHLY, draft.recurrence)
        assertEquals(TaskDestination.TASKS, draft.destination)
    }

    @Test
    fun parsesRelativeHoursWithoutDurationAsTask() {
        val draft = LocalTaskParser.parse("Call Sarah in 2 hours", prefs, fixedNow)
        assertEquals("Call Sarah", draft.title)
        assertEquals(LocalDate.of(2026, 12, 18), draft.date)
        assertEquals(LocalTime.of(10, 0), draft.time)
        assertFalse(draft.hasExplicitDuration)
        assertEquals(TaskDestination.TASKS, draft.destination)
    }

    @Test
    fun parsesExplicitLocationNote() {
        val draft = LocalTaskParser.parse("Lunch with Maya @ Blue Bottle tomorrow at noon", prefs, fixedNow)
        assertEquals("Lunch with Maya", draft.title)
        assertEquals("Blue Bottle", draft.notes)
        assertEquals(LocalDate.of(2026, 12, 19), draft.date)
        assertEquals(LocalTime.of(12, 0), draft.time)
        assertFalse(draft.hasExplicitDuration)
        assertEquals(TaskDestination.TASKS, draft.destination)
    }

    @Test
    fun appliesDaytimeHeuristicForBareTimesWithoutMeridiem() {
        val shop = LocalTaskParser.parse("Shop tomorrow at 2:30", prefs, fixedNow)
        assertEquals("Shop", shop.title)
        assertEquals(LocalDate.of(2026, 12, 19), shop.date)
        assertEquals(LocalTime.of(14, 30), shop.time)
        assertEquals("", shop.notes)

        val morning = LocalTaskParser.parse("Flight tomorrow at 6:15", prefs, fixedNow)
        assertEquals(LocalTime.of(6, 15), morning.time)

        val noon = LocalTaskParser.parse("Lunch tomorrow at 12:30", prefs, fixedNow)
        assertEquals(LocalTime.of(12, 30), noon.time)

        val explicit24 = LocalTaskParser.parse("Backup tomorrow at 02:30", prefs, fixedNow)
        assertEquals(LocalTime.of(2, 30), explicit24.time)
    }

    @Test
    fun parsesShorthandAmPmTimesWithoutFalsePositives() {
        val call = LocalTaskParser.parse("Call Maya at 3p", prefs, fixedNow)
        assertEquals("Call Maya", call.title)
        assertEquals(LocalTime.of(15, 0), call.time)

        val standup = LocalTaskParser.parse("Standup tomorrow at 9:30a", prefs, fixedNow)
        assertEquals("Standup", standup.title)
        assertEquals(LocalTime.of(9, 30), standup.time)

        val range = LocalTaskParser.parse("Review 9-10:30a", prefs, fixedNow)
        assertEquals("Review", range.title)
        assertEquals(LocalTime.of(9, 0), range.time)
        assertEquals(90, range.durationMinutes)
        assertEquals(TaskDestination.CALENDAR, range.destination)

        val vitamins = LocalTaskParser.parse("Take 1 a day", prefs, fixedNow)
        assertEquals(null, vitamins.time)

        val pasta = LocalTaskParser.parse("Make 2 pasta bowls", prefs, fixedNow)
        assertEquals(null, pasta.time)
    }
}
