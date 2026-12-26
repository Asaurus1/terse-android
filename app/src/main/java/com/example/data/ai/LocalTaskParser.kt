package com.example.data.ai

import com.example.domain.ParseEngineSource
import com.example.domain.ParsedTaskDraft
import com.example.domain.RecurrenceRule
import com.example.domain.TaskDestination
import com.example.domain.TempoPreferences
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

object LocalTaskParser {

    private val monthMap = mapOf(
        "jan" to Month.JANUARY, "january" to Month.JANUARY,
        "feb" to Month.FEBRUARY, "february" to Month.FEBRUARY,
        "mar" to Month.MARCH, "march" to Month.MARCH,
        "apr" to Month.APRIL, "april" to Month.APRIL,
        "may" to Month.MAY,
        "jun" to Month.JUNE, "june" to Month.JUNE,
        "jul" to Month.JULY, "july" to Month.JULY,
        "aug" to Month.AUGUST, "august" to Month.AUGUST,
        "sep" to Month.SEPTEMBER, "sept" to Month.SEPTEMBER, "september" to Month.SEPTEMBER,
        "oct" to Month.OCTOBER, "october" to Month.OCTOBER,
        "nov" to Month.NOVEMBER, "november" to Month.NOVEMBER,
        "dec" to Month.DECEMBER, "december" to Month.DECEMBER,
    )

