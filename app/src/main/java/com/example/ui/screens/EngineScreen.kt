package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddToHomeScreen
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.ai.TempoLogBuffer
import com.example.data.ai.TempoLogEntry
import com.example.data.integration.GoogleWorkspaceLauncher
import com.example.domain.AiCoreStatus
import com.example.domain.EngineModePref
import com.example.domain.TaskHandoffMode
import com.example.domain.TempoPreferences
import com.example.domain.ThemeModePref
import com.example.ui.quickadd.QuickAddActivity
import com.example.ui.quickadd.QuickAddTileService
import com.example.ui.theme.JetBrainsMono
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EngineScreen(
    aiCoreStatus: AiCoreStatus,
    preferences: TempoPreferences,
    onRefreshStatus: () -> Unit,
    onDownloadNano: () -> Unit,
    onGoogleTasksEnabledChange: (Boolean) -> Unit,
    onDefaultDurationChange: (Int) -> Unit,
    onAnchorHourChange: (Int?, Int?, Int?) -> Unit,
    onEngineModeChange: (EngineModePref) -> Unit,
    onDevModeChange: (Boolean) -> Unit,
    onSimulateActionsChange: (Boolean) -> Unit,
    onBottomLayoutChange: (Boolean) -> Unit,
    onThemeModeChange: (ThemeModePref) -> Unit,
    onExperimentalDatedTasksChange: (Boolean) -> Unit,
    onGoogleAccountApisChange: (Boolean) -> Unit,
    onConnectGoogleAccount: () -> Unit,
    onDisconnectGoogleAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val hourFmt = DateTimeFormatter.ofPattern("h a")
    var showLogsSheet by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "settings_header") {
                Text(
                    text = stringResource(R.string.settings_screen_title),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            // Scheduling Defaults Card (user customization only)
            item(key = "defaults_card") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_defaults_title),
                            style = MaterialTheme.typography.titleMedium,
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "DEFAULT EVENT DURATION",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(15, 30, 45, 60).forEach { mins ->
                                    FilterChip(
                                        selected = preferences.defaultDurationMinutes == mins,
                                        onClick = { onDefaultDurationChange(mins) },
                                        label = { Text("${mins}m") },
                                        modifier = Modifier.testTag("default_dur_$mins"),
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "TIME-OF-DAY ANCHORS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            AnchorHourRow(
                                label = "Morning",
                                valueLabel = LocalTime.of(preferences.morningHour, 0).format(hourFmt),
                                onDecrement = { onAnchorHourChange(preferences.morningHour - 1, null, null) },
                                onIncrement = { onAnchorHourChange(preferences.morningHour + 1, null, null) },
                            )
                            AnchorHourRow(
                                label = "Afternoon",
                                valueLabel = LocalTime.of(preferences.afternoonHour, 0).format(hourFmt),
                                onDecrement = { onAnchorHourChange(null, preferences.afternoonHour - 1, null) },
                                onIncrement = { onAnchorHourChange(null, preferences.afternoonHour + 1, null) },
                            )
                            AnchorHourRow(
                                label = "Evening",
                                valueLabel = LocalTime.of(preferences.eveningHour, 0).format(hourFmt),
                                onDecrement = { onAnchorHourChange(null, null, preferences.eveningHour - 1) },
                                onIncrement = { onAnchorHourChange(null, null, preferences.eveningHour + 1) },
                            )
                        }
                    }
                }
            }

            // Task Handoff Card (app routing behavior)
            item(key = "handoff_card") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_handoff_label),
                            style = MaterialTheme.typography.titleMedium,
                        )

                        val useGoogleApis = preferences.handoffMode == TaskHandoffMode.GOOGLE_ACCOUNT
                        val tasksEnabled = preferences.googleTasksEnabled
                        val useBetaTaskAction = preferences.experimentalDatedTasksEnabled

                        val isTasksInstalled = remember(context) {
                            GoogleWorkspaceLauncher.isTasksAppInstalled(context)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.handoff_google_tasks_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = stringResource(
                                        if (tasksEnabled) R.string.handoff_google_tasks_subtitle_on
                                        else R.string.handoff_google_tasks_subtitle_off,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (tasksEnabled && !isTasksInstalled && !useGoogleApis) {
                                    Text(
                                        text = stringResource(R.string.settings_tasks_not_installed),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            Switch(
                                checked = tasksEnabled,
                                onCheckedChange = onGoogleTasksEnabledChange,
                                modifier = Modifier.testTag("handoff_google_tasks_switch"),
                            )
                        }

                        if (tasksEnabled) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.handoff_beta_switch_title),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (!useGoogleApis) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = stringResource(R.string.handoff_beta_switch_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                            alpha = if (!useGoogleApis) 1f else 0.7f,
                                        ),
                                    )
                                }
                                Switch(
                                    checked = useBetaTaskAction,
                                    enabled = !useGoogleApis,
                                    onCheckedChange = onExperimentalDatedTasksChange,
                                    modifier = Modifier.testTag("handoff_beta_switch"),
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.handoff_google_api_switch_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = stringResource(
                                        if (tasksEnabled) R.string.handoff_google_api_switch_subtitle
                                        else R.string.handoff_google_api_switch_subtitle_cal_only,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = useGoogleApis,
                                onCheckedChange = onGoogleAccountApisChange,
                                modifier = Modifier.testTag("handoff_google_api_switch"),
                            )
                        }

                        if (useGoogleApis) {
                            if (preferences.googleAccountConnected) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.google_account_connected),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.secondary,
                                    )
                                    TextButton(
                                        onClick = onDisconnectGoogleAccount,
                                        modifier = Modifier.testTag("google_account_disconnect_button"),
                                    ) {
                                        Text(stringResource(R.string.google_account_disconnect))
                                    }
                                }
                            } else {
                                OutlinedButton(
                                    onClick = onConnectGoogleAccount,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.testTag("google_account_connect_button"),
                                ) {
                                    Text(stringResource(R.string.google_account_connect))
                                }
                            }
                        }
                    }
                }
            }

            // Quick Pop-Up, On-device AI, and Dev Mode Card
            item(key = "toggles_card") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = stringResource(R.string.settings_theme_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ThemeModePref.entries.forEach { mode ->
                                    FilterChip(
                                        selected = preferences.themeMode == mode,
                                        onClick = { onThemeModeChange(mode) },
                                        label = { Text(mode.label) },
                                        modifier = Modifier.testTag("theme_mode_${mode.name.lowercase()}"),
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_bottom_layout_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = stringResource(R.string.settings_bottom_layout_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = preferences.bottomLayoutEnabled,
                                onCheckedChange = onBottomLayoutChange,
                                modifier = Modifier.testTag("bottom_layout_switch"),
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_quick_add_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = stringResource(R.string.settings_quick_add_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(
                                onClick = { pinQuickAddShortcut(context) },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.testTag("pin_quick_add_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AddToHomeScreen,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.settings_quick_add_pin))
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        val isAiReady = aiCoreStatus is AiCoreStatus.Available
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_ai_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isAiReady) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = conciseAiStatus(aiCoreStatus, preferences.engineMode),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isAiReady) 1f else 0.78f),
                                )
                            }
                            Switch(
                                checked = isAiReady && preferences.engineMode == EngineModePref.AUTO,
                                enabled = isAiReady,
                                onCheckedChange = { useAi ->
                                    onEngineModeChange(if (useAi) EngineModePref.AUTO else EngineModePref.LOCAL_ONLY)
                                },
                                modifier = Modifier.testTag("use_aicore_switch"),
                            )
                        }

                        if (aiCoreStatus is AiCoreStatus.Downloading) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }

                        if (aiCoreStatus is AiCoreStatus.Downloadable || aiCoreStatus is AiCoreStatus.Failed) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = onDownloadNano,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.testTag("engine_download_button"),
                                ) {
                                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.engine_download_button))
                                }
                                TextButton(onClick = onRefreshStatus) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.engine_recheck_button))
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.dev_mode_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = stringResource(R.string.dev_mode_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = preferences.devModeEnabled,
                                onCheckedChange = onDevModeChange,
                                modifier = Modifier.testTag("dev_mode_switch"),
                            )
                        }

                        if (preferences.devModeEnabled) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.dev_simulate_actions_title),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = stringResource(R.string.dev_simulate_actions_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = preferences.simulateActionsEnabled,
                                    onCheckedChange = onSimulateActionsChange,
                                    modifier = Modifier.testTag("simulate_actions_switch"),
                                )
                            }

                            OutlinedButton(
                                onClick = { showLogsSheet = true },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .padding(start = 12.dp)
                                    .testTag("view_logs_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Terminal,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.settings_view_logs))
                            }
                        }
                    }
                }
            }

            // Quiet single-line privacy footnote
            item(key = "privacy_footnote") {
                Text(
                    text = stringResource(
                        if (preferences.handoffMode == TaskHandoffMode.GOOGLE_ACCOUNT) {
                            R.string.settings_privacy_note_api
                        } else {
                            R.string.settings_privacy_note
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                )
            }

            item(key = "settings_bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showLogsSheet) {
        val logEntries by TempoLogBuffer.entries.collectAsStateWithLifecycle()
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showLogsSheet = false },
            sheetState = sheetState,
        ) {
            DiagnosticLogsSheetContent(
                entries = logEntries,
                onCopy = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Terse Logs", TempoLogBuffer.formatAll()))
                    Toast.makeText(context, context.getString(R.string.logs_copied), Toast.LENGTH_SHORT).show()
                },
                onClear = { TempoLogBuffer.clear() },
            )
        }
    }
}

