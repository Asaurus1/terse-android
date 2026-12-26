package com.example

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddTask
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.rounded.AddTask
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.domain.ThemeModePref
import com.example.ui.screens.CaptureScreen
import com.example.ui.screens.EngineScreen
import com.example.ui.theme.TempoTheme
import com.example.ui.viewmodel.TempoViewModel
import kotlinx.coroutines.launch

enum class TempoTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val isExternalAction: Boolean = false,
) {
    NEW("new", R.string.nav_new, Icons.Rounded.AddTask, Icons.Outlined.AddTask),
    CALENDAR("calendar", R.string.nav_calendar, Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth, isExternalAction = true),
    TASKS("tasks", R.string.nav_tasks, Icons.Rounded.TaskAlt, Icons.Outlined.TaskAlt, isExternalAction = true),
    SETTINGS("settings", R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: TempoViewModel = viewModel()
            val prefs by vm.preferences.collectAsStateWithLifecycle()
            val darkTheme = when (prefs.themeMode) {
                ThemeModePref.SYSTEM -> isSystemInDarkTheme()
                ThemeModePref.LIGHT -> false
                ThemeModePref.DARK -> true
            }
            val view = LocalView.current
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
            TempoTheme(darkTheme = darkTheme) {
                TempoApp(viewModel = vm)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TempoApp(viewModel: TempoViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by rememberSaveable { mutableStateOf(TempoTab.NEW) }

    val inputText by viewModel.inputText.collectAsStateWithLifecycle()
    val livePreview by viewModel.livePreview.collectAsStateWithLifecycle()
    val isRefiningPreview by viewModel.isRefiningPreview.collectAsStateWithLifecycle()
    val activeDraft by viewModel.activeDraft.collectAsStateWithLifecycle()
    val isParsing by viewModel.isParsing.collectAsStateWithLifecycle()
    val aiCoreStatus by viewModel.aiCoreStatus.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val recentPhrases by viewModel.recentPhrases.collectAsStateWithLifecycle()
    val showTasksMissingDialog by viewModel.showTasksMissingDialog.collectAsStateWithLifecycle()

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val activity = context as? Activity ?: return@rememberLauncherForActivityResult
        viewModel.onGoogleConsentResult(activity, result.resultCode, result.data)
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { notice ->
            snackbarHostState.showSnackbar(
                message = notice.message,
                duration = SnackbarDuration.Short,
            )
        }
    }

    LaunchedEffect(Unit) {
        viewModel.authConsentEvents.collect { intentSender ->
            runCatching {
                consentLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            }
        }
    }

    BackHandler(enabled = currentTab != TempoTab.NEW) {
        currentTab = TempoTab.NEW
    }

    fun onNavSelect(tab: TempoTab) {
        when (tab) {
            TempoTab.CALENDAR -> viewModel.openCalendarApp(context)
            TempoTab.TASKS -> viewModel.openTasksApp(context)
            TempoTab.NEW, TempoTab.SETTINGS -> currentTab = tab
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp
        val imeVisible = WindowInsets.isImeVisible
        val hideBottomBarForIme = imeVisible && preferences.bottomLayoutEnabled && currentTab == TempoTab.NEW
        val baseInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime)

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = baseInsets,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail && !hideBottomBarForIme) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                    ) {
                        TempoTab.entries.forEach { tab ->
                            val selected = !tab.isExternalAction && currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { onNavSelect(tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("nav_${tab.route}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        TempoTab.entries.forEach { tab ->
                            val selected = !tab.isExternalAction && currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { onNavSelect(tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("rail_${tab.route}"),
                            )
                        }
                    }
                }

                Crossfade(
                    targetState = currentTab,
                    label = "tabTransition",
                    modifier = Modifier.weight(1f),
                ) { tab ->
                    when (tab) {
                        TempoTab.NEW, TempoTab.CALENDAR, TempoTab.TASKS -> CaptureScreen(
                            inputText = inputText,
                            livePreview = livePreview,
                            isRefiningPreview = isRefiningPreview,
                            activeDraft = activeDraft,
                            isParsing = isParsing,
                            preferences = preferences,
                            recentPhrases = recentPhrases,
                            onInputChanged = viewModel::onInputChanged,
                            onClearInput = viewModel::clearInput,
                            onQuickExample = viewModel::applyQuickExample,
                            onEditClick = viewModel::editCurrentInput,
                            onQuickScheduleClick = { viewModel.quickScheduleLivePreview(context) },
                            onUpdateDraft = viewModel::updateDraft,
                            onDismissDraft = viewModel::dismissDraft,
                            onCommitDraft = { dest -> viewModel.commitDraft(context, dest) },
                            onOpenSettingsTab = { currentTab = TempoTab.SETTINGS },
                            onShowMessage = { msg ->
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            },
                        )

                        TempoTab.SETTINGS -> EngineScreen(
                            aiCoreStatus = aiCoreStatus,
                            preferences = preferences,
                            onRefreshStatus = viewModel::refreshAiCoreStatus,
                            onDownloadNano = viewModel::downloadGeminiNano,
                            onGoogleTasksEnabledChange = viewModel::setGoogleTasksEnabled,
                            onDefaultDurationChange = viewModel::setDefaultDuration,
                            onAnchorHourChange = viewModel::setTimeAnchorHours,
                            onEngineModeChange = viewModel::setEngineMode,
                            onDevModeChange = viewModel::setDevModeEnabled,
                            onSimulateActionsChange = viewModel::setSimulateActionsEnabled,
                            onBottomLayoutChange = viewModel::setBottomLayoutEnabled,
                            onThemeModeChange = viewModel::setThemeMode,
                            onExperimentalDatedTasksChange = viewModel::setExperimentalDatedTasksEnabled,
                            onGoogleAccountApisChange = viewModel::setGoogleAccountApisEnabled,
                            onConnectGoogleAccount = { viewModel.connectGoogleAccount(context) },
                            onDisconnectGoogleAccount = viewModel::disconnectGoogleAccount,
                        )
                    }
                }
            }
        }

        if (showTasksMissingDialog) {
            AlertDialog(
                onDismissRequest = viewModel::dismissTasksMissingDialog,
                title = { Text(stringResource(R.string.tasks_missing_title)) },
                text = { Text(stringResource(R.string.tasks_missing_body)) },
                confirmButton = {
                    TextButton(
                        onClick = { viewModel.switchToCalendarDefaultFromPrompt(context) },
                        modifier = Modifier.testTag("tasks_missing_use_calendar_button"),
                    ) {
                        Text(stringResource(R.string.tasks_missing_use_calendar))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { viewModel.openTasksWebFromPrompt(context) },
                        modifier = Modifier.testTag("tasks_missing_open_web_button"),
                    ) {
                        Text(stringResource(R.string.tasks_missing_open_web))
                    }
                },
            )
        }
    }
}
