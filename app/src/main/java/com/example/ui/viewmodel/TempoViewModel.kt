package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.ai.AiCoreTaskEngine
import com.example.data.ai.LocalTaskParser
import com.example.data.ai.TempoLogBuffer
import com.example.data.integration.GoogleWorkspaceLauncher
import com.example.data.integration.LaunchOutcome
import com.example.data.local.PreferencesRepository
import com.example.domain.AiCoreStatus
import com.example.domain.DefaultDestinationPref
import com.example.domain.EngineModePref
import com.example.domain.ParsedTaskDraft
import com.example.domain.TaskDestination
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
        val phraseToRemember = draft.rawInput.ifBlank { draft.title }.trim()
        if (phraseToRemember.isNotEmpty()) {
            viewModelScope.launch {
                prefsRepo.addRecentPhrase(phraseToRemember)
            }
        }
        if (preferences.value.shouldSimulateActions) {
            TempoLogBuffer.log("Dispatch", "Dev mode simulated $targetDestination for \"${draft.title}\"")
            emitDevScheduleNotice(context, targetDestination, draft.title)
        } else {
            if (targetDestination == TaskDestination.TASKS && !GoogleWorkspaceLauncher.isTasksAppInstalled(context)) {
                TempoLogBuffer.log("Dispatch", "Google Tasks not installed — prompting user")
                _tasksMissingPendingDraft.value = draft
                _showTasksMissingDialog.value = true
                return
            }
            val outcome = when (targetDestination) {
                TaskDestination.CALENDAR -> GoogleWorkspaceLauncher.launchCalendarInsert(context, draft)
                TaskDestination.TASKS -> GoogleWorkspaceLauncher.launchGoogleTasksHandoff(context, draft)
            }
            TempoLogBuffer.log("Dispatch", "Sent $targetDestination -> $outcome")
            emitOutcomeNotice(outcome)
        }
        _inputText.value = ""
        _activeDraft.value = null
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
            prefsRepo.setDefaultDestination(DefaultDestinationPref.CALENDAR)
        }
        TempoLogBuffer.log("Settings", "Default destination switched to CALENDAR from missing-Tasks prompt")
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

    fun setDefaultDestination(pref: DefaultDestinationPref) {
        viewModelScope.launch { prefsRepo.setDefaultDestination(pref) }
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

    private fun emitDevScheduleNotice(context: Context, destination: TaskDestination, title: String) {
        val base = when (destination) {
            TaskDestination.CALENDAR -> context.getString(R.string.msg_dev_mode_calendar)
            TaskDestination.TASKS -> context.getString(R.string.msg_dev_mode_tasks)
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
            LaunchOutcome.CopiedFallback -> app.getString(R.string.msg_copied_task)
        }
        _snackbarEvents.tryEmit(SnackbarNotice(msg))
    }

    override fun onCleared() {
        super.onCleared()
        aiCoreEngine.close()
    }
}
