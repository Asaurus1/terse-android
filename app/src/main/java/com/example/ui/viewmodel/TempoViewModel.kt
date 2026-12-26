package com.example.ui.viewmodel

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.ai.AiCoreTaskEngine
import com.example.data.ai.LocalTaskParser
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
import com.example.domain.TaskDestination
import com.example.domain.TaskHandoffMode
import com.example.domain.TempoPreferences
import com.example.domain.ThemeModePref
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SnackbarNotice(
    val message: String,
)

class TempoViewModel(application: Application) : AndroidViewModel(application) {
    private val prefsRepo = PreferencesRepository(application)
    private val aiCoreEngine = AiCoreTaskEngine()

    val aiCoreStatus: StateFlow<AiCoreStatus> = aiCoreEngine.status

    val preferences: StateFlow<TempoPreferences> = prefsRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TempoPreferences(),
    )

    val recentPhrases: StateFlow<List<String>> = prefsRepo.recentPhrasesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _isParsing = MutableStateFlow(false)
    val isParsing: StateFlow<Boolean> = _isParsing.asStateFlow()

    private val _activeDraft = MutableStateFlow<ParsedTaskDraft?>(null)
    val activeDraft: StateFlow<ParsedTaskDraft?> = _activeDraft.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<SnackbarNotice>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<SnackbarNotice> = _snackbarEvents.asSharedFlow()

    private val _livePreview = MutableStateFlow<ParsedTaskDraft?>(null)
    val livePreview: StateFlow<ParsedTaskDraft?> = _livePreview.asStateFlow()

    private val _isRefiningPreview = MutableStateFlow(false)
    val isRefiningPreview: StateFlow<Boolean> = _isRefiningPreview.asStateFlow()

    private val _tasksMissingPendingDraft = MutableStateFlow<ParsedTaskDraft?>(null)
    val tasksMissingPendingDraft: StateFlow<ParsedTaskDraft?> = _tasksMissingPendingDraft.asStateFlow()

    private val _showTasksMissingDialog = MutableStateFlow(false)
    val showTasksMissingDialog: StateFlow<Boolean> = _showTasksMissingDialog.asStateFlow()

    private val _authConsentEvents = MutableSharedFlow<IntentSender>(extraBufferCapacity = 2)
    val authConsentEvents: SharedFlow<IntentSender> = _authConsentEvents.asSharedFlow()

    private var pendingApiTarget: ResolvedHandoffTarget? = null
    private var pendingApiDraft: ParsedTaskDraft? = null

    private var cachedAiKey: Pair<String, TempoPreferences>? = null
    private var cachedAiDraft: ParsedTaskDraft? = null

    init {
        viewModelScope.launch {
            aiCoreEngine.refreshStatus()
        }
        viewModelScope.launch {
            combine(_inputText, preferences, aiCoreStatus) { text, prefs, status ->
                Triple(text, prefs, status)
            }.collectLatest { (text, prefs, status) ->
                val trimmed = text.trim()
                if (trimmed.isEmpty()) {
                    _livePreview.value = null
                    _isRefiningPreview.value = false
                    return@collectLatest
                }
                val key = trimmed to prefs
                if (prefs.engineMode == EngineModePref.AUTO &&
                    status is AiCoreStatus.Available &&
                    cachedAiKey == key &&
                    cachedAiDraft != null
                ) {
                    _livePreview.value = cachedAiDraft
                    _isRefiningPreview.value = false
                    return@collectLatest
                }
                val baseline = LocalTaskParser.parse(trimmed, prefs)
                _livePreview.value = baseline
                if (prefs.engineMode != EngineModePref.AUTO || status !is AiCoreStatus.Available) {
                    _isRefiningPreview.value = false
                    return@collectLatest
                }
                _isRefiningPreview.value = true
                try {
                    delay(450L)
                    val refined = withContext(Dispatchers.Default) {
                        aiCoreEngine.parseNaturalLanguage(trimmed, prefs)
                    }
                    if (trimmed == _inputText.value.trim()) {
                        cachedAiKey = key
                        cachedAiDraft = refined
                        _livePreview.value = refined
                    }
                } finally {
                    _isRefiningPreview.value = false
                }
            }
        }
    }

    fun onInputChanged(value: String) {
        _inputText.value = value
    }

    fun clearInput() {
        _inputText.value = ""
        _activeDraft.value = null
    }

    fun applyQuickExample(example: String) {
        _inputText.value = example
    }

    /**
     * Opens the editable draft card, reusing the cached live-preview parse if available.
     */
    fun editCurrentInput() {
        val text = _inputText.value.trim()
        if (text.isEmpty()) {
            _snackbarEvents.tryEmit(SnackbarNotice(getApplication<Application>().getString(R.string.capture_empty_input)))
            return
        }
        val prefs = preferences.value
        val key = text to prefs
        val cached = if (cachedAiKey == key) cachedAiDraft else null
        if (cached != null) {
            TempoLogBuffer.log("Composer", "Edit reused cached parse (engine=${cached.engineSource})")
            _activeDraft.value = cached
            return
        }
        if (prefs.engineMode == EngineModePref.LOCAL_ONLY || aiCoreStatus.value !is AiCoreStatus.Available) {
            val draft = _livePreview.value?.takeIf { it.rawInput == text }
                ?: LocalTaskParser.parse(text, prefs)
            TempoLogBuffer.log("Composer", "Edit used local parser (engine=${draft.engineSource})")
            _activeDraft.value = draft
            return
        }
        viewModelScope.launch {
            _isParsing.value = true
            TempoLogBuffer.log("Composer", "Edit clicked for \"$text\"")
            val draft = withContext(Dispatchers.Default) {
                aiCoreEngine.parseNaturalLanguage(text, prefs)
            }
            if (text == _inputText.value.trim()) {
                cachedAiKey = key
                cachedAiDraft = draft
                _livePreview.value = draft
            }
            _activeDraft.value = draft
            _isParsing.value = false
        }
    }

    /**
     * One-click schedule directly from the current live preview (uses cached AICore result when available).
     */
    fun quickScheduleLivePreview(context: Context) {
        val preview = livePreview.value ?: run {
            _snackbarEvents.tryEmit(SnackbarNotice(context.getString(R.string.capture_empty_input)))
            return
        }
        TempoLogBuffer.log("Composer", "One-click schedule (engine=${preview.engineSource}) -> ${preview.destination}")
        dispatchDraft(context, preview, preview.destination)
    }

    fun updateDraft(transform: (ParsedTaskDraft) -> ParsedTaskDraft) {
        _activeDraft.value = _activeDraft.value?.let(transform)
    }

    fun dismissDraft() {
        _activeDraft.value = null
    }

    fun commitDraft(context: Context, targetDestination: TaskDestination) {
        val draft = _activeDraft.value?.copy(destination = targetDestination) ?: return
        if (draft.title.isBlank()) {
            _snackbarEvents.tryEmit(SnackbarNotice(context.getString(R.string.capture_empty_input)))
            return
        }
        dispatchDraft(context, draft, targetDestination)
    }

    private fun dispatchDraft(
        context: Context,
        draft: ParsedTaskDraft,
        targetDestination: TaskDestination,
    ) {
        val prefs = preferences.value
        val routedDraft = draft.copy(destination = targetDestination)
        val phraseToRemember = routedDraft.rawInput.ifBlank { routedDraft.title }.trim()
        if (phraseToRemember.isNotEmpty()) {
            viewModelScope.launch {
                prefsRepo.addRecentPhrase(phraseToRemember)
            }
        }
        val target = GoogleWorkspaceLauncher.resolveHandoffTarget(
            draft = routedDraft,
            mode = prefs.handoffMode,
            googleTasksEnabled = prefs.googleTasksEnabled,
        )
        TempoLogBuffer.log("Dispatch", "mode=${prefs.handoffMode} tasks=${prefs.googleTasksEnabled} dest=$targetDestination -> target=$target")

        if (prefs.shouldSimulateActions) {
            TempoLogBuffer.log("Dispatch", "Dev mode simulated $target for \"${routedDraft.title}\"")
            emitDevScheduleNotice(context, target, routedDraft.title)
            _inputText.value = ""
            _activeDraft.value = null
            return
        }

        when (target) {
            ResolvedHandoffTarget.CALENDAR_INTENT -> {
                val outcome = GoogleWorkspaceLauncher.launchCalendarInsert(context, routedDraft)
                TempoLogBuffer.log("Dispatch", "Calendar intent -> $outcome")
                emitOutcomeNotice(outcome)
                _inputText.value = ""
                _activeDraft.value = null
            }
            ResolvedHandoffTarget.TASKS_SHARE_INTENT -> {
                if (!GoogleWorkspaceLauncher.isTasksAppInstalled(context)) {
                    TempoLogBuffer.log("Dispatch", "Google Tasks not installed — prompting user")
                    _tasksMissingPendingDraft.value = routedDraft
                    _showTasksMissingDialog.value = true
                    return
                }
                val outcome = GoogleWorkspaceLauncher.launchGoogleTasksHandoff(context, routedDraft)
                TempoLogBuffer.log("Dispatch", "Tasks share -> $outcome")
                emitOutcomeNotice(outcome)
                _inputText.value = ""
                _activeDraft.value = null
            }
            ResolvedHandoffTarget.SPECIAL_TASK_ACTION_INTENT -> {
                val outcome = GoogleWorkspaceLauncher.launchSpecialTaskAction(context, routedDraft)
                TempoLogBuffer.log("Dispatch", "Special task action -> $outcome")
                emitOutcomeNotice(outcome)
                _inputText.value = ""
                _activeDraft.value = null
            }
            ResolvedHandoffTarget.GOOGLE_TASKS_API,
            ResolvedHandoffTarget.GOOGLE_CALENDAR_API -> {
                dispatchViaGoogleApi(context, routedDraft, target)
            }
        }
    }

    private fun dispatchViaGoogleApi(
        context: Context,
        draft: ParsedTaskDraft,
        target: ResolvedHandoffTarget,
    ) {
        viewModelScope.launch {
            _isParsing.value = true
            when (val auth = GoogleWorkspaceApiClient.authorize(context)) {
                is GoogleAuthState.Authorized -> {
                    viewModelScope.launch { prefsRepo.setGoogleAccountConnected(true) }
                    executeGoogleApiCall(auth.accessToken, draft, target)
                }
                is GoogleAuthState.NeedsConsent -> {
                    pendingApiDraft = draft
                    pendingApiTarget = target
                    _authConsentEvents.tryEmit(auth.intentSender)
                }
                is GoogleAuthState.Failed -> {
                    TempoLogBuffer.log("GoogleAuth", "Failed: ${auth.message}")
                    emitOutcomeNotice(LaunchOutcome.ApiError(auth.message))
                }
            }
            _isParsing.value = false
        }
    }

    private suspend fun executeGoogleApiCall(
        accessToken: String,
        draft: ParsedTaskDraft,
        target: ResolvedHandoffTarget,
    ) {
        val result = if (target == ResolvedHandoffTarget.GOOGLE_TASKS_API) {
            GoogleWorkspaceApiClient.createTask(accessToken, draft)
        } else {
            GoogleWorkspaceApiClient.createCalendarEvent(accessToken, draft)
        }
        when (result) {
            GoogleApiResult.Success -> {
                val outcome = if (target == ResolvedHandoffTarget.GOOGLE_TASKS_API) {
                    LaunchOutcome.AddedViaTasksApi
                } else {
                    LaunchOutcome.AddedViaCalendarApi
                }
                emitOutcomeNotice(outcome)
                _inputText.value = ""
                _activeDraft.value = null
            }
            GoogleApiResult.Unauthorized -> {
                prefsRepo.setGoogleAccountConnected(false)
                emitOutcomeNotice(LaunchOutcome.NeedsGoogleAuth)
            }
            is GoogleApiResult.Error -> {
                emitOutcomeNotice(LaunchOutcome.ApiError(result.message))
            }
        }
    }

    fun connectGoogleAccount(context: Context) {
        viewModelScope.launch {
            when (val auth = GoogleWorkspaceApiClient.authorize(context)) {
                is GoogleAuthState.Authorized -> {
                    prefsRepo.setGoogleAccountConnected(true)
                    _snackbarEvents.tryEmit(SnackbarNotice(getApplication<Application>().getString(R.string.google_account_connected)))
                }
                is GoogleAuthState.NeedsConsent -> {
                    pendingApiDraft = null
                    pendingApiTarget = null
                    _authConsentEvents.tryEmit(auth.intentSender)
                }
                is GoogleAuthState.Failed -> {
                    prefsRepo.setGoogleAccountConnected(false)
                    emitOutcomeNotice(LaunchOutcome.ApiError(auth.message))
                }
            }
        }
    }

    fun disconnectGoogleAccount() {
        viewModelScope.launch {
            prefsRepo.setGoogleAccountConnected(false)
            TempoLogBuffer.log("GoogleAuth", "Google account marked disconnected")
        }
    }

    fun onGoogleConsentResult(activity: Activity, resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK) {
            pendingApiDraft = null
            pendingApiTarget = null
            val details = GoogleWorkspaceApiClient.extractAuthFailureDetails(activity, resultCode, data)
            TempoLogBuffer.log("GoogleAuth", "Consent failed/canceled: $details")
            emitOutcomeNotice(LaunchOutcome.ApiError(details))
            return
        }
        val token = GoogleWorkspaceApiClient.extractTokenFromResult(activity, data)
        if (token.isNullOrBlank()) {
            pendingApiDraft = null
            pendingApiTarget = null
            emitOutcomeNotice(LaunchOutcome.NeedsGoogleAuth)
            return
        }
        viewModelScope.launch {
            prefsRepo.setGoogleAccountConnected(true)
            val draft = pendingApiDraft
            val target = pendingApiTarget
            pendingApiDraft = null
            pendingApiTarget = null
            if (draft != null && target != null) {
                _isParsing.value = true
                executeGoogleApiCall(token, draft, target)
                _isParsing.value = false
            } else {
                _snackbarEvents.tryEmit(SnackbarNotice(getApplication<Application>().getString(R.string.google_account_connected)))
            }
        }
    }

    fun dismissTasksMissingDialog() {
        _showTasksMissingDialog.value = false
        _tasksMissingPendingDraft.value = null
    }

    fun switchToCalendarDefaultFromPrompt(context: Context) {
        val pending = _tasksMissingPendingDraft.value
        _showTasksMissingDialog.value = false
        _tasksMissingPendingDraft.value = null
        viewModelScope.launch {
            prefsRepo.setGoogleTasksEnabled(false)
        }
        TempoLogBuffer.log("Settings", "Google Tasks disabled from missing-Tasks prompt")
        if (pending != null) {
            val calDraft = pending.copy(destination = TaskDestination.CALENDAR)
            val outcome = GoogleWorkspaceLauncher.launchCalendarInsert(context, calDraft)
            emitOutcomeNotice(outcome)
            _inputText.value = ""
            _activeDraft.value = null
        }
    }

    fun openTasksWebFromPrompt(context: Context) {
        val pending = _tasksMissingPendingDraft.value
        _showTasksMissingDialog.value = false
        _tasksMissingPendingDraft.value = null
        val outcome = if (pending != null) {
            GoogleWorkspaceLauncher.launchGoogleTasksHandoff(context, pending)
        } else {
            GoogleWorkspaceLauncher.openTasksApp(context)
        }
        TempoLogBuffer.log("Dispatch", "Fallback Tasks web handoff -> $outcome")
        if (pending != null) {
            emitOutcomeNotice(outcome)
            _inputText.value = ""
            _activeDraft.value = null
        }
    }

    fun openCalendarApp(context: Context) {
        if (preferences.value.shouldSimulateActions) {
            TempoLogBuffer.log("Tabs", "Calendar tab tapped (simulated — launch skipped)")
            return
        }
        val outcome = GoogleWorkspaceLauncher.openCalendarApp(context)
        TempoLogBuffer.log("Tabs", "Calendar tab opened -> $outcome")
    }

    fun openTasksApp(context: Context) {
        if (preferences.value.shouldSimulateActions) {
            TempoLogBuffer.log("Tabs", "Tasks tab tapped (simulated — launch skipped)")
            return
        }
        if (!GoogleWorkspaceLauncher.isTasksAppInstalled(context)) {
            TempoLogBuffer.log("Tabs", "Tasks tab tapped — Google Tasks not installed, prompting user")
            _tasksMissingPendingDraft.value = null
            _showTasksMissingDialog.value = true
            return
        }
        val outcome = GoogleWorkspaceLauncher.openTasksApp(context)
        TempoLogBuffer.log("Tabs", "Tasks tab opened -> $outcome")
    }

    fun refreshAiCoreStatus() {
        viewModelScope.launch { aiCoreEngine.refreshStatus() }
    }

    fun downloadGeminiNano() {
        viewModelScope.launch { aiCoreEngine.downloadModel() }
    }

    fun setDefaultDuration(minutes: Int) {
        viewModelScope.launch { prefsRepo.setDefaultDuration(minutes) }
    }

    fun setTimeAnchorHours(morning: Int? = null, afternoon: Int? = null, evening: Int? = null) {
        viewModelScope.launch { prefsRepo.setTimeAnchorHours(morning, afternoon, evening) }
    }

    fun setEngineMode(mode: EngineModePref) {
        viewModelScope.launch { prefsRepo.setEngineMode(mode) }
    }

    fun setDevModeEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setDevModeEnabled(enabled) }
    }

    fun setSimulateActionsEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setSimulateActionsEnabled(enabled) }
    }

    fun setBottomLayoutEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setBottomLayoutEnabled(enabled) }
    }

    fun setThemeMode(mode: ThemeModePref) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun setGoogleTasksEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setGoogleTasksEnabled(enabled) }
    }

    fun setExperimentalDatedTasksEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setExperimentalDatedTasksEnabled(enabled) }
    }

    fun setGoogleAccountApisEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setGoogleAccountApisEnabled(enabled) }
    }

    private fun emitDevScheduleNotice(context: Context, target: ResolvedHandoffTarget, title: String) {
        val base = when (target) {
            ResolvedHandoffTarget.CALENDAR_INTENT -> context.getString(R.string.msg_dev_mode_calendar)
            ResolvedHandoffTarget.TASKS_SHARE_INTENT -> context.getString(R.string.msg_dev_mode_tasks)
            ResolvedHandoffTarget.SPECIAL_TASK_ACTION_INTENT -> context.getString(R.string.msg_dev_mode_task_action)
            ResolvedHandoffTarget.GOOGLE_TASKS_API -> context.getString(R.string.msg_dev_mode_tasks_api)
            ResolvedHandoffTarget.GOOGLE_CALENDAR_API -> context.getString(R.string.msg_dev_mode_calendar_api)
        }
        _snackbarEvents.tryEmit(SnackbarNotice("$base — \"$title\""))
    }

    private fun emitOutcomeNotice(outcome: LaunchOutcome) {
        val app = getApplication<Application>()
        val msg = when (outcome) {
            LaunchOutcome.OpenedNativeCalendar -> app.getString(R.string.msg_opened_calendar)
            LaunchOutcome.OpenedWebCalendar -> app.getString(R.string.msg_opened_calendar_web)
            LaunchOutcome.OpenedNativeTasks -> app.getString(R.string.msg_opened_tasks)
            LaunchOutcome.OpenedWebTasks -> app.getString(R.string.msg_opened_tasks_web)
            LaunchOutcome.OpenedTaskAction -> app.getString(R.string.msg_opened_task_action)
            LaunchOutcome.AddedViaTasksApi -> app.getString(R.string.msg_added_tasks_api)
            LaunchOutcome.AddedViaCalendarApi -> app.getString(R.string.msg_added_calendar_api)
            LaunchOutcome.NeedsGoogleAuth -> app.getString(R.string.google_account_needed)
            is LaunchOutcome.ApiError -> "${app.getString(R.string.msg_api_error)} (${outcome.message})"
            LaunchOutcome.CopiedFallback -> app.getString(R.string.msg_copied_task)
        }
        _snackbarEvents.tryEmit(SnackbarNotice(msg))
    }

    override fun onCleared() {
        super.onCleared()
        aiCoreEngine.close()
    }
}
