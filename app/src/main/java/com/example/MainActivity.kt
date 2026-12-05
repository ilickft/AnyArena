package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.ArenaRootScreen
import com.example.ui.ArenaViewModel
import com.example.ui.components.GlassPanel
import com.example.ui.overlay.CustomFloatingWindowChrome
import com.example.ui.overlay.DraggableLiveHudOverlay
import com.example.ui.overlay.FloatingNotesAndStopwatchOverlays
import com.example.ui.screens.ArenaHomeScreen
import com.example.ui.screens.ArenaSettingsScreen
import com.example.ui.screens.ColdStartIntroScreen
import com.example.ui.screens.PermissionBootstrapLoadingScreen
import com.example.ui.screens.PermissionsPageScreen
import com.example.ui.theme.ArenaPaletteSeeds
import com.example.ui.theme.ArenaTheme
import com.example.ui.theme.ArenaThemeProvider

class MainActivity : ComponentActivity() {

    private val viewModel: ArenaViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingProfileIntent(intent)
        setContent {
            AnyArenaAppRoot(viewModel = viewModel)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingProfileIntent(intent)
    }

    private fun handleIncomingProfileIntent(intent: Intent?) {
        val profilePkg = intent?.getStringExtra("open_profile_pkg")
        if (!profilePkg.isNullOrBlank()) {
            viewModel.openProfileSheet(profilePkg)
        }
    }
}

