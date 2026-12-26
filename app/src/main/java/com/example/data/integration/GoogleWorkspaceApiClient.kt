package com.example.data.integration

import android.app.Activity
import android.content.Context
import android.content.IntentSender
import com.example.data.ai.TempoLogBuffer
import com.example.domain.ParsedTaskDraft
import com.example.domain.RecurrenceRule
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

sealed interface GoogleAuthState {
    data class Authorized(val accessToken: String) : GoogleAuthState
    data class NeedsConsent(val intentSender: IntentSender) : GoogleAuthState
    data class Failed(val message: String) : GoogleAuthState
}

sealed interface GoogleApiResult {
    data object Success : GoogleApiResult
    data object Unauthorized : GoogleApiResult
    data class Error(val statusCode: Int?, val message: String) : GoogleApiResult
}

/**
 * Lightweight Google Tasks v1 and Google Calendar v3 REST client authorized via
 * Play Services Identity AuthorizationClient (no backend server required).
 */
object GoogleWorkspaceApiClient {
    const val SCOPE_TASKS = "https://www.googleapis.com/auth/tasks"
    const val SCOPE_CALENDAR_EVENTS = "https://www.googleapis.com/auth/calendar.events"

    private const val TASKS_INSERT_URL = "https://tasks.googleapis.com/tasks/v1/lists/@default/tasks"
    private const val CALENDAR_INSERT_URL = "https://www.googleapis.com/calendar/v3/calendars/primary/events"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val rfc3339DateFmt = DateTimeFormatter.ISO_LOCAL_DATE

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun buildAuthorizationRequest(): AuthorizationRequest =
        AuthorizationRequest.builder()
            .setRequestedScopes(
                listOf(
                    Scope(SCOPE_TASKS),
                    Scope(SCOPE_CALENDAR_EVENTS),
                ),
            )
            .build()

    suspend fun authorize(context: Context): GoogleAuthState =
        suspendCancellableCoroutine { cont ->
            Identity.getAuthorizationClient(context)
                .authorize(buildAuthorizationRequest())
                .addOnSuccessListener { result ->
                    if (!cont.isActive) return@addOnSuccessListener
                    val token = result.accessToken
                    when {
                        result.hasResolution() && result.pendingIntent != null -> {
                            cont.resume(GoogleAuthState.NeedsConsent(result.pendingIntent!!.intentSender))
                        }
                        !token.isNullOrBlank() -> {
                            cont.resume(GoogleAuthState.Authorized(token))
                        }
                        else -> {
                            cont.resume(GoogleAuthState.Failed("No access token returned by Google."))
                        }
                    }
                }
                .addOnFailureListener { err ->
                    if (!cont.isActive) return@addOnFailureListener
                    TempoLogBuffer.log("GoogleAuth", "authorize() failed: ${err::class.simpleName}: ${err.message}")
                    cont.resume(GoogleAuthState.Failed(err.message ?: "Google authorization failed."))
                }
        }

    fun extractTokenFromResult(activity: Activity, data: android.content.Intent?): String? {
        if (data == null) return null
        return runCatching {
            val result: AuthorizationResult = Identity.getAuthorizationClient(activity)
                .getAuthorizationResultFromIntent(data)
            result.accessToken
        }.onFailure { err ->
            TempoLogBuffer.log("GoogleAuth", "getAuthorizationResultFromIntent failed: ${err.message}")
        }.getOrNull()
    }

