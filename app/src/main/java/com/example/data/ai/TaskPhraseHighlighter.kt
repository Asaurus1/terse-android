package com.example.data.ai

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

enum class HighlightKind {
    DATE,
    TIME,
    DURATION,
    RECURRENCE,
    LOCATION,
    DESTINATION,
}

data class HighlightSpan(
    val range: IntRange,
    val kind: HighlightKind,
)

object TaskPhraseHighlighter {
    private const val MONTHS =
        "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"
    private const val DAYS =
        "mon(?:day)?|tue(?:s(?:day)?)?|wed(?:nesday)?|thu(?:r(?:s(?:day)?)?)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?"
    private const val NUM_WORDS = "a|an|one|two|three|four|five|six|couple|half"

    private val orderedPatterns: List<Pair<Regex, HighlightKind>> = listOf(
        // @ Location
        Regex("""(?:^|\s)@\s*[^,@]+?(?=\s+(?:on|at|in|for|every|tomorrow|today|tonight|next)\b|$)""", RegexOption.IGNORE_CASE) to HighlightKind.LOCATION,
        // Recurrence
        Regex("""\b(?:every\s+weekday|on\s+weekdays|weekdays|every\s+day|daily|every\s+week|weekly|every\s+month|monthly|every\s+year|yearly|annually|every\s+(?:$DAYS))\b""", RegexOption.IGNORE_CASE) to HighlightKind.RECURRENCE,
        // Time ranges ("9-10:30am", "9-10:30a", "from 2pm to 3:30pm", "11-1p")
        Regex("""\b(?:(?:from|at)\s+)?\d{1,2}(?::\d{2})?(?:\s*(?:a\.?m\.?|p\.?m\.?)|[ap])?\s*(?:[-–—]|\bto\b)\s*\d{1,2}(?::\d{2})?(?:\s*(?:a\.?m\.?|p\.?m\.?)|[ap])?\b""", RegexOption.IGNORE_CASE) to HighlightKind.DURATION,
        // Compound / word / explicit durations ("for an hour and a half", "for half an hour", "for 45 min")
        Regex("""\b(?:for\s+)?(?:an?|1|one)\s+hour\s+and\s+(?:a\s+)?half\b""", RegexOption.IGNORE_CASE) to HighlightKind.DURATION,
        Regex("""\b(?:for\s+)?half\s+(?:an?\s+)?hour\b""", RegexOption.IGNORE_CASE) to HighlightKind.DURATION,
        Regex("""\b(?:for\s+)?\d+\s*(?:hours?|hrs?|hr|h)\s*\d+\s*(?:minutes?|mins?|min|m)\b""", RegexOption.IGNORE_CASE) to HighlightKind.DURATION,
        Regex("""\bfor\s+(?:\d+(?:\.\d+)?|$NUM_WORDS)(?:\s+of)?\s*(?:hours?|hrs?|hr|h|minutes?|mins?|min|m)\b""", RegexOption.IGNORE_CASE) to HighlightKind.DURATION,
        Regex("""(?<!\bin\s)\b\d+(?:\.\d+)?\s*(?:hours?|hrs?|hr|mins?|min|h|m)\b(?!\s*(?:am|pm))""", RegexOption.IGNORE_CASE) to HighlightKind.DURATION,
        // Relative times ("in 2 hours", "in 30 mins")
        Regex("""\bin\s+(?:\d+(?:\.\d+)?|an?|one|two|three)\s*(?:hours?|hrs?|hr|h|minutes?|mins?|min|m)\b""", RegexOption.IGNORE_CASE) to HighlightKind.TIME,
        // Relative dates
        Regex("""\b(?:day\s+after\s+tomorrow|tomorrow|tmrw|tmr|tonight|today|this\s+weekend|next\s+week|end\s+of\s+(?:the\s+)?week|end\s+of\s+(?:the\s+)?month|in\s+\d+\s*(?:days?|weeks?|wks?|months?))\b""", RegexOption.IGNORE_CASE) to HighlightKind.DATE,
        // Explicit dates
        Regex("""\b\d{4}-\d{1,2}-\d{1,2}\b""") to HighlightKind.DATE,
        Regex("""\b\d{1,2}/\d{1,2}(?:/\d{2,4})?\b""") to HighlightKind.DATE,
        Regex("""\b(?:on\s+)?(?:$MONTHS)\s+\d{1,2}(?:st|nd|rd|th)?(?:,?\s+\d{4})?\b""", RegexOption.IGNORE_CASE) to HighlightKind.DATE,
        Regex("""\b(?:on\s+)?the\s+\d{1,2}(?:st|nd|rd|th)\b""", RegexOption.IGNORE_CASE) to HighlightKind.DATE,
        // Weekdays
        Regex("""\b(?:(?:next|this|on)\s+)?(?:$DAYS)\b""", RegexOption.IGNORE_CASE) to HighlightKind.DATE,
        // Single times
        Regex("""\b(?:at\s+)?(?:noon|midnight)\b""", RegexOption.IGNORE_CASE) to HighlightKind.TIME,
        Regex("""\b(?:at\s+)?\d{1,2}(?::\d{2})?(?:\s*(?:a\.?m\.?|p\.?m\.?)|[ap])\b""", RegexOption.IGNORE_CASE) to HighlightKind.TIME,
        Regex("""\b(?:at\s+)?(?:[01]?\d|2[0-3]):[0-5]\d\b""", RegexOption.IGNORE_CASE) to HighlightKind.TIME,
        Regex("""\bat\s+\d{1,2}\b""", RegexOption.IGNORE_CASE) to HighlightKind.TIME,
        // Day periods & all day
        Regex("""\b(?:all[\s-]day|whole\s+day|(?:this\s+|in\s+the\s+)?(?:morning|afternoon|evening)|eod|end\s+of\s+day)\b""", RegexOption.IGNORE_CASE) to HighlightKind.TIME,
        // Explicit destination
        Regex("""\b(?:on|to|in|add\s+to)\s+(?:google\s+)?(?:calendar|gcal|tasks?)\b""", RegexOption.IGNORE_CASE) to HighlightKind.DESTINATION,
    )

