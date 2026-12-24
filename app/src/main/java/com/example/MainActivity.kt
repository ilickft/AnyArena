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
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.system.ArenaSfx
import com.example.system.VideoApps
import com.example.system.AlwaysOnService
import com.example.ui.screens.LauncherMode
import androidx.compose.runtime.saveable.rememberSaveable
import com.example.ui.components.arenaTapSound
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
        ArenaSfx.init(this)
        enableEdgeToEdge()
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        hideSystemBars()
        if (savedInstanceState == null && intent?.getStringExtra("open_profile_pkg").isNullOrBlank()) {
            viewModel.onAppLaunched()
        }
        handleIncomingProfileIntent(intent)
        setContent {
            AnyArenaAppRoot(viewModel = viewModel)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            com.example.ui.components.AppIconCache.trimCache()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** Immersive launcher: status bar and navigation bar stay hidden (swipe from an edge reveals them briefly). */
    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onMainActivityResumed()
    }

    override fun onPause() {
        viewModel.onMainActivityPaused()
        super.onPause()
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
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val rootScreen by viewModel.rootScreen.collectAsStateWithLifecycle()
    val settingsSubPage by viewModel.settingsSubPage.collectAsStateWithLifecycle()
    val games by viewModel.visibleGames.collectAsStateWithLifecycle()
    val allGames by viewModel.allGames.collectAsStateWithLifecycle()
    val allProfiles by viewModel.allProfiles.collectAsStateWithLifecycle()
    val installedCandidates by viewModel.installedApps.collectAsStateWithLifecycle()
    val focusedIndex by viewModel.focusedGameIndex.collectAsStateWithLifecycle()
    val shizukuState by viewModel.shizukuState.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val bootstrapSteps by viewModel.bootstrapSteps.collectAsStateWithLifecycle()
    val bootVerificationStatusText by viewModel.bootVerificationStatusText.collectAsStateWithLifecycle()
    val capabilities by viewModel.capabilities.collectAsStateWithLifecycle()
    val metrics by viewModel.metrics.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val activeSessionPkg by viewModel.safetyNet.activeSessionPackage.collectAsStateWithLifecycle()
    val activeProfileSheetPkg by viewModel.activeProfileSheetPkg.collectAsStateWithLifecycle()
    val showAddGamesDialog by viewModel.showAddGamesDialog.collectAsStateWithLifecycle()
    val showToolsDialog by viewModel.showToolsDialog.collectAsStateWithLifecycle()
    val stopwatchSeconds by viewModel.stopwatchSeconds.collectAsStateWithLifecycle()
    val stopwatchRunning by viewModel.stopwatchRunning.collectAsStateWithLifecycle()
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

    val appContext = LocalContext.current
    androidx.compose.runtime.SideEffect { com.example.ui.theme.ArenaUiScale.factor = settings.uiScale.factor }
    var launcherMode by rememberSaveable { mutableStateOf(LauncherMode.GAME) }
    var showVideoAppsDialog by remember { mutableStateOf(false) }
    val packagesVersion by com.example.system.InstalledPackages.version.collectAsStateWithLifecycle()
    val videoApps = remember(settings.videoAppsCsv, installedCandidates, packagesVersion) {
        VideoApps.resolveItems(appContext, settings.videoAppsCsv)
    }
    // Premium frosted look: blur whatever is behind the AnyArena window (user preference, Android 12+).
    val activityWindow = (appContext as? android.app.Activity)?.window
    val windowBlurActive = settings.blurEverywhere &&
        settings.blurLevel != com.example.ui.theme.ArenaBlurLevel.OFF &&
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
    LaunchedEffect(windowBlurActive, settings.blurLevel) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            val radiusPx = if (windowBlurActive) {
                (settings.blurLevel.radiusDp * 3f * appContext.resources.displayMetrics.density).toInt()
            } else {
                0
            }
            runCatching { activityWindow?.setBackgroundBlurRadius(radiusPx) }
        }
    }
    LaunchedEffect(settings.alwaysOnSidebarEnabled, rootScreen) {
        if (rootScreen == ArenaRootScreen.INTRO_ANIMATION) return@LaunchedEffect
        if (settings.alwaysOnSidebarEnabled) {
            AlwaysOnService.start(appContext)
        } else {
            AlwaysOnService.stop(appContext)
        }
    }
    LaunchedEffect(settings.soundEffectsEnabled, rootScreen) {
        // Skip while the intro plays: settings may still hold defaults before DataStore has loaded.
        if (rootScreen != ArenaRootScreen.INTRO_ANIMATION) {
            ArenaSfx.setEnabled(appContext, settings.soundEffectsEnabled)
        }
    }

    val focusedGame = games.getOrNull(focusedIndex.coerceIn(0, (games.size - 1).coerceAtLeast(0)))
    val ambientAccent = focusedGame?.let {
        ArenaPaletteSeeds.SeedOptions[it.paletteIndex.coerceIn(0, ArenaPaletteSeeds.SeedOptions.lastIndex)]
    } ?: ArenaPaletteSeeds.CyanSeed

    ArenaThemeProvider(
        themeMode = settings.themeMode,
        accentSource = settings.accentSource,
        customSeedIndex = settings.customSeedIndex,
        ambientAccent = ambientAccent,
        blurLevel = settings.blurLevel,
        tintStrength = settings.tintStrength,
        cornerStep = settings.cornerStep,
        motionSpeed = settings.motionSpeed,
        translucentBackground = windowBlurActive
    ) {
        Box(modifier = Modifier.fillMaxSize().arenaTapSound()) {
            AnimatedContent(
                targetState = rootScreen,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val iconOrigin = TransformOrigin(0.96f, 0.1f) // the settings icon in the launcher header
                    val spec = spring<Float>(dampingRatio = 0.82f, stiffness = 360f)
                    when {
                        targetState == ArenaRootScreen.SETTINGS ->
                            (fadeIn(tween(240)) + scaleIn(initialScale = 0.78f, transformOrigin = iconOrigin, animationSpec = spec)) togetherWith
                                (fadeOut(tween(180)) + scaleOut(targetScale = 1.08f, transformOrigin = iconOrigin, animationSpec = spec))
                        initialState == ArenaRootScreen.SETTINGS ->
                            (fadeIn(tween(220)) + scaleIn(initialScale = 1.08f, transformOrigin = iconOrigin, animationSpec = spec)) togetherWith
                                (fadeOut(tween(180)) + scaleOut(targetScale = 0.78f, transformOrigin = iconOrigin, animationSpec = spec))
                        else -> fadeIn(tween(240)) togetherWith fadeOut(tween(240))
                    }
                },
                label = "root_screen"
            ) { screen ->
            when (screen) {
                ArenaRootScreen.INTRO_ANIMATION -> {
                    ColdStartIntroScreen(
                        launchAnimationEnabled = settings.launchAnimationEnabled,
                        reduceMotion = ArenaTheme.motion.reduceMotion,
                        soundEnabled = ArenaSfx.isEnabled,
                        verificationStatusText = bootVerificationStatusText,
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
                        onFocusedIndexChange = {
                            if (it != focusedIndex) ArenaSfx.focus()
                            viewModel.setFocusedGameIndex(it)
                        },
                        settings = settings,
                        metrics = metrics,
                        snapshot = snapshot,
                        activeSessionPkg = activeSessionPkg,
                        capabilities = capabilities,
                        getEffectiveProfile = { pkg -> viewModel.resolveEffectiveProfile(pkg, allProfiles) },
                        activeProfileSheetPkg = activeProfileSheetPkg,
                        onOpenProfileSheet = { viewModel.openProfileSheet(it) },
                        onSaveProfile = { viewModel.saveProfile(it) },
                        onPickCustomCover = { pkg, uri -> viewModel.updateGameCustomCover(pkg, uri) },
                        onPlayGame = {
                            ArenaSfx.launch()
                            viewModel.launchGameWithProfile(it)
                        },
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
                        onOpenSettings = { viewModel.openSettings() },
                        launcherMode = launcherMode,
                        onLauncherModeChange = {
                            if (it != launcherMode) ArenaSfx.panelOpen()
                            launcherMode = it
                        },
                        videoApps = videoApps,
                        onOpenVideoApp = { app ->
                            ArenaSfx.launch()
                            VideoApps.launch(appContext, app.packageName)
                        },
                        onRemoveVideoApp = { app ->
                            viewModel.viewModelScopeLaunchSettings {
                                it.copy(videoAppsCsv = VideoApps.toggled(appContext, it.videoAppsCsv, app.packageName, false))
                            }
                        },
                        showVideoAppsDialog = showVideoAppsDialog,
                        onShowVideoAppsDialog = { showVideoAppsDialog = it },
                        hiddenStatsMask = settings.homeStatsHiddenMask,
                        onToggleStat = { bit ->
                            ArenaSfx.tap()
                            viewModel.viewModelScopeLaunchSettings { it.copy(homeStatsHiddenMask = it.homeStatsHiddenMask xor bit) }
                        },
                        onToggleVideoApp = { app, include ->
                            viewModel.viewModelScopeLaunchSettings {
                                it.copy(videoAppsCsv = VideoApps.toggled(appContext, it.videoAppsCsv, app.packageName, include))
                            }
                        }
                    )
                }

                ArenaRootScreen.SETTINGS -> {
                    val globalProf = viewModel.resolveEffectiveProfile("__GLOBAL__", allProfiles)
                    ArenaSettingsScreen(
                        currentSubPage = settingsSubPage,
                        onSelectSubPage = { viewModel.openSettings(it) },
                        onNavigateBack = { viewModel.navigateBackFromSettings() },
                        settings = settings,
                        onUpdateSettings = { transform -> viewModel.viewModelScopeLaunchSettings(transform) },
                        globalProfile = globalProf,
                        onSaveGlobalProfile = { viewModel.saveProfile(it.copy(packageName = "__GLOBAL__", useGlobalDefaults = false)) },
                        onResetAllGamesToGlobal = { viewModel.resetAllGamesToGlobalDefaults() },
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
            }

            // Note: InGameEdgeSidebarOverlay and DraggableLiveHudOverlay (Stats Overlay) are NEVER composed
            // inside MainActivity. They live exclusively as real TYPE_APPLICATION_OVERLAY windows owned by
            // InGameOverlayWindowController / ArenaService and are shown ONLY in-game when enabled.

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