    /**
     * Play Services AuthorizationClient often returns RESULT_CANCELED (0) with an ApiException
     * or status extra when the Android OAuth client / SHA-1 is missing or misconfigured.
     */
    fun extractAuthFailureDetails(activity: Activity, resultCode: Int, data: android.content.Intent?): String {
        if (data == null) return "resultCode=$resultCode, no intent data"
        val authError = runCatching {
            val result = Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data)
            "resultCode=$resultCode, hasToken=${!result.accessToken.isNullOrBlank()}, hasResolution=${result.hasResolution()}"
        }.getOrElse { err ->
            if (err is com.google.android.gms.common.api.ApiException) {
                "resultCode=$resultCode, statusCode=${err.statusCode} (${err.statusMessage ?: err.message})"
            } else {
                "resultCode=$resultCode, ${err::class.simpleName}: ${err.message}"
            }
        }
        val extraKeys = data.extras?.keySet()?.joinToString(",")?.take(80).orEmpty()
        return if (extraKeys.isNotEmpty()) "$authError, extras=[$extraKeys]" else authError
    }

    /**
     * Google Tasks REST API v1 only stores a date on `due` (time is discarded server-side).
     */
    fun formatTasksDueDateRfc3339(date: LocalDate): String =
        "${date.format(rfc3339DateFmt)}T00:00:00.000Z"

    fun buildTasksApiPayload(draft: ParsedTaskDraft): JSONObject = JSONObject().apply {
        put("title", draft.title)
        if (draft.notes.isNotBlank()) {
            put("notes", draft.notes)
        }
        draft.date?.let { date ->
            put("due", formatTasksDueDateRfc3339(date))
        }
    }

    fun buildCalendarApiPayload(
        draft: ParsedTaskDraft,
        zone: ZoneId = ZoneId.systemDefault(),
    ): JSONObject = JSONObject().apply {
        val effectiveDate = draft.date ?: LocalDate.now(zone)
        val isAllDay = draft.isAllDay || draft.time == null

        put("summary", draft.title)
        if (draft.notes.isNotBlank()) {
            put("description", draft.notes)
            put("location", draft.notes)
        }

        if (isAllDay) {
            put("start", JSONObject().put("date", effectiveDate.format(rfc3339DateFmt)))
            put("end", JSONObject().put("date", effectiveDate.plusDays(1).format(rfc3339DateFmt)))
        } else {
            val startZdt = LocalDateTime.of(effectiveDate, draft.time).atZone(zone)
            val endZdt = startZdt.plusMinutes(draft.durationMinutes.toLong())
            put(
                "start",
                JSONObject()
                    .put("dateTime", startZdt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
                    .put("timeZone", zone.id),
            )
            put(
                "end",
                JSONObject()
                    .put("dateTime", endZdt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
                    .put("timeZone", zone.id),
            )
        }

        if (draft.recurrence != RecurrenceRule.NONE && draft.recurrence.rrule != null) {
            put("recurrence", JSONArray().put("RRULE:${draft.recurrence.rrule}"))
        }
    }

    suspend fun createTask(accessToken: String, draft: ParsedTaskDraft): GoogleApiResult =
        postJson(
            url = TASKS_INSERT_URL,
            accessToken = accessToken,
            payload = buildTasksApiPayload(draft),
            label = "TasksAPI",
        )

    suspend fun createCalendarEvent(accessToken: String, draft: ParsedTaskDraft): GoogleApiResult =
        postJson(
            url = CALENDAR_INSERT_URL,
            accessToken = accessToken,
            payload = buildCalendarApiPayload(draft),
            label = "CalendarAPI",
        )

    private suspend fun postJson(
        url: String,
        accessToken: String,
        payload: JSONObject,
        label: String,
    ): GoogleApiResult = withContext(Dispatchers.IO) {
        try {
            val body = payload.toString().toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $accessToken")
                .post(body)
                .build()
            httpClient.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> {
                        TempoLogBuffer.log(label, "HTTP ${response.code} created item")
                        GoogleApiResult.Success
                    }
                    response.code == 401 -> {
                        TempoLogBuffer.log(label, "HTTP 401 Unauthorized")
                        GoogleApiResult.Unauthorized
                    }
                    else -> {
                        val errSnippet = response.body?.string().orEmpty().take(120)
                        TempoLogBuffer.log(label, "HTTP ${response.code}: $errSnippet")
                        GoogleApiResult.Error(response.code, "HTTP ${response.code}")
                    }
                }
            }
        } catch (e: Throwable) {
            TempoLogBuffer.log(label, "Request failed: ${e::class.simpleName}: ${e.message}")
            GoogleApiResult.Error(null, e.message ?: "Network error")
        }
    }
}
