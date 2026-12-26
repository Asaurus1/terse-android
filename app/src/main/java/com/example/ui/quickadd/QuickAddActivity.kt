package com.example.ui.quickadd

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.R
import com.example.data.ai.AiCoreTaskEngine
import com.example.data.ai.LocalTaskParser
import com.example.data.ai.TaskHighlightVisualTransformation
import com.example.data.ai.TempoLogBuffer
import com.example.data.integration.GoogleApiResult
import com.example.data.integration.GoogleAuthState
import com.example.data.integration.GoogleWorkspaceApiClient
import com.example.data.integration.GoogleWorkspaceLauncher
import com.example.data.integration.LaunchOutcome
import com.example.data.integration.ResolvedHandoffTarget
import com.example.data.local.PreferencesRepository
import com.example.domain.AiCoreStatus
import com.example.domain.EngineModePref
import com.example.domain.ParsedTaskDraft
import com.example.domain.ScheduleFormatters
import com.example.domain.TaskDestination
import com.example.domain.TempoPreferences
import com.example.domain.ThemeModePref
import com.example.ui.components.rememberShimmerTextBrush
import com.example.ui.theme.TempoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Translucent bottom-edge Quick Pop-Up Activity triggered by the Quick Settings Tile,
 * launcher shortcut, or third-party shortcut apps (e.g., Panels) without needing
 * SYSTEM_ALERT_WINDOW permission.
 */
class QuickAddActivity : ComponentActivity() {
    private val aiCoreEngine = AiCoreTaskEngine()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefsRepo = PreferencesRepository(applicationContext)

        lifecycleScope.launch {
            aiCoreEngine.refreshStatus()
        }

        setContent {
            val prefs by prefsRepo.preferencesFlow.collectAsStateWithLifecycle(
                initialValue = TempoPreferences(),
            )
            val aiCoreStatus by aiCoreEngine.status.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()
            var missingTasksDraft by remember { mutableStateOf<ParsedTaskDraft?>(null) }
            var pendingApiDraft by remember { mutableStateOf<ParsedTaskDraft?>(null) }
            var pendingApiTarget by remember { mutableStateOf<ResolvedHandoffTarget?>(null) }

            fun toastAndFinish(outcome: LaunchOutcome) {
                val msg = when (outcome) {
                    LaunchOutcome.OpenedNativeCalendar -> getString(R.string.msg_opened_calendar)
                    LaunchOutcome.OpenedWebCalendar -> getString(R.string.msg_opened_calendar_web)
                    LaunchOutcome.OpenedNativeTasks -> getString(R.string.msg_opened_tasks)
                    LaunchOutcome.OpenedWebTasks -> getString(R.string.msg_opened_tasks_web)
                    LaunchOutcome.OpenedTaskAction -> getString(R.string.msg_opened_task_action)
                    LaunchOutcome.AddedViaTasksApi -> getString(R.string.msg_added_tasks_api)
                    LaunchOutcome.AddedViaCalendarApi -> getString(R.string.msg_added_calendar_api)
                    LaunchOutcome.NeedsGoogleAuth -> getString(R.string.google_account_needed)
                    is LaunchOutcome.ApiError -> "${getString(R.string.msg_api_error)} (${outcome.message})"
                    LaunchOutcome.CopiedFallback -> getString(R.string.msg_copied_task)
                }
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                finish()
            }

            fun completeCalendarHandoff(calDraft: ParsedTaskDraft) {
                val outcome = GoogleWorkspaceLauncher.launchCalendarInsert(this, calDraft)
                TempoLogBuffer.log("QuickAdd", "Sent CALENDAR (engine=${calDraft.engineSource}) -> $outcome")
                toastAndFinish(outcome)
            }

            fun completeTasksHandoff(taskDraft: ParsedTaskDraft) {
                val outcome = GoogleWorkspaceLauncher.launchGoogleTasksHandoff(this, taskDraft)
                TempoLogBuffer.log("QuickAdd", "Sent TASKS (engine=${taskDraft.engineSource}) -> $outcome")
                toastAndFinish(outcome)
            }

            suspend fun executeApiCall(
                token: String,
                draft: ParsedTaskDraft,
                target: ResolvedHandoffTarget,
            ) {
                val result = if (target == ResolvedHandoffTarget.GOOGLE_TASKS_API) {
                    GoogleWorkspaceApiClient.createTask(token, draft)
                } else {
                    GoogleWorkspaceApiClient.createCalendarEvent(token, draft)
                }
                when (result) {
                    GoogleApiResult.Success -> toastAndFinish(
                        if (target == ResolvedHandoffTarget.GOOGLE_TASKS_API) {
                            LaunchOutcome.AddedViaTasksApi
                        } else {
                            LaunchOutcome.AddedViaCalendarApi
                        },
                    )
                    GoogleApiResult.Unauthorized -> {
                        prefsRepo.setGoogleAccountConnected(false)
                        toastAndFinish(LaunchOutcome.NeedsGoogleAuth)
                    }
                    is GoogleApiResult.Error -> toastAndFinish(LaunchOutcome.ApiError(result.message))
                }
            }

            val consentLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartIntentSenderForResult(),
            ) { result ->
                if (result.resultCode != Activity.RESULT_OK) {
                    pendingApiDraft = null
                    pendingApiTarget = null
                    val details = GoogleWorkspaceApiClient.extractAuthFailureDetails(this, result.resultCode, result.data)
                    TempoLogBuffer.log("QuickAdd", "GoogleAuth consent failed/canceled: $details")
                    toastAndFinish(LaunchOutcome.ApiError(details))
                    return@rememberLauncherForActivityResult
                }
                val token = GoogleWorkspaceApiClient.extractTokenFromResult(this, result.data)
                val draft = pendingApiDraft
                val target = pendingApiTarget
                pendingApiDraft = null
                pendingApiTarget = null
                if (!token.isNullOrBlank() && draft != null && target != null) {
                    scope.launch {
                        prefsRepo.setGoogleAccountConnected(true)
                        executeApiCall(token, draft, target)
                    }
                } else {
                    toastAndFinish(LaunchOutcome.NeedsGoogleAuth)
                }
            }