@Composable
private fun DiagnosticLogsSheetContent(
    entries: List<TempoLogEntry>,
    onCopy: () -> Unit,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.logs_sheet_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = onCopy,
                    enabled = entries.isNotEmpty(),
                    modifier = Modifier.testTag("logs_copy_button"),
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.logs_copy))
                }
                TextButton(
                    onClick = onClear,
                    enabled = entries.isNotEmpty(),
                    modifier = Modifier.testTag("logs_clear_button"),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.logs_clear))
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 160.dp, max = 380.dp),
        ) {
            if (entries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.logs_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(entries.asReversed()) { entry ->
                        Text(
                            text = "${entry.timestamp} [${entry.tag}] ${entry.message}",
                            fontFamily = JetBrainsMono,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

private fun pinQuickAddShortcut(context: Context) {
    if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
        Toast.makeText(context, context.getString(R.string.settings_quick_add_pin_unsupported), Toast.LENGTH_SHORT).show()
        return
    }
    val shortcutIntent = Intent(context, QuickAddActivity::class.java).apply {
        action = QuickAddTileService.ACTION_QUICK_ADD
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
    val shortcut = ShortcutInfoCompat.Builder(context, "tempo_quick_add_pinned")
        .setShortLabel(context.getString(R.string.shortcut_quick_add_short))
        .setLongLabel(context.getString(R.string.shortcut_quick_add_long))
        .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher_round))
        .setIntent(shortcutIntent)
        .build()

    val requested = ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
    TempoLogBuffer.log("Shortcut", "requestPinShortcut() returned $requested")
    val msgRes = if (requested) R.string.settings_quick_add_pin_requested else R.string.settings_quick_add_pin_unsupported
    Toast.makeText(context, context.getString(msgRes), Toast.LENGTH_SHORT).show()
}

@Composable
private fun AnchorHourRow(
    label: String,
    valueLabel: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDecrement) {
                Icon(Icons.Rounded.Remove, contentDescription = "Earlier $label", modifier = Modifier.size(18.dp))
            }
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.width(56.dp),
                textAlign = TextAlign.Center,
            )
            IconButton(onClick = onIncrement) {
                Icon(Icons.Rounded.Add, contentDescription = "Later $label", modifier = Modifier.size(18.dp))
            }
        }
    }
}

private fun conciseAiStatus(status: AiCoreStatus, mode: EngineModePref): String = when (status) {
    is AiCoreStatus.Available -> if (mode == EngineModePref.LOCAL_ONLY) {
        "Off — using built-in parser"
    } else {
        "Gemini Nano ready"
    }
    is AiCoreStatus.Downloadable -> "Gemini Nano not downloaded (using built-in parser)"
    is AiCoreStatus.Downloading -> "Downloading Gemini Nano… (using built-in parser)"
    is AiCoreStatus.Checking -> "Checking availability…"
    is AiCoreStatus.Unavailable -> "Not available on this device (using built-in parser)"
    is AiCoreStatus.Failed -> "Download failed — using built-in parser"
}
