package com.example

import com.example.data.ai.HighlightKind
import com.example.data.ai.TaskPhraseHighlighter
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskPhraseHighlighterTest {
    @Test
    fun highlightsRangeAndDateWithoutOverlap() {
        val text = "Review slides 9-10:30am tomorrow"
        val spans = TaskPhraseHighlighter.findSpans(text)
        assertTrue(spans.any { it.kind == HighlightKind.DURATION && text.substring(it.range) == "9-10:30am" })
        assertTrue(spans.any { it.kind == HighlightKind.DATE && text.substring(it.range) == "tomorrow" })
        // Ensure sorted and non-overlapping
        for (i in 1 until spans.size) {
            assertTrue(spans[i].range.first > spans[i - 1].range.last)
        }
    }

    @Test
    fun highlightsDurationWordAndTime() {
        val text = "Standup at 9 for an hour every weekday"
        val spans = TaskPhraseHighlighter.findSpans(text)
        assertTrue(spans.any { it.kind == HighlightKind.TIME && text.substring(it.range).contains("9") })
        assertTrue(spans.any { it.kind == HighlightKind.DURATION && text.substring(it.range).contains("for an hour") })
        assertTrue(spans.any { it.kind == HighlightKind.RECURRENCE && text.substring(it.range).contains("every weekday") })
    }
}