            val darkTheme = when (prefs.themeMode) {
                ThemeModePref.SYSTEM -> isSystemInDarkTheme()
                ThemeModePref.LIGHT -> false
                ThemeModePref.DARK -> true
            }
            TempoTheme(darkTheme = darkTheme) {
                QuickAddOverlay(
                    preferences = prefs,
                    aiCoreStatus = aiCoreStatus,
                    aiCoreEngine = aiCoreEngine,
                    onDismiss = { finish() },
                    onDispatchDraft = { draft ->
                        val phrase = draft.rawInput.ifBlank { draft.title }.trim()
                        if (phrase.isNotEmpty()) {
                            scope.launch {
                                prefsRepo.addRecentPhrase(phrase)
                            }
                        }
                        val target = GoogleWorkspaceLauncher.resolveHandoffTarget(
                            draft = draft,
                            mode = prefs.handoffMode,
                            googleTasksEnabled = prefs.googleTasksEnabled,
                        )
                        if (prefs.shouldSimulateActions) {
                            TempoLogBuffer.log(
                                "QuickAdd",
                                "Dev mode simulated $target (engine=${draft.engineSource}) for \"${draft.title}\"",
                            )
                            val base = when (target) {
                                ResolvedHandoffTarget.CALENDAR_INTENT -> getString(R.string.msg_dev_mode_calendar)
                                ResolvedHandoffTarget.TASKS_SHARE_INTENT -> getString(R.string.msg_dev_mode_tasks)
                                ResolvedHandoffTarget.SPECIAL_TASK_ACTION_INTENT -> getString(R.string.msg_dev_mode_task_action)
                                ResolvedHandoffTarget.GOOGLE_TASKS_API -> getString(R.string.msg_dev_mode_tasks_api)
                                ResolvedHandoffTarget.GOOGLE_CALENDAR_API -> getString(R.string.msg_dev_mode_calendar_api)
                            }
                            Toast.makeText(this, "$base — \"${draft.title}\"", Toast.LENGTH_SHORT).show()
                            finish()
                            return@QuickAddOverlay
                        }
                        when (target) {
                            ResolvedHandoffTarget.CALENDAR_INTENT -> completeCalendarHandoff(draft)
                            ResolvedHandoffTarget.TASKS_SHARE_INTENT -> {
                                if (!GoogleWorkspaceLauncher.isTasksAppInstalled(this)) {
                                    TempoLogBuffer.log("QuickAdd", "Google Tasks not installed — prompting user")
                                    missingTasksDraft = draft
                                } else {
                                    completeTasksHandoff(draft)
                                }
                            }
                            ResolvedHandoffTarget.SPECIAL_TASK_ACTION_INTENT -> {
                                val outcome = GoogleWorkspaceLauncher.launchSpecialTaskAction(this, draft)
                                TempoLogBuffer.log("QuickAdd", "Special task action -> $outcome")
                                toastAndFinish(outcome)
                            }
                            ResolvedHandoffTarget.GOOGLE_TASKS_API,
                            ResolvedHandoffTarget.GOOGLE_CALENDAR_API -> {
                                scope.launch {
                                    when (val auth = GoogleWorkspaceApiClient.authorize(this@QuickAddActivity)) {
                                        is GoogleAuthState.Authorized -> {
                                            prefsRepo.setGoogleAccountConnected(true)
                                            executeApiCall(auth.accessToken, draft, target)
                                        }
                                        is GoogleAuthState.NeedsConsent -> {
                                            pendingApiDraft = draft
                                            pendingApiTarget = target
                                            runCatching {
                                                consentLauncher.launch(IntentSenderRequest.Builder(auth.intentSender).build())
                                            }
                                        }
                                        is GoogleAuthState.Failed -> {
                                            toastAndFinish(LaunchOutcome.ApiError(auth.message))
                                        }
                                    }
                                }
                            }
                        }
                    },
                )

                val pendingMissing = missingTasksDraft
                if (pendingMissing != null) {
                    AlertDialog(
                        onDismissRequest = { missingTasksDraft = null },
                        title = { Text(stringResource(R.string.tasks_missing_title)) },
                        text = { Text(stringResource(R.string.tasks_missing_body)) },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    missingTasksDraft = null
                                    scope.launch {
                                        prefsRepo.setGoogleTasksEnabled(false)
                                    }
                                    completeCalendarHandoff(pendingMissing.copy(destination = TaskDestination.CALENDAR))
                                },
                            ) {
                                Text(stringResource(R.string.tasks_missing_use_calendar))
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    missingTasksDraft = null
                                    completeTasksHandoff(pendingMissing)
                                },
                            ) {
                                Text(stringResource(R.string.tasks_missing_open_web))
                            }
                        },
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        aiCoreEngine.close()
    }
}

