package com.example.data.ai

import android.util.Log
import com.example.domain.AiCoreStatus
import com.example.domain.DefaultDestinationPref
import com.example.domain.EngineModePref
import com.example.domain.ParseEngineSource
import com.example.domain.ParsedTaskDraft
import com.example.domain.RecurrenceRule
import com.example.domain.TaskDestination
import com.example.domain.TempoPreferences
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.TextPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val TAG = "AiCoreTaskEngine"

class AiCoreTaskEngine {
    private var model: GenerativeModel? = null
    private var warmedUp = false

    private val _status = MutableStateFlow<AiCoreStatus>(AiCoreStatus.Checking)
    val status: StateFlow<AiCoreStatus> = _status.asStateFlow()

    private fun getOrCreateModel(): GenerativeModel? = runCatching {
        model ?: Generation.getClient().also {
            model = it
            TempoLogBuffer.log("AICore", "Created Generation client")
        }
    }.onFailure { err ->
        Log.w(TAG, "AICore Generation client unavailable on this device", err)
        TempoLogBuffer.log("AICore", "Generation.getClient() failed: ${err::class.simpleName}: ${err.message}")
    }.getOrNull()

    suspend fun refreshStatus(): AiCoreStatus {
        _status.value = AiCoreStatus.Checking
        val client = getOrCreateModel()
        if (client == null) {
            val unavailable = AiCoreStatus.Unavailable("Android AICore service is not present on this device.")
            TempoLogBuffer.log("AICore", "Status -> Unavailable (no client)")
            _status.value = unavailable
            return unavailable
        }
        return try {
            val rawStatus = client.checkStatus()
            TempoLogBuffer.log("AICore", "checkStatus() returned code=$rawStatus (${featureStatusName(rawStatus)})")
            when (rawStatus) {
                FeatureStatus.AVAILABLE -> {
                    if (!warmedUp) {
                        runCatching { client.warmup() }
                            .onSuccess { TempoLogBuffer.log("AICore", "warmup() succeeded") }
                            .onFailure { TempoLogBuffer.log("AICore", "warmup() failed: ${it::class.simpleName}: ${it.message}") }
                        warmedUp = true
                    }
                    AiCoreStatus.Available.also { _status.value = it }
                }
                FeatureStatus.DOWNLOADABLE -> {
                    AiCoreStatus.Downloadable.also { _status.value = it }
                }
                FeatureStatus.DOWNLOADING -> {
                    AiCoreStatus.Downloading(0L).also { _status.value = it }
                }
                else -> {
                    AiCoreStatus.Unavailable("Gemini Nano is not supported on this device yet. Using Terse's built-in on-device parser.").also {
                        _status.value = it
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "checkStatus failed", e)
            TempoLogBuffer.log("AICore", "checkStatus() threw ${e::class.simpleName}: ${e.message}")
            AiCoreStatus.Unavailable("AICore check unavailable (${e.message ?: "unsupported hardware"}). Using local parser.").also {
                _status.value = it
            }
        }
    }

    suspend fun downloadModel() {
        val client = getOrCreateModel() ?: run {
            TempoLogBuffer.log("AICore", "downloadModel() skipped: no client")
            _status.value = AiCoreStatus.Unavailable("AICore client unavailable on this device.")
            return
        }
        TempoLogBuffer.log("AICore", "downloadModel() started")
        var lastLoggedBytes = -1L
        try {
            client.download().collect { dl ->
                when (dl) {
                    is DownloadStatus.DownloadStarted -> {
                        TempoLogBuffer.log("AICore", "DownloadStarted (bytesToDownload=${dl.bytesToDownload})")
                        _status.value = AiCoreStatus.Downloading(0L)
                    }
                    is DownloadStatus.DownloadProgress -> {
                        val bytes = dl.totalBytesDownloaded
                        if (lastLoggedBytes < 0L || bytes - lastLoggedBytes >= 5L * 1024L * 1024L) {
                            TempoLogBuffer.log("AICore", "DownloadProgress: ${bytes / (1024L * 1024L)} MB")
                            lastLoggedBytes = bytes
                        }
                        _status.value = AiCoreStatus.Downloading(bytes)
                    }
                    DownloadStatus.DownloadCompleted -> {
                        TempoLogBuffer.log("AICore", "DownloadCompleted")
                        runCatching { client.warmup() }
                            .onSuccess { TempoLogBuffer.log("AICore", "warmup() after download succeeded") }
                            .onFailure { TempoLogBuffer.log("AICore", "warmup() after download failed: ${it::class.simpleName}: ${it.message}") }
                        warmedUp = true
                        _status.value = AiCoreStatus.Available
                    }
                    is DownloadStatus.DownloadFailed -> {
                        val err = dl.e
                        TempoLogBuffer.log(
                            "AICore",
                            "DownloadFailed: code=${err.errorCode} ${err::class.simpleName}: ${err.message}",
                        )
                        _status.value = AiCoreStatus.Failed(err.message ?: "Gemini Nano download failed.")
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "Model download error", e)
            val detail = if (e is GenAiException) "code=${e.errorCode} ${e.message}" else "${e::class.simpleName}: ${e.message}"
            TempoLogBuffer.log("AICore", "downloadModel() threw $detail")
            _status.value = AiCoreStatus.Failed(e.message ?: "Download failed.")
        }
    }

    suspend fun parseNaturalLanguage(
        input: String,
        prefs: TempoPreferences,
        now: LocalDateTime = LocalDateTime.now(),
    ): ParsedTaskDraft {
        val startMs = System.currentTimeMillis()
        val trimmed = input.trim()
        val baseline = LocalTaskParser.parse(trimmed, prefs, now)

        if (prefs.engineMode == EngineModePref.LOCAL_ONLY) {
            TempoLogBuffer.log("Parse", "Engine=LocalParser (mode=LOCAL_ONLY) -> ${summarizeDraft(baseline)} in ${System.currentTimeMillis() - startMs}ms")
            return baseline
        }

        val currentStatus = if (_status.value is AiCoreStatus.Checking) refreshStatus() else _status.value
        if (currentStatus !is AiCoreStatus.Available) {
            TempoLogBuffer.log(
                "Parse",
                "Engine=LocalParser (AICore status=${currentStatus::class.simpleName}) -> ${summarizeDraft(baseline)} in ${System.currentTimeMillis() - startMs}ms",
            )
            return baseline
        }

        val client = getOrCreateModel() ?: run {
            TempoLogBuffer.log("Parse", "Engine=LocalParser (client null) -> ${summarizeDraft(baseline)}")
            return baseline
        }
        return try {
            val prompt = buildGeminiNanoPrompt(trimmed, prefs, now)
            val request = GenerateContentRequest.Builder(TextPart(prompt)).apply {
                temperature = 0.1f
                topK = 10
                maxOutputTokens = 256
            }.build()

            val response = client.generateContent(request)
            val rawText = response.candidates.firstOrNull()?.text.orEmpty()
            val parsed = parseJsonIntoDraft(rawText, trimmed, baseline, prefs)
            if (parsed != null) {
                TempoLogBuffer.log("Parse", "Engine=GeminiNano -> ${summarizeDraft(parsed)} in ${System.currentTimeMillis() - startMs}ms")
                parsed
            } else {
                TempoLogBuffer.log("Parse", "Engine=LocalParser (GeminiNano JSON invalid: ${rawText.take(80)}) -> ${summarizeDraft(baseline)} in ${System.currentTimeMillis() - startMs}ms")
                baseline
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GenAiException) {
            Log.w(TAG, "AICore inference failed, falling back to local parser", e)
            TempoLogBuffer.log("Parse", "Engine=LocalParser (GenAiException code=${e.errorCode}: ${e.message}) -> ${summarizeDraft(baseline)} in ${System.currentTimeMillis() - startMs}ms")
            baseline
        } catch (e: Throwable) {
            Log.w(TAG, "Unexpected AICore error, falling back to local parser", e)
            TempoLogBuffer.log("Parse", "Engine=LocalParser (${e::class.simpleName}: ${e.message}) -> ${summarizeDraft(baseline)} in ${System.currentTimeMillis() - startMs}ms")
            baseline
        }
    }

    private fun featureStatusName(code: Int): String = when (code) {
        FeatureStatus.AVAILABLE -> "AVAILABLE"
        FeatureStatus.DOWNLOADABLE -> "DOWNLOADABLE"
        FeatureStatus.DOWNLOADING -> "DOWNLOADING"
        FeatureStatus.UNAVAILABLE -> "UNAVAILABLE"
        else -> "UNKNOWN($code)"
    }

    private fun summarizeDraft(draft: ParsedTaskDraft): String =
        "dest=${draft.destination}, date=${draft.date}, time=${draft.time}, dur=${draft.durationMinutes}m(explicit=${draft.hasExplicitDuration})"

    /**
     * Concise, delimiter-separated prompt designed specifically for Gemini Nano on AICore.
     */
    private fun buildGeminiNanoPrompt(
        input: String,
        prefs: TempoPreferences,
        now: LocalDateTime,
    ): String {
        val dateIso = now.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE)
        val timeIso = now.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))
        val dayName = now.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }
        val zone = ZoneId.systemDefault().id
        val defaultDest = when (prefs.defaultDestination) {
            DefaultDestinationPref.CALENDAR -> "CALENDAR"
            DefaultDestinationPref.TASKS -> "TASKS"
            DefaultDestinationPref.SMART -> "CALENDAR if a duration or time range is given, otherwise TASKS"
        }

        return """
Extract a single task or calendar event as compact JSON only. No markdown or prose.
## Context
Now: $dayName $dateIso $timeIso ($zone)
Defaults: duration=${prefs.defaultDurationMinutes}m, morning=${prefs.morningHour}:00, afternoon=${prefs.afternoonHour}:00, evening=${prefs.eveningHour}:00, destination=$defaultDest
## Output Keys
{"title":string,"date":"YYYY-MM-DD" or null,"time":"HH:mm" or null,"allDay":bool,"hasDuration":bool,"durationMinutes":int,"destination":"CALENDAR"|"TASKS","recurrence":"NONE"|"DAILY"|"WEEKDAYS"|"WEEKLY"|"MONTHLY"|"YEARLY","notes":string}
Rules: Use "" (empty string) for "notes" when no extra notes or location are given; never output null or the word "null" for "notes".
## Examples
Input: Some event at 9 for an hour
Output: {"title":"Some event","date":"$dateIso","time":"09:00","allDay":false,"hasDuration":true,"durationMinutes":60,"destination":"CALENDAR","recurrence":"NONE","notes":""}
Input: Some event at 9-10:30am
Output: {"title":"Some event","date":"$dateIso","time":"09:00","allDay":false,"hasDuration":true,"durationMinutes":90,"destination":"CALENDAR","recurrence":"NONE","notes":""}
Input: Call Maya tomorrow at 3pm
Output: {"title":"Call Maya","date":"${now.toLocalDate().plusDays(1)}","time":"15:00","allDay":false,"hasDuration":false,"durationMinutes":${prefs.defaultDurationMinutes},"destination":"TASKS","recurrence":"NONE","notes":""}
## Task
Input: $input
Output:
""".trimIndent()
    }

    private fun JSONObject.optCleanString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = optString(key, "").trim()
        return value.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private fun parseJsonIntoDraft(
        rawOutput: String,
        rawInput: String,
        fallback: ParsedTaskDraft,
        prefs: TempoPreferences,
    ): ParsedTaskDraft? {
        val start = rawOutput.indexOf('{')
        val end = rawOutput.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching {
            val json = JSONObject(rawOutput.substring(start, end + 1))
            val title = json.optCleanString("title") ?: fallback.title
            val dateStr = json.optCleanString("date")
            val timeStr = json.optCleanString("time")
            val date = dateStr?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: fallback.date
            val time = timeStr?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
            val allDay = if (json.has("allDay")) json.optBoolean("allDay", time == null) else (time == null)
            val hasDuration = if (json.has("hasDuration")) json.optBoolean("hasDuration", fallback.hasExplicitDuration) else fallback.hasExplicitDuration
            val duration = json.optInt("durationMinutes", prefs.defaultDurationMinutes).coerceIn(5, 720)
            val destStr = (json.optCleanString("destination") ?: fallback.destination.name).uppercase()
            val destination = if (destStr == "CALENDAR") TaskDestination.CALENDAR else TaskDestination.TASKS
            val recStr = (json.optCleanString("recurrence") ?: fallback.recurrence.name).uppercase()
            val recurrence = runCatching { RecurrenceRule.valueOf(recStr) }.getOrDefault(fallback.recurrence)
            val notes = json.optCleanString("notes")
                ?.takeUnless { it.equals("none", ignoreCase = true) }
                ?: fallback.notes.takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()

            ParsedTaskDraft(
                rawInput = rawInput,
                title = title,
                date = date,
                time = if (allDay) null else time,
                isAllDay = allDay,
                durationMinutes = duration,
                destination = destination,
                recurrence = recurrence,
                notes = notes,
                engineSource = ParseEngineSource.GEMINI_NANO,
                matchedTokens = fallback.matchedTokens,
                hasExplicitDuration = hasDuration,
            )
        }.onFailure { err ->
            Log.w(TAG, "Could not parse Gemini Nano JSON: $rawOutput", err)
        }.getOrNull()
    }

    fun close() {
        runCatching { model?.close() }
        model = null
        warmedUp = false
    }
}