    fun findSpans(text: String): List<HighlightSpan> {
        if (text.isBlank()) return emptyList()
        val claimed = BooleanArray(text.length)
        val spans = mutableListOf<HighlightSpan>()

        for ((regex, kind) in orderedPatterns) {
            regex.findAll(text).forEach { match ->
                // Trim leading whitespace if regex captured a separator space (e.g. "@ Office")
                var start = match.range.first
                var end = match.range.last
                while (start <= end && text[start].isWhitespace()) start++
                while (end >= start && text[end].isWhitespace()) end--
                if (start > end) return@forEach

                // Avoid overlapping already claimed higher-priority spans
                var overlaps = false
                for (i in start..end) {
                    if (claimed[i]) {
                        overlaps = true
                        break
                    }
                }
                if (!overlaps) {
                    for (i in start..end) claimed[i] = true
                    spans += HighlightSpan(start..end, kind)
                }
            }
        }
        return spans.sortedBy { it.range.first }
    }
}

class TaskHighlightVisualTransformation(
    private val dateFg: Color,
    private val dateBg: Color,
    private val timeFg: Color,
    private val timeBg: Color,
    private val durationFg: Color,
    private val durationBg: Color,
    private val metaFg: Color,
    private val metaBg: Color,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val spans = TaskPhraseHighlighter.findSpans(raw)
        if (spans.isEmpty()) return TransformedText(text, OffsetMapping.Identity)

        val builder = AnnotatedString.Builder(raw)
        spans.forEach { span ->
            val (fg, bg) = when (span.kind) {
                HighlightKind.DATE -> dateFg to dateBg
                HighlightKind.TIME -> timeFg to timeBg
                HighlightKind.DURATION -> durationFg to durationBg
                HighlightKind.RECURRENCE,
                HighlightKind.LOCATION,
                HighlightKind.DESTINATION,
                -> metaFg to metaBg
            }
            builder.addStyle(
                style = SpanStyle(
                    color = fg,
                    background = bg,
                    fontWeight = FontWeight.SemiBold,
                ),
                start = span.range.first,
                end = span.range.last + 1,
            )
        }
        return TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
    }
}
