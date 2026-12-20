package com.example.data.ai

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class TempoLogEntry(
    val timestamp: String,
    val tag: String,
    val message: String,
)

/**
 * Thread-safe in-memory ring buffer of recent diagnostic events (AICore status checks,
 * downloads, parser engine choices, and handoffs) surfaced inside Dev Mode logs.
 */
object TempoLogBuffer {
    private const val MAX_ENTRIES = 200
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    private val lock = Any()

    private val _entries = MutableStateFlow<List<TempoLogEntry>>(emptyList())
    val entries: StateFlow<List<TempoLogEntry>> = _entries.asStateFlow()

    fun log(tag: String, message: String) {
        val entry = TempoLogEntry(
            timestamp = LocalTime.now().format(timeFormatter),
            tag = tag,
            message = message,
        )
        Log.d("Tempo/$tag", message)
        synchronized(lock) {
            val updated = (_entries.value + entry).takeLast(MAX_ENTRIES)
            _entries.value = updated
        }
    }

    fun clear() {
        synchronized(lock) {
            _entries.value = emptyList()
        }
    }

    fun formatAll(): String = _entries.value.joinToString("\n") { entry ->
        "${entry.timestamp} [${entry.tag}] ${entry.message}"
    }
}
