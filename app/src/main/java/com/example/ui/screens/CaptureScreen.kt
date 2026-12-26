package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.integration.GoogleWorkspaceLauncher
import com.example.data.integration.ResolvedHandoffTarget
import com.example.domain.ParsedTaskDraft
import com.example.domain.RecurrenceRule
import com.example.domain.ScheduleFormatters
import com.example.domain.TaskDestination
import com.example.domain.TaskHandoffMode
import com.example.domain.TempoPreferences
import com.example.ui.components.DestinationSegmentToggle
import com.example.ui.components.TempoDatePickerDialog
import com.example.ui.components.TempoTimePickerDialog
import com.example.ui.components.TokenChip
import com.example.ui.components.rememberShimmerTextBrush
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val quickExamples = listOf(
    "Dentist next Tuesday at 2:30pm for 45 min",
    "Buy groceries tomorrow evening",
    "Team standup every weekday at 9:30am",
    "Pay rent on the 1st every month",
    "Call Sarah in 2 hours",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptureScreen(
    inputText: String,
    livePreview: ParsedTaskDraft?,
    isRefiningPreview: Boolean,
    activeDraft: ParsedTaskDraft?,
    isParsing: Boolean,
    preferences: TempoPreferences,
    recentPhrases: List<String>,
    onInputChanged: (String) -> Unit,
    onClearInput: () -> Unit,
    onQuickExample: (String) -> Unit,
    onEditClick: () -> Unit,
    onQuickScheduleClick: () -> Unit,
    onUpdateDraft: ((ParsedTaskDraft) -> ParsedTaskDraft) -> Unit,
    onDismissDraft: () -> Unit,
    onCommitDraft: (TaskDestination) -> Unit,
    onOpenSettingsTab: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                onInputChanged(spoken)
            }
        }
    }

    val headerDate = remember {
        LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()))
    }

    val headerContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = headerDate.uppercase(Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            if (preferences.devModeEnabled) {
                Surface(
                    onClick = onOpenSettingsTab,
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.testTag("dev_mode_header_chip"),
                ) {
                    Text(
                        text = stringResource(R.string.dev_mode_chip),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }

    val composerContent: @Composable () -> Unit = {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.secondary,
                                        ),
                                    ),
                                ),
                        )

                        Column(modifier = Modifier.padding(16.dp)) {
                            OutlinedTextField(
                                value = inputText,
                                onValueChange = onInputChanged,
                                placeholder = {
                                    Text(
                                        text = stringResource(R.string.capture_placeholder),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    )
                                },
                                textStyle = MaterialTheme.typography.bodyLarge,
                                minLines = 3,
                                maxLines = 6,
                                shape = RoundedCornerShape(16.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                ),
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Sentences,
                                    imeAction = ImeAction.Done,
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = { onQuickScheduleClick() },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("capture_input_field"),
                            )

                            // Live Instant Token Preview Strip
                            AnimatedVisibility(
                                visible = livePreview != null,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically(),
                            ) {
                                if (livePreview != null) {
                                    val titleColor = MaterialTheme.colorScheme.onSurface
                                    val titleStyle = if (isRefiningPreview) {
                                        MaterialTheme.typography.titleSmall.copy(
                                            brush = rememberShimmerTextBrush(titleColor),
                                        )
                                    } else {
                                        MaterialTheme.typography.titleSmall.copy(color = titleColor)
                                    }
                                    Column(modifier = Modifier.padding(top = 12.dp)) {
                                        Text(
                                            text = livePreview.title.ifBlank { "PREVIEW" },
                                            style = titleStyle,
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            val handoff = GoogleWorkspaceLauncher.describeHandoff(
                                                draft = livePreview,
                                                mode = preferences.handoffMode,
                                                googleTasksEnabled = preferences.googleTasksEnabled,
                                            )
                                            val isCal = handoff.isCalendarStyle
                                            TokenChip(
                                                icon = if (isCal) Icons.Outlined.CalendarMonth else Icons.Outlined.TaskAlt,
                                                label = handoff.label,
                                                containerColor = if (isCal) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                                                contentColor = if (isCal) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                                isShimmering = isRefiningPreview,
                                            )
                                            if (livePreview.date != null) {
                                                TokenChip(
                                                    icon = Icons.Outlined.CalendarToday,
                                                    label = ScheduleFormatters.formatDateLabel(livePreview.date),
                                                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                                    isShimmering = isRefiningPreview,
                                                )
                                            }
                                            if (!livePreview.isAllDay && livePreview.time != null) {
                                                val timeLabel = if (isCal && livePreview.hasExplicitDuration) {
                                                    "${ScheduleFormatters.formatTimeLabel(livePreview.time, false)} · ${ScheduleFormatters.formatDurationLabel(livePreview.durationMinutes, false)}"
                                                } else {
                                                    ScheduleFormatters.formatTimeLabel(livePreview.time, false)
                                                }
                                                TokenChip(
                                                    icon = Icons.Outlined.Schedule,
                                                    label = timeLabel,
                                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                                    isShimmering = isRefiningPreview,
                                                )
                                            } else if (livePreview.isAllDay && livePreview.date != null) {
                                                TokenChip(
                                                    icon = Icons.Outlined.Schedule,
                                                    label = "All day",
                                                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                                    isShimmering = isRefiningPreview,
                                                )
                                            }
                                            if (livePreview.recurrence != RecurrenceRule.NONE) {
                                                TokenChip(
                                                    icon = Icons.Outlined.Repeat,
                                                    label = livePreview.recurrence.label,
                                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                                    isShimmering = isRefiningPreview,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // Action Row: Voice + Clear on left; Edit + Schedule on right
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    IconButton(
                                        onClick = {
                                            val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak a task and time")
                                            }
                                            if (speechIntent.resolveActivity(context.packageManager) != null) {
                                                runCatching { speechLauncher.launch(speechIntent) }
                                                    .onFailure { onShowMessage(context.getString(R.string.capture_mic_unavailable)) }
                                            } else {
                                                onShowMessage(context.getString(R.string.capture_mic_unavailable))
                                            }
                                        },
                                        modifier = Modifier.testTag("capture_voice_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Mic,
                                            contentDescription = stringResource(R.string.capture_action_voice),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    if (inputText.isNotEmpty()) {
                                        IconButton(
                                            onClick = onClearInput,
                                            modifier = Modifier.testTag("capture_clear_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Close,
                                                contentDescription = stringResource(R.string.capture_action_clear),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedButton(
                                        onClick = onEditClick,
                                        enabled = inputText.isNotBlank() && !isParsing,
                                        shape = RoundedCornerShape(14.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        modifier = Modifier.testTag("capture_edit_button"),
                                    ) {
                                        if (isParsing) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                        } else {
                                            Icon(
                                                imageVector = Icons.Outlined.Edit,
                                                contentDescription = null,
                                                modifier = Modifier.size(17.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                        }
                                        Text(stringResource(R.string.capture_action_edit))
                                    }

                                    val scheduleIsCalendar = livePreview?.let {
                                        GoogleWorkspaceLauncher.describeHandoff(
                                            draft = it,
                                            mode = preferences.handoffMode,
                                            googleTasksEnabled = preferences.googleTasksEnabled,
                                        ).isCalendarStyle
                                    } ?: !preferences.googleTasksEnabled
                                    Button(
                                        onClick = onQuickScheduleClick,
                                        enabled = inputText.isNotBlank() && !isParsing,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (scheduleIsCalendar) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.secondary,
                                            contentColor = if (scheduleIsCalendar) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSecondary,
                                        ),
                                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                                        modifier = Modifier.testTag("capture_schedule_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.capture_action_schedule))
                                    }
                                }
                            }
                        }
                    }
                }
    }

    val suggestionsContent: @Composable () -> Unit = {
        val hasRecents = recentPhrases.isNotEmpty()
                    val suggestionItems = remember(recentPhrases) {
                        if (recentPhrases.isEmpty()) {
                            quickExamples.map { it to false }
                        } else {
                            val recentSet = recentPhrases.map { it.lowercase(Locale.ROOT) }.toSet()
                            val combined = recentPhrases.map { it to true }.toMutableList()
                            if (combined.size < 5) {
                                quickExamples
                                    .filter { it.lowercase(Locale.ROOT) !in recentSet }
                                    .take(5 - combined.size)
                                    .forEach { combined += (it to false) }
                            }
                            combined
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(
                                if (hasRecents) R.string.section_recents else R.string.section_examples,
                            ).uppercase(Locale.getDefault()),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            suggestionItems.forEachIndexed { idx, (phrase, isRecent) ->
                                SuggestionChip(
                                    onClick = { onQuickExample(phrase) },
                                    icon = if (isRecent) {
                                        {
                                            Icon(
                                                imageVector = Icons.Outlined.History,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    } else null,
                                    label = {
                                        Text(
                                            text = phrase,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag(
                                        if (isRecent) "recent_phrase_$idx" else "quick_example_$idx",
                                    ),
                                )
                            }
                        }
                    }
    }

    val draftContent: @Composable () -> Unit = {
        if (activeDraft != null) {
            ParsedDraftCard(
                draft = activeDraft,
                handoffMode = preferences.handoffMode,
                googleTasksEnabled = preferences.googleTasksEnabled,
                onUpdate = onUpdateDraft,
                onPickDate = { showDatePicker = true },
                onPickTime = { showTimePicker = true },
                onDismiss = onDismissDraft,
                onCommit = onCommitDraft,
            )
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (preferences.bottomLayoutEnabled) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .align(Alignment.TopCenter)
                    .padding(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 28.dp),
            ) {
                headerContent()
                Spacer(modifier = Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
                ) {
                    if (activeDraft != null) {
                        draftContent()
                    } else {
                        suggestionsContent()
                    }
                    composerContent()
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .align(Alignment.TopCenter),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                item(key = "header") { headerContent() }
                item(key = "composer") { composerContent() }
                if (activeDraft == null) {
                    item(key = "suggestions") { suggestionsContent() }
                } else {
                    item(key = "draft_card") { draftContent() }
                }
                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    if (showDatePicker && activeDraft != null) {
        TempoDatePickerDialog(
            initialDate = activeDraft.date,
            onDismiss = { showDatePicker = false },
            onDateSelected = { picked ->
                onUpdateDraft { it.copy(date = picked) }
            },
        )
    }

    if (showTimePicker && activeDraft != null) {
        TempoTimePickerDialog(
            initialTime = activeDraft.time,
            onDismiss = { showTimePicker = false },
            onTimeSelected = { picked ->
                onUpdateDraft { it.copy(time = picked, isAllDay = false) }
            },
        )
    }
}

@Composable
private fun ParsedDraftCard(
    draft: ParsedTaskDraft,
    handoffMode: TaskHandoffMode,
    googleTasksEnabled: Boolean,
    onUpdate: ((ParsedTaskDraft) -> ParsedTaskDraft) -> Unit,
    onPickDate: () -> Unit,
    onPickTime: () -> Unit,
    onDismiss: () -> Unit,
    onCommit: (TaskDestination) -> Unit,
) {
    val handoff = GoogleWorkspaceLauncher.describeHandoff(
        draft = draft,
        mode = handoffMode,
        googleTasksEnabled = googleTasksEnabled,
    )
    val isCalendar = handoff.isCalendarStyle
    val isTaskExp = handoff.target == ResolvedHandoffTarget.SPECIAL_TASK_ACTION_INTENT
    val primaryBtnColor = if (isCalendar) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
    val onPrimaryBtnColor = if (isCalendar) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondary

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.5.dp,
            if (isCalendar) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
        ),
        tonalElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("parsed_draft_card"),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.capture_draft_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = ScheduleFormatters.formatRelativeHint(draft.date, draft.time, draft.isAllDay),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (googleTasksEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DestinationSegmentToggle(
                        selected = if (isCalendar) TaskDestination.CALENDAR else TaskDestination.TASKS,
                        tasksLabel = if (isTaskExp) "Task (exp)" else "Tasks",
                        onSelect = { dest -> onUpdate { it.copy(destination = dest) } },
                    )
                    val routingHintRes = when {
                        isTaskExp -> R.string.handoff_hint_task_exp
                        handoff.target == ResolvedHandoffTarget.CALENDAR_INTENT &&
                            draft.destination == TaskDestination.TASKS &&
                            draft.date != null -> R.string.handoff_hint_calendar_keeps_date
                        else -> null
                    }
                    if (routingHintRes != null) {
                        Text(
                            text = stringResource(routingHintRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = draft.title,
                onValueChange = { updated -> onUpdate { it.copy(title = updated) } },
                label = { Text(stringResource(R.string.capture_title_label)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("draft_title_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TokenChip(
                    icon = Icons.Outlined.CalendarToday,
                    label = ScheduleFormatters.formatDateLabel(draft.date),
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    onClick = onPickDate,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("draft_date_chip"),
                )
                TokenChip(
                    icon = Icons.Outlined.Schedule,
                    label = ScheduleFormatters.formatTimeLabel(draft.time, draft.isAllDay),
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    onClick = onPickTime,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("draft_time_chip"),
                )
            }

            if (isCalendar) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "DURATION",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = draft.isAllDay,
                            onClick = { onUpdate { it.copy(isAllDay = true, time = null) } },
                            label = { Text("All day") },
                            modifier = Modifier.testTag("duration_all_day"),
                        )
                        listOf(15, 30, 45, 60, 90, 120).forEach { mins ->
                            FilterChip(
                                selected = !draft.isAllDay && draft.durationMinutes == mins,
                                onClick = {
                                    onUpdate {
                                        it.copy(
                                            isAllDay = false,
                                            durationMinutes = mins,
                                            hasExplicitDuration = true,
                                            time = it.time ?: LocalTime.of(9, 0),
                                        )
                                    }
                                },
                                label = { Text(ScheduleFormatters.formatDurationLabel(mins, false)) },
                                modifier = Modifier.testTag("duration_$mins"),
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "REPEAT",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    RecurrenceRule.entries.forEach { rule ->
                        FilterChip(
                            selected = draft.recurrence == rule,
                            onClick = { onUpdate { it.copy(recurrence = rule) } },
                            label = { Text(rule.label) },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = draft.notes,
                onValueChange = { updated -> onUpdate { it.copy(notes = updated) } },
                label = { Text(stringResource(R.string.capture_notes_hint)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Notes,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                maxLines = 2,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("draft_notes_input"),
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("draft_discard_button"),
                ) {
                    Text(
                        text = "Cancel",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Button(
                    onClick = { onCommit(draft.destination) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryBtnColor,
                        contentColor = onPrimaryBtnColor,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("draft_commit_primary_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.capture_action_schedule),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}