@Composable
fun AnyArenaAppRoot(viewModel: ArenaViewModel) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val rootScreen by viewModel.rootScreen.collectAsStateWithLifecycle()
    val settingsSubPage by viewModel.settingsSubPage.collectAsStateWithLifecycle()
    val games by viewModel.visibleGames.collectAsStateWithLifecycle()
    val allGames by viewModel.allGames.collectAsStateWithLifecycle()
    val installedCandidates by viewModel.installedApps.collectAsStateWithLifecycle()
    val focusedIndex by viewModel.focusedGameIndex.collectAsStateWithLifecycle()
    val shizukuState by viewModel.shizukuState.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val bootstrapSteps by viewModel.bootstrapSteps.collectAsStateWithLifecycle()
    val capabilities by viewModel.capabilities.collectAsStateWithLifecycle()
    val metrics by viewModel.metrics.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val activeSessionPkg by viewModel.safetyNet.activeSessionPackage.collectAsStateWithLifecycle()
    val activeProfileSheetPkg by viewModel.activeProfileSheetPkg.collectAsStateWithLifecycle()
    val showAddGamesDialog by viewModel.showAddGamesDialog.collectAsStateWithLifecycle()
    val showToolsDialog by viewModel.showToolsDialog.collectAsStateWithLifecycle()
    val hudVisible by viewModel.hudOverlayVisible.collectAsStateWithLifecycle()
    val notesVisible by viewModel.notesOverlayVisible.collectAsStateWithLifecycle()
    val stopwatchVisible by viewModel.stopwatchOverlayVisible.collectAsStateWithLifecycle()
    val stopwatchSeconds by viewModel.stopwatchSeconds.collectAsStateWithLifecycle()
    val stopwatchRunning by viewModel.stopwatchRunning.collectAsStateWithLifecycle()
    val openWindows by viewModel.openWindows.collectAsStateWithLifecycle()
    val freeformEnabled by viewModel.freeformEnabled.collectAsStateWithLifecycle()
    val recentSessions by viewModel.recentSessions.collectAsStateWithLifecycle()
    val noteText by viewModel.currentNoteText.collectAsStateWithLifecycle()
    val lastMemoryReport by viewModel.lastMemoryReport.collectAsStateWithLifecycle()
    val toastBanner by viewModel.toastBanner.collectAsStateWithLifecycle()
    val backupJson by viewModel.backupJsonString.collectAsStateWithLifecycle()

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissionsAndCapabilities()
    }

    ArenaThemeProvider(
        themeMode = settings.themeMode,
        accentSource = settings.accentSource,
        customSeedIndex = settings.customSeedIndex,
        ambientAccent = ArenaPaletteSeeds.CyanSeed,
        blurLevel = settings.blurLevel,
        tintStrength = settings.tintStrength,
        cornerStep = settings.cornerStep,
        motionSpeed = settings.motionSpeed
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when (rootScreen) {
                ArenaRootScreen.INTRO_ANIMATION -> {
                    ColdStartIntroScreen(
                        launchAnimationEnabled = settings.launchAnimationEnabled,
                        reduceMotion = ArenaTheme.motion.reduceMotion,
                        onFinished = { viewModel.onIntroAnimationComplete() }
                    )
                }

                ArenaRootScreen.PERMISSION_BOOTSTRAP_LOADING -> {
                    PermissionBootstrapLoadingScreen(steps = bootstrapSteps)
                }

                ArenaRootScreen.PERMISSIONS_PAGE -> {
                    PermissionsPageScreen(
                        shizukuState = shizukuState,
                        permissions = permissions,
                        onRequestRuntimeNotification = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onAutoGrantWithShizuku = { viewModel.triggerAutoGrantFromPermissionsPage() },
                        onRefresh = { viewModel.refreshPermissionsAndCapabilities() },
                        onContinueToHome = { viewModel.completePermissionsPageAndGoHome() }
                    )
                }

                ArenaRootScreen.HOME -> {
                    ArenaHomeScreen(
                        games = games,
                        allGamesUnfiltered = allGames,
                        installedCandidates = installedCandidates,
                        focusedIndex = focusedIndex,
                        onFocusedIndexChange = { viewModel.setFocusedGameIndex(it) },
                        settings = settings,
                        metrics = metrics,
                        snapshot = snapshot,
                        activeSessionPkg = activeSessionPkg,
                        capabilities = capabilities,
                        getEffectiveProfile = { viewModel.getEffectiveProfileFor(it) },
                        activeProfileSheetPkg = activeProfileSheetPkg,
                        onOpenProfileSheet = { viewModel.openProfileSheet(it) },
                        onSaveProfile = { viewModel.saveProfile(it) },
                        onPickCustomCover = { pkg, uri -> viewModel.updateGameCustomCover(pkg, uri) },
                        onPlayGame = { viewModel.launchGameWithProfile(it) },
                        onRestoreNow = { viewModel.restoreDisplayAndSystemNow() },
                        onChangeViewMode = { mode ->
                            viewModel.viewModelScopeLaunchSettings { it.copy(viewMode = mode) }
                        },
                        onChangeSortOrder = { order ->
                            viewModel.viewModelScopeLaunchSettings { it.copy(sortOrder = order) }
                        },
                        onOpenAddGamesDialog = { viewModel.setShowAddGamesDialog(it) },
                        showAddGamesDialog = showAddGamesDialog,
                        onToggleAppInArena = { app, inc -> viewModel.toggleAppInArena(app, inc) },
                        onOpenFloatingWindow = { pkg, title, openNewInstance ->
                            viewModel.openAppInFloatingWindow(pkg, title, openNewInstance)
                        },
                        onTogglePinnedWindowApp = { pkg, title -> viewModel.togglePinnedWindowApp(pkg, title) },
                        onSetupFreeform = { viewModel.enableFreeformViaShizuku() },
                        freeformEnabled = freeformEnabled,
                        onOpenToolsDialog = { viewModel.setShowToolsDialog(it) },
                        showToolsDialog = showToolsDialog,
                        recentSessions = recentSessions,
                        noteText = noteText,
                        onNoteTextChange = { viewModel.updateNoteContent(it) },
                        stopwatchSeconds = stopwatchSeconds,
                        stopwatchRunning = stopwatchRunning,
                        onToggleStopwatch = { viewModel.toggleStopwatchStartPause() },
                        onResetStopwatch = { viewModel.resetStopwatch() },
                        lastMemoryReport = lastMemoryReport,
                        onRunMemoryBoost = { viewModel.runMemoryBoostNow() },
                        onRunLatencyProbe = { viewModel.runLatencyProbeNow(it) },
                        onOpenSettings = { viewModel.openSettings() }
                    )
                }

                ArenaRootScreen.SETTINGS -> {
                    val globalProf = viewModel.getEffectiveProfileFor("__GLOBAL__")
                    ArenaSettingsScreen(
                        currentSubPage = settingsSubPage,
                        onSelectSubPage = { viewModel.openSettings(it) },
                        onNavigateBack = { viewModel.navigateBackFromSettings() },
                        settings = settings,
                        onUpdateSettings = { transform -> viewModel.viewModelScopeLaunchSettings(transform) },
                        globalProfile = globalProf,
                        onSaveGlobalProfile = { viewModel.saveProfile(it.copy(packageName = "__GLOBAL__", useGlobalDefaults = false)) },
                        shizukuState = shizukuState,
                        capabilities = capabilities,
                        snapshot = snapshot,
                        onReprobeCapabilities = { viewModel.refreshPermissionsAndCapabilities() },
                        onOpenPermissionsBootstrap = { viewModel.openPermissionsPage() },
                        onRestoreNow = { viewModel.restoreDisplayAndSystemNow() },
                        onSetupFreeform = { viewModel.enableFreeformViaShizuku() },
                        backupJson = backupJson,
                        onExportJson = { viewModel.exportProfilesAsJson() },
                        onImportJson = { viewModel.importProfilesFromJson(it) }
                    )
                }
            }

            // Auxiliary Overlay Layer (Floating Window Chrome, Draggable HUD, Notes & Stopwatch)
            // Note per Addendum 6.1: InGameEdgeSidebarOverlay is NEVER composed in MainActivity;
            // it lives exclusively as a real TYPE_APPLICATION_OVERLAY window owned by OverlayController/ArenaService.
            if (rootScreen == ArenaRootScreen.HOME || rootScreen == ArenaRootScreen.SETTINGS) {
                openWindows.forEach { win ->
                    CustomFloatingWindowChrome(
                        window = win,
                        onMoveResize = { l, t, w, h -> viewModel.moveResizeFloatingWindow(win.packageName, l, t, w, h) },
                        onSnapPreset = { preset -> viewModel.snapFloatingWindow(win.packageName, preset) },
                        onToggleMinimize = { viewModel.windows.toggleMinimize(win.packageName) },
                        onOpacityChange = { viewModel.windows.updateWindowOpacity(win.packageName, it) },
                        onTogglePin = { viewModel.windows.togglePinOnTop(win.packageName) },
                        onLaunchRealApp = {
                            runCatching {
                                val intent = context.packageManager.getLaunchIntentForPackage(win.packageName)?.apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                if (intent != null) context.startActivity(intent)
                            }
                        },
                        onClose = { viewModel.windows.closeWindow(win.packageName) }
                    )
                }

                if (hudVisible) {
                    DraggableLiveHudOverlay(
                        metrics = metrics,
                        compactLine = settings.hudCompactLine,
                        opacity = settings.hudOpacity,
                        onSwitchLayout = {
                            viewModel.viewModelScopeLaunchSettings { it.copy(hudCompactLine = !it.hudCompactLine) }
                        },
                        onClose = { viewModel.setHudVisible(false) }
                    )
                }

                FloatingNotesAndStopwatchOverlays(
                    showNotes = notesVisible,
                    noteText = noteText,
                    onNoteTextChange = { viewModel.updateNoteContent(it) },
                    onCloseNotes = { viewModel.setNotesVisible(false) },
                    showStopwatch = stopwatchVisible,
                    elapsedSeconds = stopwatchSeconds,
                    isRunning = stopwatchRunning,
                    onToggleStartPause = { viewModel.toggleStopwatchStartPause() },
                    onResetStopwatch = { viewModel.resetStopwatch() },
                    onCloseStopwatch = { viewModel.setStopwatchVisible(false) }
                )
            }

            // 400ms "Game mode on" / Restore confirmation glass banner
            AnimatedVisibility(
                visible = toastBanner != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = ArenaTheme.dimens.lg)
            ) {
                GlassPanel(
                    shape = ArenaTheme.shapes.pillShape
                ) {
                    Text(
                        text = toastBanner ?: "",
                        style = MaterialTheme.typography.labelMedium,
                        color = ArenaTheme.colors.textPrimary,
                        modifier = Modifier.padding(
                            horizontal = ArenaTheme.dimens.lg,
                            vertical = ArenaTheme.dimens.sm
                        )
                    )
                }
            }
        }
    }
}

private fun ArenaViewModel.viewModelScopeLaunchSettings(
    transform: (com.example.data.ArenaAppSettings) -> com.example.data.ArenaAppSettings
) {
    updateAppSettings(transform)
}