@Composable
private fun QuickAddOverlay(
    preferences: TempoPreferences,
    aiCoreStatus: AiCoreStatus,
    aiCoreEngine: AiCoreTaskEngine,
    onDismiss: () -> Unit,
    onDispatchDraft: (ParsedTaskDraft) -> Unit,
) {
    var inputText by remember { mutableStateOf("") }
    var manualDestination by remember { mutableStateOf<TaskDestination?>(null) }
    var parsedPreview by remember { mutableStateOf<ParsedTaskDraft?>(null) }
    var cachedAiKey by remember { mutableStateOf<Pair<String, TempoPreferences>?>(null) }
    var cachedAiDraft by remember { mutableStateOf<ParsedTaskDraft?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    var isRefiningPreview by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    // Instant baseline + debounced background AICore refinement (cached by text + prefs)
    LaunchedEffect(inputText, preferences, aiCoreStatus) {
        val trimmed = inputText.trim()
        if (trimmed.isEmpty()) {
            parsedPreview = null
            isRefiningPreview = false
            return@LaunchedEffect
        }
        val key = trimmed to preferences
        if (preferences.engineMode == EngineModePref.AUTO &&
            aiCoreStatus is AiCoreStatus.Available &&
            cachedAiKey == key &&
            cachedAiDraft != null
        ) {
            parsedPreview = cachedAiDraft
            isRefiningPreview = false
            return@LaunchedEffect
        }
        parsedPreview = LocalTaskParser.parse(trimmed, preferences)
        if (preferences.engineMode != EngineModePref.AUTO || aiCoreStatus !is AiCoreStatus.Available) {
            isRefiningPreview = false
            return@LaunchedEffect
        }
        isRefiningPreview = true
        try {
            delay(450L)
            val refined = withContext(Dispatchers.Default) {
                aiCoreEngine.parseNaturalLanguage(trimmed, preferences)
            }
            cachedAiKey = key
            cachedAiDraft = refined
            parsedPreview = refined
        } finally {
            isRefiningPreview = false
        }
    }

    val effectiveDraft = parsedPreview?.let {
        if (manualDestination != null) it.copy(destination = manualDestination!!) else it
    }
    val effectiveHandoff = effectiveDraft?.let {
        GoogleWorkspaceLauncher.describeHandoff(
            draft = it,
            mode = preferences.handoffMode,
            googleTasksEnabled = preferences.googleTasksEnabled,
        )
    }
    val effectiveDestination = if (!preferences.googleTasksEnabled) {
        TaskDestination.CALENDAR
    } else {
        manualDestination ?: parsedPreview?.destination ?: TaskDestination.TASKS
    }
    val isCalendar = !preferences.googleTasksEnabled ||
        (effectiveHandoff?.isCalendarStyle ?: (effectiveDestination == TaskDestination.CALENDAR))
    val toggleLabel = when {
        !preferences.googleTasksEnabled -> "Calendar event"
        effectiveHandoff?.target == ResolvedHandoffTarget.CALENDAR_INTENT ||
            effectiveHandoff?.target == ResolvedHandoffTarget.GOOGLE_CALENDAR_API -> "Calendar event"
        effectiveHandoff?.target == ResolvedHandoffTarget.SPECIAL_TASK_ACTION_INTENT -> "Task (exp)"
        effectiveHandoff?.target == ResolvedHandoffTarget.TASKS_SHARE_INTENT ||
            effectiveHandoff?.target == ResolvedHandoffTarget.GOOGLE_TASKS_API -> "Task"
        else -> if (isCalendar) "Calendar event" else "Task"
    }

    val previewHint = remember(parsedPreview, isCalendar) {
        val draft = parsedPreview ?: return@remember null
        val whenPart = ScheduleFormatters.formatRelativeHint(draft.date, draft.time, draft.isAllDay)
        if (isCalendar && !draft.isAllDay && draft.hasExplicitDuration) {
            "$whenPart · ${ScheduleFormatters.formatDurationLabel(draft.durationMinutes, false)}"
        } else {
            whenPart
        }
    }

    fun submitCurrent() {
        val trimmed = inputText.trim()
        if (trimmed.isEmpty() || isSubmitting) return
        val key = trimmed to preferences
        val cached = if (cachedAiKey == key) cachedAiDraft else null
        if (cached != null || preferences.engineMode != EngineModePref.AUTO || aiCoreStatus !is AiCoreStatus.Available) {
            val baseDraft = cached
                ?: parsedPreview?.takeIf { it.rawInput == trimmed }
                ?: LocalTaskParser.parse(trimmed, preferences)
            val finalDraft = if (manualDestination != null) baseDraft.copy(destination = manualDestination!!) else baseDraft
            if (cached != null) {
                TempoLogBuffer.log("QuickAdd", "Reused cached parse (engine=${cached.engineSource})")
            }
            onDispatchDraft(finalDraft)
            return
        }
        scope.launch {
            isSubmitting = true
            val refined = withContext(Dispatchers.Default) {
                aiCoreEngine.parseNaturalLanguage(trimmed, preferences)
            }
            cachedAiKey = key
            cachedAiDraft = refined
            parsedPreview = refined
            val finalDraft = if (manualDestination != null) refined.copy(destination = manualDestination!!) else refined
            isSubmitting = false
            onDispatchDraft(finalDraft)
        }
    }

    val dateFg = MaterialTheme.colorScheme.onPrimaryContainer
    val dateBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
    val timeFg = MaterialTheme.colorScheme.onTertiaryContainer
    val timeBg = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.9f)
    val durationFg = MaterialTheme.colorScheme.onPrimaryContainer
    val durationBg = MaterialTheme.colorScheme.primaryContainer
    val metaFg = MaterialTheme.colorScheme.onSecondaryContainer
    val metaBg = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)

    val visualTransformation = remember(dateFg, dateBg, timeFg, timeBg, durationFg, durationBg, metaFg, metaBg) {
        TaskHighlightVisualTransformation(
            dateFg = dateFg,
            dateBg = dateBg,
            timeFg = timeFg,
            timeBg = timeBg,
            durationFg = durationFg,
            durationBg = durationBg,
            metaFg = metaFg,
            metaBg = metaBg,
        )
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboard?.show()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.34f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 6.dp,
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {},
                )
                .testTag("quick_add_overlay_card"),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            enabled = preferences.googleTasksEnabled,
                            onClick = {
                                manualDestination = if (isCalendar) TaskDestination.TASKS else TaskDestination.CALENDAR
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = if (isCalendar) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.testTag("quick_add_dest_toggle"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = if (isCalendar) Icons.Outlined.CalendarMonth else Icons.Outlined.TaskAlt,
                                    contentDescription = "Switch destination",
                                    tint = if (isCalendar) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = toggleLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isCalendar) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                        if (previewHint != null) {
                            val hintBase = MaterialTheme.colorScheme.onSurfaceVariant
                            val hintStyle = if (isRefiningPreview) {
                                MaterialTheme.typography.bodySmall.copy(
                                    brush = rememberShimmerTextBrush(hintBase),
                                )
                            } else {
                                MaterialTheme.typography.bodySmall.copy(color = hintBase)
                            }
                            Text(
                                text = previewHint,
                                style = hintStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else if (preferences.devModeEnabled) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                            ) {
                                Text(
                                    text = stringResource(R.string.dev_mode_chip),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("quick_add_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close quick add",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            text = "e.g. Review slides 9-10:30am tomorrow",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    visualTransformation = visualTransformation,
                    minLines = 1,
                    maxLines = 3,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (isCalendar) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { submitCurrent() },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .testTag("quick_add_input"),
                )

                Button(
                    onClick = { submitCurrent() },
                    enabled = inputText.isNotBlank() && !isSubmitting,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isCalendar) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        contentColor = if (isCalendar) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondary,
                    ),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("quick_add_schedule_button"),
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = if (isCalendar) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.capture_action_schedule))
                }
            }
        }
    }
}