    private val weekdayMap = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY, "thur" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY, "sat" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY, "sun" to DayOfWeek.SUNDAY,
    )

    private val numberWords = mapOf(
        "a" to 1.0, "an" to 1.0, "one" to 1.0, "two" to 2.0, "three" to 3.0,
        "four" to 4.0, "five" to 5.0, "six" to 6.0, "couple" to 2.0, "half" to 0.5,
    )

    fun parse(
        input: String,
        prefs: TempoPreferences = TempoPreferences(),
        now: LocalDateTime = LocalDateTime.now(),
    ): ParsedTaskDraft {
        val raw = input.trim()
        if (raw.isEmpty()) {
            return ParsedTaskDraft(
                rawInput = "",
                title = "",
                date = null,
                time = null,
                isAllDay = false,
                durationMinutes = prefs.defaultDurationMinutes,
                destination = if (prefs.googleTasksEnabled) TaskDestination.TASKS else TaskDestination.CALENDAR,
                hasExplicitDuration = false,
            )
        }

        val today = now.toLocalDate()
        val matched = mutableListOf<String>()
        var working = raw

        // 1. Extract explicit location/notes hint ("@ Office")
        var notes = ""
        val atPlaceRegex = Regex("""(?:^|\s)@\s*([^,@]+?)(?=\s+(?:on|at|in|for|every|tomorrow|today|tonight|next)\b|$)""", RegexOption.IGNORE_CASE)
        atPlaceRegex.find(working)?.let { m ->
            val loc = m.groupValues[1].trim()
            if (loc.isNotEmpty() && !loc.matches(Regex("""\d{1,2}(:\d{2})?\s*(am|pm)?""", RegexOption.IGNORE_CASE))) {
                notes = loc
                matched += "@ $loc"
                working = working.removeRange(m.range)
            }
        }

        // 2. Recurrence
        val recurrenceResult = extractRecurrence(working)
        val recurrence = recurrenceResult.first
        if (recurrenceResult.second != null) {
            matched += recurrenceResult.second!!
            working = recurrenceResult.third
        }

        var date: LocalDate? = null
        var time: LocalTime? = null
        var isAllDay = false
        var durationMinutes = prefs.defaultDurationMinutes
        var hasExplicitDuration = false

        // 3. Time range ("9-10:30am", "from 2pm to 3:30pm", "11-1pm", "14:00 - 15:30")
        val rangeResult = extractTimeRange(working)
        if (rangeResult != null) {
            time = rangeResult.startTime
            durationMinutes = rangeResult.durationMinutes
            hasExplicitDuration = true
            isAllDay = false
            matched += rangeResult.label
            working = rangeResult.remaining
        }

        // 4. Explicit duration ("for an hour", "for half an hour", "for 45 min", "for 1.5 hrs", "90m")
        if (!hasExplicitDuration) {
            val durationResult = extractDuration(working)
            if (durationResult != null) {
                durationMinutes = durationResult.first
                hasExplicitDuration = true
                matched += durationResult.second
                working = durationResult.third
            }
        }

        // 5. Relative time ("in 2 hours", "in 45 mins") — only when no range start time was found
        if (time == null) {
            val relativeTimeRegex = Regex("""\bin\s+(\d+(?:\.\d+)?|an?|one|two|three)\s*(hours?|hrs?|hr|h|minutes?|mins?|min|m)\b""", RegexOption.IGNORE_CASE)
            relativeTimeRegex.find(working)?.let { m ->
                val amount = m.groupValues[1].toDoubleOrNull()
                    ?: numberWords[m.groupValues[1].lowercase(Locale.ROOT)]
                    ?: 1.0
                val unit = m.groupValues[2].lowercase(Locale.ROOT)
                val target = if (unit.startsWith("h")) {
                    now.plusMinutes((amount * 60).toLong())
                } else {
                    now.plusMinutes(amount.toLong())
                }
                date = target.toLocalDate()
                time = target.toLocalTime().withSecond(0).withNano(0)
                matched += m.value.trim()
                working = working.removeRange(m.range)
            }
        }

        // 6-8. Scheduling date: prefer non-possessive date phrases (skip e.g. "next monday's" in
        // "Review next monday's slides tomorrow") while falling back to a single possessive match if needed.
        if (date == null) {
            val allMatches = findAllDateMatches(working, today)
            val chosen = allMatches.firstOrNull { !it.isPossessive }
                ?: allMatches.firstOrNull()
            if (chosen != null) {
                date = chosen.date
                if (chosen.suggestedAllDay && time == null) isAllDay = true
                if (chosen.suggestedTimeSlot == "tonight" && time == null) {
                    time = LocalTime.of(20, 0)
                }
                matched += chosen.label
                working = chosen.remaining
            }
        }

        // 9. Explicit single time ("at 3:30 pm", "3pm", "14:30", "at 9", "noon", "midnight")
        if (time == null) {
            val timeRes = extractTime(working)
            if (timeRes != null) {
                time = timeRes.time
                isAllDay = false
                matched += timeRes.label
                working = timeRes.remaining
            }
        }

        // 10. Named time of day ("morning", "afternoon", "evening", "eod", "all day")
        val allDayRegex = Regex("""\b(?:all[\s-]day|whole\s+day)\b""", RegexOption.IGNORE_CASE)
        allDayRegex.find(working)?.let { m ->
            isAllDay = true
            time = null
            matched += m.value.trim()
            working = working.removeRange(m.range)
        }

        if (time == null && !isAllDay) {
            val periodRes = extractDayPeriod(working, prefs)
            if (periodRes != null) {
                time = periodRes.time
                if (date == null) {
                    date = if (periodRes.time.isBefore(now.toLocalTime()) && now.hour >= 12) today.plusDays(1) else today
                }
                matched += periodRes.label
                working = periodRes.remaining
            }
        }

        // If time was provided with no explicit date, pick today or tomorrow if already passed
        if (date == null && time != null) {
            date = if (time.isBefore(now.toLocalTime())) today.plusDays(1) else today
        }

        // If date was provided with no time, treat as all-day
        if (date != null && time == null && !isAllDay) {
            isAllDay = true
        }

        // 11. Destination rule:
        // Explicit "to calendar" / "to tasks" wins -> user default override -> duration implies CALENDAR, no duration implies TASKS
        val (destination, destStripped) = extractDestination(working, prefs, hasExplicitDuration)
        working = destStripped

        val cleanTitle = cleanupTitle(working).ifBlank { raw }

        return ParsedTaskDraft(
            rawInput = raw,
            title = cleanTitle,
            date = date,
            time = time,
            isAllDay = isAllDay,
            durationMinutes = durationMinutes.coerceIn(5, 720),
            destination = destination,
            recurrence = recurrence,
            notes = notes,
            engineSource = ParseEngineSource.ON_DEVICE_PARSER,
            matchedTokens = matched.distinct(),
            hasExplicitDuration = hasExplicitDuration,
        )
    }

    data class DateCandidate(
        val phrase: String,
        val date: LocalDate,
        val isPossessive: Boolean = false,
    )

    /**
     * Extracts all deterministic date phrases present in [input] with their resolved calendar
     * dates and whether they are possessive noun modifiers (e.g. "next monday's" in
     * "Review next monday's slides tomorrow").
     */
    fun extractAllDateCandidates(
        input: String,
        today: LocalDate = LocalDate.now(),
    ): List<DateCandidate> = findAllDateMatches(input, today).map { match ->
        DateCandidate(
            phrase = match.label,
            date = match.date,
            isPossessive = match.isPossessive,
        )
    }

    private fun findAllDateMatches(input: String, today: LocalDate): List<DateMatch> {
        val matches = mutableListOf<DateMatch>()
        var remaining = input
        repeat(6) {
            val match = extractRelativeDate(remaining, today)
                ?: extractExplicitDate(remaining, today)
                ?: extractWeekday(remaining, today)
                ?: return@repeat
            if (match.remaining == remaining) return@repeat
            // Compute the removal against the original input so callers can strip only the chosen match
            val idxInOriginal = input.indexOf(match.label, ignoreCase = true)
            val cleanRemaining = if (idxInOriginal >= 0) {
                input.removeRange(idxInOriginal, (idxInOriginal + match.label.length).coerceAtMost(input.length))
            } else {
                match.remaining
            }
            matches += match.copy(remaining = cleanRemaining)
            remaining = match.remaining
        }
        return matches
    }

    private fun isPossessiveSuffix(input: String, endIndexExclusive: Int): Boolean {
        if (endIndexExclusive >= input.length) return false
        val tail = input.substring(endIndexExclusive)
        return Regex("""^['’]s\b""", RegexOption.IGNORE_CASE).containsMatchIn(tail)
    }

    private data class DateMatch(
        val date: LocalDate,
        val label: String,
        val remaining: String,
        val suggestedAllDay: Boolean = false,
        val suggestedTimeSlot: String? = null,
        val isPossessive: Boolean = false,
    )

    private data class TimeMatch(
        val time: LocalTime,
        val label: String,
        val remaining: String,
    )

    private data class TimeRangeMatch(
        val startTime: LocalTime,
        val durationMinutes: Int,
        val label: String,
        val remaining: String,
    )

    private fun extractTimeRange(input: String): TimeRangeMatch? {
        val regex = Regex(
            """\b(?:(?:from|at)\s+)?(\d{1,2})(?::(\d{2}))?(?:\s*(a\.?m\.?|p\.?m\.?)|(a|p))?\s*(?:[-–—]|\bto\b)\s*(\d{1,2})(?::(\d{2}))?(?:\s*(a\.?m\.?|p\.?m\.?)|(a|p))?\b""",
            RegexOption.IGNORE_CASE,
        )
        val match = regex.find(input) ?: return null

        val sHourRaw = match.groupValues[1].toIntOrNull() ?: return null
        val sMin = match.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
        val sMeridiem = normalizeMeridiem(match.groupValues[3].ifEmpty { match.groupValues[4] })

        val eHourRaw = match.groupValues[5].toIntOrNull() ?: return null
        val eMin = match.groupValues[6].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
        val eMeridiem = normalizeMeridiem(match.groupValues[7].ifEmpty { match.groupValues[8] })

        // Avoid matching slash dates or bogus numbers like "3-5" with no colon/meridiem/from/at cue
        val hasStrongCue = sMeridiem != null || eMeridiem != null ||
            match.groupValues[2].isNotEmpty() || match.groupValues[6].isNotEmpty() ||
            match.value.lowercase(Locale.ROOT).startsWith("from ") ||
            match.value.lowercase(Locale.ROOT).startsWith("at ") ||
            match.value.lowercase(Locale.ROOT).contains(" to ")
        if (!hasStrongCue) return null

        if (sHourRaw !in 0..23 || eHourRaw !in 0..23 || sMin !in 0..59 || eMin !in 0..59) return null

        val startTime: LocalTime
        val endTime: LocalTime

        if (eMeridiem != null && sMeridiem == null) {
            // e.g. "9-10:30am" -> 09:00..10:30; "11-1pm" -> 11:00..13:00; "2-3:30pm" -> 14:00..15:30
            endTime = toLocalTime(eHourRaw, eMin, eMeridiem) ?: return null
            val candidateSameMeridiem = toLocalTime(sHourRaw, sMin, eMeridiem) ?: return null
            startTime = if (candidateSameMeridiem.isBefore(endTime)) {
                candidateSameMeridiem
            } else {
                val flipped = if (eMeridiem == "pm") "am" else "pm"
                toLocalTime(sHourRaw, sMin, flipped) ?: candidateSameMeridiem
            }
        } else {
            startTime = toLocalTime(sHourRaw, sMin, sMeridiem) ?: return null
            endTime = toLocalTime(eHourRaw, eMin, eMeridiem) ?: return null
        }

        val duration = ChronoUnit.MINUTES.between(startTime, endTime).let { diff ->
            when {
                diff > 0 -> diff.toInt()
                diff < 0 && sMeridiem == null && eMeridiem == null && eHourRaw < 12 -> {
                    ChronoUnit.MINUTES.between(startTime, endTime.plusHours(12)).toInt()
                }
                else -> (diff + 24 * 60).toInt()
            }
        }
        if (duration !in 5..720) return null

        return TimeRangeMatch(
            startTime = startTime,
            durationMinutes = duration,
            label = match.value.trim(),
            remaining = input.removeRange(match.range),
        )
    }

    private fun normalizeMeridiem(raw: String): String? = when (raw.lowercase(Locale.ROOT).replace(".", "")) {
        "a", "am" -> "am"
        "p", "pm" -> "pm"
        else -> null
    }

    private fun toLocalTime(hourRaw: Int, minute: Int, meridiem: String?): LocalTime? {
        var hour = hourRaw
        if (meridiem != null) {
            if (hour !in 1..12) return null
            if (meridiem == "pm" && hour < 12) hour += 12
            if (meridiem == "am" && hour == 12) hour = 0
        }
        return runCatching { LocalTime.of(hour, minute) }.getOrNull()
    }

    private fun extractRecurrence(input: String): Triple<RecurrenceRule, String?, String> {
        val rules = listOf(
            Regex("""\b(?:every\s+weekday|on\s+weekdays|weekdays)\b""", RegexOption.IGNORE_CASE) to RecurrenceRule.WEEKDAYS,
            Regex("""\b(?:every\s+day|daily)\b""", RegexOption.IGNORE_CASE) to RecurrenceRule.DAILY,
            Regex("""\b(?:every\s+week|weekly)\b""", RegexOption.IGNORE_CASE) to RecurrenceRule.WEEKLY,
            Regex("""\b(?:every\s+month|monthly)\b""", RegexOption.IGNORE_CASE) to RecurrenceRule.MONTHLY,
            Regex("""\b(?:every\s+year|yearly|annually)\b""", RegexOption.IGNORE_CASE) to RecurrenceRule.YEARLY,
            Regex("""\bevery\s+(?:mon(?:day)?|tue(?:s(?:day)?)?|wed(?:nesday)?|thu(?:r(?:s(?:day)?)?)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)\b""", RegexOption.IGNORE_CASE) to RecurrenceRule.WEEKLY,
        )
        for ((regex, rule) in rules) {
            val match = regex.find(input)
            if (match != null) {
                val remaining = if (match.value.lowercase(Locale.ROOT).startsWith("every ") &&
                    weekdayMap.keys.any { match.value.lowercase(Locale.ROOT).endsWith(it) }
                ) {
                    input.replaceRange(match.range, match.value.removePrefix("every ").removePrefix("Every ").trim())
                } else {
                    input.removeRange(match.range)
                }
                return Triple(rule, match.value.trim(), remaining)
            }
        }
        return Triple(RecurrenceRule.NONE, null, input)
    }

    private fun extractDuration(input: String): Triple<Int, String, String>? {
        // "for an hour and a half" / "for a hour and a half"
        Regex("""\b(?:for\s+)?(?:an?|1|one)\s+hour\s+and\s+(?:a\s+)?half\b""", RegexOption.IGNORE_CASE)
            .find(input)?.let { m ->
                return Triple(90, m.value.trim(), input.removeRange(m.range))
            }

        // "for half an hour" / "half hour"
        Regex("""\b(?:for\s+)?half\s+(?:an?\s+)?hour\b""", RegexOption.IGNORE_CASE)
            .find(input)?.let { m ->
                return Triple(30, m.value.trim(), input.removeRange(m.range))
            }

        // "for 1 hour 30 mins" / "1h 30m"
        val compound = Regex("""\b(?:for\s+)?(\d+)\s*(?:hours?|hrs?|hr|h)\s*(\d+)\s*(?:minutes?|mins?|min|m)\b""", RegexOption.IGNORE_CASE)
        compound.find(input)?.let { m ->
            val mins = m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
            return Triple(mins, m.value.trim(), input.removeRange(m.range))
        }

        // "for an hour", "for a couple of hours", "for two hours", "for 1.5 hours", "for 45 min"
        val wordPattern = numberWords.keys.joinToString("|")
        val forDur = Regex(
            """\bfor\s+(\d+(?:\.\d+)?|$wordPattern)(?:\s+of)?\s*(hours?|hrs?|hr|h|minutes?|mins?|min|m)\b""",
            RegexOption.IGNORE_CASE,
        )
        forDur.find(input)?.let { m ->
            val token = m.groupValues[1].lowercase(Locale.ROOT)
            val amount = token.toDoubleOrNull() ?: numberWords[token] ?: return@let
            val unit = m.groupValues[2].lowercase(Locale.ROOT)
            val mins = if (unit.startsWith("h")) (amount * 60).toInt() else amount.toInt()
            if (mins in 5..720) {
                return Triple(mins, m.value.trim(), input.removeRange(m.range))
            }
        }

        // Bare "45 min" / "2 hrs" / "90m" (skip relative "in 2 hours" / "in 30 mins")
        val bareDur = Regex("""(?<!\bin\s)\b(\d+(?:\.\d+)?)\s*(hours?|hrs?|hr|mins?|min|h|m)\b(?!\s*(?:am|pm))""", RegexOption.IGNORE_CASE)
        bareDur.find(input)?.let { m ->
            val amount = m.groupValues[1].toDoubleOrNull() ?: return@let
            val unit = m.groupValues[2].lowercase(Locale.ROOT)
            val mins = if (unit.startsWith("h")) (amount * 60).toInt() else amount.toInt()
            if (mins in 5..720) {
                return Triple(mins, m.value.trim(), input.removeRange(m.range))
            }
        }
        return null
    }

    private fun extractRelativeDate(input: String, today: LocalDate): DateMatch? {
        Regex("""\bday\s+after\s+tomorrow\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            return DateMatch(today.plusDays(2), m.value.trim(), input.removeRange(m.range), isPossessive = isPossessiveSuffix(input, m.range.last + 1))
        }
        Regex("""\b(?:tomorrow|tmrw|tmr)\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            return DateMatch(today.plusDays(1), m.value.trim(), input.removeRange(m.range), isPossessive = isPossessiveSuffix(input, m.range.last + 1))
        }
        Regex("""\btonight\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            return DateMatch(today, m.value.trim(), input.removeRange(m.range), suggestedTimeSlot = "tonight", isPossessive = isPossessiveSuffix(input, m.range.last + 1))
        }
        Regex("""\btoday\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            return DateMatch(today, m.value.trim(), input.removeRange(m.range), isPossessive = isPossessiveSuffix(input, m.range.last + 1))
        }
        Regex("""\bthis\s+weekend\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            val sat = if (today.dayOfWeek == DayOfWeek.SATURDAY || today.dayOfWeek == DayOfWeek.SUNDAY) today
            else today.with(TemporalAdjusters.next(DayOfWeek.SATURDAY))
            return DateMatch(sat, m.value.trim(), input.removeRange(m.range), suggestedAllDay = true, isPossessive = isPossessiveSuffix(input, m.range.last + 1))
        }
        Regex("""\bnext\s+week\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            return DateMatch(today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)), m.value.trim(), input.removeRange(m.range), isPossessive = isPossessiveSuffix(input, m.range.last + 1))
        }
        Regex("""\bend\s+of\s+(?:the\s+)?week\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            return DateMatch(today.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY)), m.value.trim(), input.removeRange(m.range), isPossessive = isPossessiveSuffix(input, m.range.last + 1))
        }
        Regex("""\bend\s+of\s+(?:the\s+)?month\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            return DateMatch(today.with(TemporalAdjusters.lastDayOfMonth()), m.value.trim(), input.removeRange(m.range), isPossessive = isPossessiveSuffix(input, m.range.last + 1))
        }
        Regex("""\bin\s+(\d+)\s*(days?|weeks?|wks?|months?)\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: 1L
            val unit = m.groupValues[2].lowercase(Locale.ROOT)
            val target = when {
                unit.startsWith("d") -> today.plusDays(n)
                unit.startsWith("w") -> today.plusWeeks(n)
                else -> today.plusMonths(n)
            }
            return DateMatch(target, m.value.trim(), input.removeRange(m.range), isPossessive = isPossessiveSuffix(input, m.range.last + 1))
        }
        return null
    }

    private fun extractExplicitDate(input: String, today: LocalDate): DateMatch? {
        Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""").find(input)?.let { m ->
            val date = runCatching {
                LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
            }.getOrNull()
            if (date != null) return DateMatch(date, m.value.trim(), input.removeRange(m.range))
        }

        Regex("""\b(\d{1,2})/(\d{1,2})(?:/(\d{2,4}))?\b""").find(input)?.let { m ->
            val month = m.groupValues[1].toInt()
            val day = m.groupValues[2].toInt()
            val rawYear = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()
            val year = when {
                rawYear == null -> today.year
                rawYear < 100 -> 2000 + rawYear
                else -> rawYear
            }
            val candidate = runCatching { LocalDate.of(year, month, day) }.getOrNull()
            if (candidate != null) {
                val adjusted = if (rawYear == null && candidate.isBefore(today)) candidate.plusYears(1) else candidate
                return DateMatch(adjusted, m.value.trim(), input.removeRange(m.range))
            }
        }

        val monthPattern = monthMap.keys.joinToString("|")
        Regex("""\b(?:on\s+)?($monthPattern)\s+(\d{1,2})(?:st|nd|rd|th)?(?:,?\s+(\d{4}))?\b""", RegexOption.IGNORE_CASE)
            .find(input)?.let { m ->
                val month = monthMap[m.groupValues[1].lowercase(Locale.ROOT)] ?: return@let
                val day = m.groupValues[2].toInt()
                val explicitYear = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()
                val year = explicitYear ?: today.year
                val candidate = runCatching { LocalDate.of(year, month, day) }.getOrNull()
                if (candidate != null) {
                    val adjusted = if (explicitYear == null && candidate.isBefore(today)) candidate.plusYears(1) else candidate
                    return DateMatch(adjusted, m.value.trim(), input.removeRange(m.range))
                }
            }

        Regex("""\b(?:on\s+)?the\s+(\d{1,2})(?:st|nd|rd|th)\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            val day = m.groupValues[1].toInt()
            if (day in 1..31) {
                val thisMonthMax = YearMonth.from(today).lengthOfMonth()
                val candidate = if (day <= thisMonthMax) today.withDayOfMonth(day)
                else today.plusMonths(1).withDayOfMonth(day.coerceAtMost(YearMonth.from(today.plusMonths(1)).lengthOfMonth()))
                val adjusted = if (candidate.isBefore(today)) {
                    val nextMonth = today.plusMonths(1)
                    nextMonth.withDayOfMonth(day.coerceAtMost(YearMonth.from(nextMonth).lengthOfMonth()))
                } else candidate
                return DateMatch(adjusted, m.value.trim(), input.removeRange(m.range))
            }
        }

        return null
    }

    private fun extractWeekday(input: String, today: LocalDate): DateMatch? {
        val dayKeys = weekdayMap.keys.sortedByDescending { it.length }.joinToString("|")
        val regex = Regex("""\b(?:(next|this|on)\s+)?($dayKeys)\b""", RegexOption.IGNORE_CASE)
        val match = regex.find(input) ?: return null
        val qualifier = match.groupValues[1].lowercase(Locale.ROOT)
        val targetDow = weekdayMap[match.groupValues[2].lowercase(Locale.ROOT)] ?: return null
        val resolved = when (qualifier) {
            "next" -> {
                val nextOcc = today.with(TemporalAdjusters.next(targetDow))
                if (ChronoUnit.DAYS.between(today, nextOcc) <= 2) nextOcc.plusWeeks(1) else nextOcc
            }
            "this" -> today.with(TemporalAdjusters.nextOrSame(targetDow))
            else -> today.with(TemporalAdjusters.next(targetDow))
        }
        return DateMatch(
            date = resolved,
            label = match.value.trim(),
            remaining = input.removeRange(match.range),
            isPossessive = isPossessiveSuffix(input, match.range.last + 1),
        )
    }

    private fun extractTime(input: String): TimeMatch? {
        Regex("""\b(?:at\s+)?noon\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            return TimeMatch(LocalTime.of(12, 0), m.value.trim(), input.removeRange(m.range))
        }
        Regex("""\b(?:at\s+)?midnight\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            return TimeMatch(LocalTime.of(0, 0), m.value.trim(), input.removeRange(m.range))
        }
        Regex("""\b(?:at\s+)?(\d{1,2})(?::(\d{2}))?(?:\s*(a\.?m\.?|p\.?m\.?)|(a|p))\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            val hourRaw = m.groupValues[1].toInt()
            val minute = m.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: 0
            val amPm = normalizeMeridiem(m.groupValues[3].ifEmpty { m.groupValues[4] })
            val t = toLocalTime(hourRaw, minute, amPm)
            if (t != null) return TimeMatch(t, m.value.trim(), input.removeRange(m.range))
        }
        Regex("""\b(?:at\s+)?([01]?\d|2[0-3]):([0-5]\d)\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            val rawHourStr = m.groupValues[1]
            val rawHour = rawHourStr.toInt()
            val minute = m.groupValues[2].toInt()
            val hasLeadingZero = rawHourStr.length == 2 && rawHourStr.startsWith("0")
            val hour = if (!hasLeadingZero && rawHour in 1..5) rawHour + 12 else rawHour
            return TimeMatch(LocalTime.of(hour, minute), m.value.trim(), input.removeRange(m.range))
        }
        Regex("""\bat\s+(\d{1,2})\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            val rawHour = m.groupValues[1].toInt()
            if (rawHour in 1..23) {
                val hour = if (rawHour in 1..5) rawHour + 12 else rawHour
                return TimeMatch(LocalTime.of(hour, 0), m.value.trim(), input.removeRange(m.range))
            }
        }
        return null
    }

    private fun extractDayPeriod(input: String, prefs: TempoPreferences): TimeMatch? {
        Regex("""\b(?:this\s+|in\s+the\s+)?morning\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            return TimeMatch(LocalTime.of(prefs.morningHour, 0), m.value.trim(), input.removeRange(m.range))
        }
        Regex("""\b(?:this\s+|in\s+the\s+)?afternoon\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            return TimeMatch(LocalTime.of(prefs.afternoonHour, 0), m.value.trim(), input.removeRange(m.range))
        }
        Regex("""\b(?:this\s+|in\s+the\s+)?evening\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            return TimeMatch(LocalTime.of(prefs.eveningHour, 0), m.value.trim(), input.removeRange(m.range))
        }
        Regex("""\b(?:eod|end\s+of\s+day)\b""", RegexOption.IGNORE_CASE).find(input)?.let { m ->
            return TimeMatch(LocalTime.of(17, 0), m.value.trim(), input.removeRange(m.range))
        }
        return null
    }

    private fun extractDestination(
        working: String,
        prefs: TempoPreferences,
        hasExplicitDuration: Boolean,
    ): Pair<TaskDestination, String> {
        val forceCal = Regex("""\b(?:on|to|in|add\s+to)\s+(?:google\s+)?(?:calendar|gcal)\b""", RegexOption.IGNORE_CASE)
        forceCal.find(working)?.let {
            return TaskDestination.CALENDAR to working.removeRange(it.range)
        }
        val forceTask = Regex("""\b(?:on|to|in|add\s+to)\s+(?:google\s+)?tasks?\b""", RegexOption.IGNORE_CASE)
        forceTask.find(working)?.let {
            return TaskDestination.TASKS to working.removeRange(it.range)
        }

        // Default rule: explicit duration -> CALENDAR; no duration -> TASKS
        val dest = if (hasExplicitDuration || !prefs.googleTasksEnabled) {
            TaskDestination.CALENDAR
        } else {
            TaskDestination.TASKS
        }
        return dest to working
    }

    private fun cleanupTitle(input: String): String {
        var cleaned = input
            .replace(Regex("""\s+"""), " ")
            .replace(Regex("""\s+(?:on|at|in|for|by|to|from)\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^(?:remind\s+me\s+to|add\s+task\s*:?|add\s+event\s*:?|task\s*:?|event\s*:?)\s*""", RegexOption.IGNORE_CASE), "")
            .trim()
            .trim(',', '-', ':', ';', ' ')
        if (cleaned.isNotEmpty()) {
            cleaned = cleaned.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.getDefault()) else ch.toString()
            }
        }
        return cleaned
    }
}
