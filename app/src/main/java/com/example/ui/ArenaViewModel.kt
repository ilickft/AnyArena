package com.example.ui

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ArenaAppSettings
import com.example.data.GameEntity
import com.example.data.GameNoteEntity
import com.example.data.LibrarySortOrder
import com.example.data.ProfileEntity
import com.example.data.SessionEntity
import com.example.data.SystemRestoreSnapshot
import com.example.system.ArenaRuntimeGraph
import com.example.system.BootstrapProgressStep
import com.example.system.FeatureCapability
import com.example.system.FeatureKey
import com.example.system.FloatingWindowSession
import com.example.system.LiveHardwareMetrics
import com.example.system.MemoryBoostReport
import com.example.system.PermissionItemStatus
import com.example.system.ShizukuConnectionState
import com.example.system.SnapPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class ArenaRootScreen {
    INTRO_ANIMATION,
    PERMISSION_BOOTSTRAP_LOADING,
    PERMISSIONS_PAGE,
    HOME,
    SETTINGS
}

enum class SettingsSubPage {
    ROOT,
    APPEARANCE,
    LIBRARY,
    PERFORMANCE_DISPLAY,
    SIDEBAR,
    FLOATING_WINDOWS,
    HUD,
    FOCUS,
    CAPTURE,
    PRIVILEGED_ACCESS,
    ADVANCED,
    SAFETY_RESTORE,
    BACKUP,
    ABOUT_LICENCES
}

data class InstalledAppCandidate(
    val packageName: String,
    val title: String,
    val isGameCategory: Boolean
)

class ArenaViewModel(application: Application) : AndroidViewModel(application) {

    private val graph = ArenaRuntimeGraph.get(application)
    private val dao = graph.database.dao()
    val preferences = graph.preferences
    val backend = graph.backend
    val bootstrap = graph.bootstrap
    val sampler = graph.sampler
    val safetyNet = graph.safetyNet
    val windows = graph.windows
    val capture = graph.capture

    val settings: StateFlow<ArenaAppSettings> = preferences.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ArenaAppSettings()
    )

    val snapshot: StateFlow<SystemRestoreSnapshot> = preferences.snapshotFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        SystemRestoreSnapshot()
    )

    val shizukuState: StateFlow<ShizukuConnectionState> = backend.state
    val permissions: StateFlow<List<PermissionItemStatus>> = bootstrap.permissions
    val bootstrapSteps: StateFlow<List<BootstrapProgressStep>> = bootstrap.bootstrapSteps
    val bootVerificationStatusText: StateFlow<String> = bootstrap.bootVerificationStatusText
    val capabilities: StateFlow<Map<FeatureKey, FeatureCapability>> = bootstrap.capabilities
    val metrics: StateFlow<LiveHardwareMetrics> = sampler.metrics
    val openWindows: StateFlow<List<FloatingWindowSession>> = windows.openWindows
    val freeformEnabled: StateFlow<Boolean> = windows.freeformEnabled

    private val _rootScreen = MutableStateFlow(ArenaRootScreen.INTRO_ANIMATION)
    val rootScreen: StateFlow<ArenaRootScreen> = _rootScreen.asStateFlow()

    private val _settingsSubPage = MutableStateFlow(SettingsSubPage.ROOT)
    val settingsSubPage: StateFlow<SettingsSubPage> = _settingsSubPage.asStateFlow()

    private val _focusedGameIndex = MutableStateFlow(0)
    val focusedGameIndex: StateFlow<Int> = _focusedGameIndex.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppCandidate>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppCandidate>> = _installedApps.asStateFlow()

    private val _activeProfileSheetPkg = MutableStateFlow<String?>(null)
    val activeProfileSheetPkg: StateFlow<String?> = _activeProfileSheetPkg.asStateFlow()

    private val _showAddGamesDialog = MutableStateFlow(false)
    val showAddGamesDialog: StateFlow<Boolean> = _showAddGamesDialog.asStateFlow()

    private val _showToolsDialog = MutableStateFlow(false)
    val showToolsDialog: StateFlow<Boolean> = _showToolsDialog.asStateFlow()

    private val _hudOverlayVisible = MutableStateFlow(false)
    val hudOverlayVisible: StateFlow<Boolean> = _hudOverlayVisible.asStateFlow()

    private val _notesOverlayVisible = MutableStateFlow(false)
    val notesOverlayVisible: StateFlow<Boolean> = _notesOverlayVisible.asStateFlow()

    private val _stopwatchOverlayVisible = MutableStateFlow(false)
    val stopwatchOverlayVisible: StateFlow<Boolean> = _stopwatchOverlayVisible.asStateFlow()

    private val _stopwatchSeconds = MutableStateFlow(0L)
    val stopwatchSeconds: StateFlow<Long> = _stopwatchSeconds.asStateFlow()

    private val _stopwatchRunning = MutableStateFlow(false)
    val stopwatchRunning: StateFlow<Boolean> = _stopwatchRunning.asStateFlow()

    private val _toastBanner = MutableStateFlow<String?>(null)
    val toastBanner: StateFlow<String?> = _toastBanner.asStateFlow()

    private val _lastMemoryReport = MutableStateFlow<MemoryBoostReport?>(null)
    val lastMemoryReport: StateFlow<MemoryBoostReport?> = _lastMemoryReport.asStateFlow()

    private val _backupJsonString = MutableStateFlow("")
    val backupJsonString: StateFlow<String> = _backupJsonString.asStateFlow()

    private var stopwatchJob: Job? = null
    private var bootVerificationJob: Job? = null
    private var foregroundTelemetryJob: Job? = null

    val visibleGames: StateFlow<List<GameEntity>> = combine(
        dao.observeVisibleGames(),
        settings,
        com.example.system.InstalledPackages.version
    ) { all, cfg, _ ->
        // Uninstalled apps never show (their settings are kept in case they are reinstalled).
        val list = all.filter { com.example.system.InstalledPackages.isInstalled(getApplication(), it.packageName) }
        when (cfg.sortOrder) {
            LibrarySortOrder.RECENT -> list.sortedByDescending { it.lastPlayedMs }
            LibrarySortOrder.PLAYTIME -> list.sortedByDescending { it.totalPlaytimeMinutes }
            LibrarySortOrder.AZ -> list.sortedBy { it.title.lowercase() }
            LibrarySortOrder.MANUAL -> list.sortedBy { it.manualOrder }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allGames: StateFlow<List<GameEntity>> = combine(
        dao.observeAllGames(),
        com.example.system.InstalledPackages.version
    ) { all, _ -> all.filter { com.example.system.InstalledPackages.isInstalled(getApplication(), it.packageName) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allProfiles: StateFlow<Map<String, ProfileEntity>> = dao.observeAllProfiles()
        .combine(settings) { list, _ -> list.associateBy { it.packageName } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val recentSessions: StateFlow<List<SessionEntity>> = dao.observeRecentSessions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _currentNoteText = MutableStateFlow("")
    val currentNoteText: StateFlow<String> = _currentNoteText.asStateFlow()

    init {
        viewModelScope.launch {
            com.example.system.InstalledPackages.version.collect {
                // Drop uninstalled apps from the cached app picker list.
                _installedApps.value = _installedApps.value.filter {
                    com.example.system.InstalledPackages.isInstalled(getApplication(), it.packageName)
                }
            }
        }
        graph.overlayController.ensureObservingSession()
        // Immediately start background permission verification during boot animation
        startBootPermissionVerification()
        viewModelScope.launch(Dispatchers.IO) {
            ensureGlobalProfileExists()
            safetyNet.resetStaleDisplayOverridesOnStartup()
            scanInstalledPackages()
            dao.observeNote("__GLOBAL__").collect { entity ->
                _currentNoteText.value = entity?.content ?: ""
            }
        }
    }

    override fun onCleared() {
        foregroundTelemetryJob?.cancel()
        sampler.stopFpsCounter()
        super.onCleared()
    }

    /**
     * Called on every fresh launch of MainActivity (`savedInstanceState == null`) so the boot animation
     * plays while all permissions are verified in the background, then routes to Permissions Page
     * if any permission is not granted.
     */
    fun onAppLaunched() {
        _rootScreen.value = ArenaRootScreen.INTRO_ANIMATION
        startBootPermissionVerification()
    }

    private fun startBootPermissionVerification() {
        if (bootVerificationJob?.isActive == true) return
        bootVerificationJob = viewModelScope.launch(Dispatchers.IO) {
            bootstrap.verifyAllPermissionsDuringBoot()
        }
    }

    fun onMainActivityResumed() {
        // Catches uninstalls that happened while the broadcast could not be delivered.
        com.example.system.InstalledPackages.refresh()
        safetyNet.setAnyArenaInForeground(true)
        syncForegroundTelemetryLoop()
    }

    fun onMainActivityPaused() {
        safetyNet.setAnyArenaInForeground(false)
        foregroundTelemetryJob?.cancel()
        foregroundTelemetryJob = null
    }

    private fun syncForegroundTelemetryLoop() {
        val shouldSample = safetyNet.isAnyArenaInForeground.value &&
            (_rootScreen.value == ArenaRootScreen.HOME)
        if (shouldSample) {
            if (foregroundTelemetryJob?.isActive != true) {
                foregroundTelemetryJob = viewModelScope.launch(Dispatchers.IO) {
                    while (isActive && safetyNet.isAnyArenaInForeground.value && _rootScreen.value == ArenaRootScreen.HOME) {
                        val cfg = settings.value
                        val mask = com.example.system.HomeStat.enabledMask(cfg.homeStatsHiddenMask)
                        if (mask == 0) {
                            // Every stat is hidden: nothing is polled, just wait for the user to show one again.
                            delay(1_000L)
                        } else {
                            sampler.sampleOnce(mask)
                            delay(cfg.hudSampleIntervalSec.coerceIn(1, 2) * 1000L)
                        }
                    }
                }
            }
        } else {
            foregroundTelemetryJob?.cancel()
            foregroundTelemetryJob = null
        }
    }

    private suspend fun ensureGlobalProfileExists() {
        val existing = dao.getProfile("__GLOBAL__")
        if (existing == null) {
            dao.upsertProfile(
                ProfileEntity(
                    packageName = "__GLOBAL__",
                    useGlobalDefaults = false,
                    resolutionPreset = "OFF",
                    hudEnabled = false
                )
            )
        }
    }

    /**
     * Scans installed launchable packages on the device, auto-populating CATEGORY_GAME apps
     * and seeding launchable system apps if no games are installed on a fresh device/emulator.
     */
    fun scanInstalledPackages() {
        viewModelScope.launch(Dispatchers.IO) {
            val pm = getApplication<Application>().packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = pm.queryIntentActivities(mainIntent, 0)
            val candidates = mutableListOf<InstalledAppCandidate>()
            val detectedGames = mutableListOf<GameEntity>()
            var orderIdx = 0

            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == getApplication<Application>().packageName) continue
                val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: continue
                val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                val isGame = (appInfo.category == ApplicationInfo.CATEGORY_GAME) ||
                    ((appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0) ||
                    pkg.contains("game", ignoreCase = true) ||
                    pkg.contains("arena", ignoreCase = true)

                candidates.add(InstalledAppCandidate(pkg, label, isGame))
                if (isGame) {
                    detectedGames.add(
                        GameEntity(
                            packageName = pkg,
                            title = label,
                            isUserAdded = false,
                            paletteIndex = orderIdx % 6,
                            manualOrder = orderIdx++
                        )
                    )
                }
            }

            _installedApps.value = candidates.distinctBy { it.packageName }.sortedBy { it.title.lowercase() }

            if (detectedGames.isNotEmpty()) {
                dao.insertGamesIgnore(detectedGames)
            }
        }
    }

    /**
     * Startup PermissionBootstrap router:
     * Waits for the background permission verification that ran during the boot animation,
     * then checks if any permission is NOT granted:
     * - If all permissions are granted -> go directly to Home.
     * - If any permission is NOT granted -> show the Permissions Page listing the ungranted permission(s).
     */
    fun onIntroAnimationComplete() {
        viewModelScope.launch {
            bootVerificationJob?.join()
            backend.refreshState()

            if (backend.state.value == ShizukuConnectionState.RUNNING_PERMISSION_NEEDED) {
                backend.requestPermission(1001)
                delay(400L)
                if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
                    withContext(Dispatchers.IO) {
                        bootstrap.verifyAllPermissionsDuringBoot()
                    }
                }
            }

            if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
                // Shizuku is active: verification and re-grant of any missing permissions ran during boot -> no warning after loading
                _rootScreen.value = ArenaRootScreen.HOME
            } else {
                val missingPermissions = withContext(Dispatchers.IO) {
                    bootstrap.getMissingPermissions()
                }
                _rootScreen.value = if (missingPermissions.isEmpty()) {
                    ArenaRootScreen.HOME
                } else {
                    ArenaRootScreen.PERMISSIONS_PAGE
                }
            }
            syncForegroundTelemetryLoop()
        }
    }

    fun triggerAutoGrantFromPermissionsPage() {
        viewModelScope.launch {
            backend.refreshState()
            if (backend.state.value == ShizukuConnectionState.RUNNING_PERMISSION_NEEDED) {
                backend.requestPermission(1001)
                return@launch
            }
            if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
                _rootScreen.value = ArenaRootScreen.PERMISSION_BOOTSTRAP_LOADING
                val ok = withContext(Dispatchers.IO) {
                    bootstrap.runAutoGrantWithShizuku()
                }
                val stillMissing = bootstrap.getMissingPermissions()
                _rootScreen.value = if (ok && stillMissing.isEmpty()) {
                    ArenaRootScreen.HOME
                } else {
                    ArenaRootScreen.PERMISSIONS_PAGE
                }
                syncForegroundTelemetryLoop()
            } else {
                showBanner("Start Shizuku via Wireless Debugging first")
            }
        }
    }

    fun refreshPermissionsAndCapabilities() {
        viewModelScope.launch(Dispatchers.IO) {
            backend.refreshState()
            bootstrap.checkAllPermissionsNow()
            bootstrap.probeDeviceCapabilities()
        }
    }

    fun completePermissionsPageAndGoHome() {
        viewModelScope.launch {
            preferences.updateSettings { it.copy(permissionOnboardingCompleted = true) }
            _rootScreen.value = ArenaRootScreen.HOME
            syncForegroundTelemetryLoop()
        }
    }

    fun openPermissionsPage() {
        refreshPermissionsAndCapabilities()
        _rootScreen.value = ArenaRootScreen.PERMISSIONS_PAGE
        syncForegroundTelemetryLoop()
    }

    fun openSettings(subPage: SettingsSubPage = SettingsSubPage.ROOT) {
        _settingsSubPage.value = subPage
        _rootScreen.value = ArenaRootScreen.SETTINGS
        syncForegroundTelemetryLoop()
    }

    fun navigateBackFromSettings() {
        if (_settingsSubPage.value != SettingsSubPage.ROOT) {
            _settingsSubPage.value = SettingsSubPage.ROOT
        } else {
            _rootScreen.value = ArenaRootScreen.HOME
            syncForegroundTelemetryLoop()
        }
    }

    fun setFocusedGameIndex(index: Int) {
        _focusedGameIndex.value = index.coerceAtLeast(0)
    }

    fun setShowAddGamesDialog(show: Boolean) {
        if (show) scanInstalledPackages()
        _showAddGamesDialog.value = show
    }

    fun setShowToolsDialog(show: Boolean) {
        _showToolsDialog.value = show
    }

    fun toggleAppInArena(candidate: InstalledAppCandidate, include: Boolean) {
        viewModelScope.launch {
            val existing = dao.getGame(candidate.packageName)
            if (include) {
                val entry = existing?.copy(isHidden = false, isUserAdded = true)
                    ?: GameEntity(
                        packageName = candidate.packageName,
                        title = candidate.title,
                        isUserAdded = true,
                        isHidden = false,
                        paletteIndex = (candidate.packageName.hashCode() and 0x7FFFFFFF) % 6
                    )
                dao.upsertGame(entry)
            } else if (existing != null) {
                dao.upsertGame(existing.copy(isHidden = true))
            }
        }
    }

    fun togglePinnedWindowApp(packageName: String, title: String) {
        viewModelScope.launch {
            val existing = dao.getGame(packageName)
            if (existing != null) {
                dao.upsertGame(existing.copy(isPinnedWindow = !existing.isPinnedWindow))
            } else {
                dao.upsertGame(
                    GameEntity(
                        packageName = packageName,
                        title = title,
                        isHidden = true,
                        isPinnedWindow = true
                    )
                )
            }
        }
    }

    fun updateGameCustomCover(packageName: String, uriStr: String?) {
        viewModelScope.launch {
            val game = dao.getGame(packageName) ?: return@launch
            dao.upsertGame(game.copy(customCoverUri = uriStr))
            showBanner(if (uriStr != null) "16:10 custom cover saved" else "Reverted to generated cover")
        }
    }

    fun openProfileSheet(packageName: String?) {
        _activeProfileSheetPkg.value = packageName
    }

    fun resolveEffectiveProfile(
        packageName: String,
        profilesMap: Map<String, ProfileEntity> = allProfiles.value
    ): ProfileEntity {
        val global = profilesMap["__GLOBAL__"] ?: ProfileEntity(
            packageName = "__GLOBAL__",
            useGlobalDefaults = false,
            resolutionPreset = "OFF",
            hudEnabled = false
        )
        if (packageName == "__GLOBAL__") {
            return global
        }
        val specific = profilesMap[packageName]
        return when {
            // No explicit choice yet: per-app profile (copy of the global values) unless the user picked Global.
            specific == null -> global.copy(packageName = packageName, useGlobalDefaults = settings.value.defaultProfileGlobal)
            specific.useGlobalDefaults -> global.copy(packageName = packageName, useGlobalDefaults = true)
            else -> specific
        }
    }

    fun getEffectiveProfileFor(packageName: String): ProfileEntity {
        return resolveEffectiveProfile(packageName, allProfiles.value)
    }

    private suspend fun getEffectiveProfileImmediate(packageName: String): ProfileEntity {
        val global = dao.getProfile("__GLOBAL__") ?: ProfileEntity(
            packageName = "__GLOBAL__",
            useGlobalDefaults = false,
            resolutionPreset = "OFF",
            hudEnabled = false
        )
        if (packageName == "__GLOBAL__") return global
        val specific = dao.getProfile(packageName)
        return if (specific == null && !settings.value.defaultProfileGlobal) {
            global.copy(packageName = packageName, useGlobalDefaults = false)
        } else if (specific == null || specific.useGlobalDefaults) {
            global.copy(packageName = packageName, useGlobalDefaults = true)
        } else {
            specific
        }
    }

    fun saveProfile(profile: ProfileEntity) {
        viewModelScope.launch {
            if (profile.packageName == "__GLOBAL__") {
                dao.upsertProfile(profile.copy(packageName = "__GLOBAL__", useGlobalDefaults = false))
            } else if (profile.useGlobalDefaults) {
                // When an app is in Global mode (default for all apps), saving edits updates the Global profile
                // so all apps using Global defaults stay in sync!
                dao.upsertProfile(profile.copy(packageName = "__GLOBAL__", useGlobalDefaults = false))
                dao.upsertProfile(profile.copy(useGlobalDefaults = true))
            } else {
                dao.upsertProfile(profile)
            }

            // If a game session is currently active, immediately re-apply the updated effective profile
            val activePkg = safetyNet.activeSessionPackage.value
            if (activePkg != null) {
                val eff = getEffectiveProfileImmediate(activePkg)
                val gameTitle = dao.getGame(activePkg)?.title ?: activePkg
                graph.overlayController.setHudVisible(eff.hudEnabled)
                safetyNet.startSessionAndApplyProfile(activePkg, gameTitle, eff)
            } else if (profile.resolutionPreset == "OFF") {
                safetyNet.resetStaleDisplayOverridesOnStartup()
            }

            val label = if (profile.packageName == "__GLOBAL__" || profile.useGlobalDefaults) {
                "Global Defaults (applied to all apps using Global)"
            } else {
                profile.packageName
            }
            showBanner("Profile saved for $label")
        }
    }

    fun resetAllGamesToGlobalDefaults() {
        viewModelScope.launch {
            dao.resetAllGameProfilesToGlobal()
            val activePkg = safetyNet.activeSessionPackage.value
            if (activePkg != null) {
                val eff = getEffectiveProfileImmediate(activePkg)
                val gameTitle = dao.getGame(activePkg)?.title ?: activePkg
                graph.overlayController.setHudVisible(eff.hudEnabled)
                safetyNet.startSessionAndApplyProfile(activePkg, gameTitle, eff)
            }
            showBanner("All apps are now using Global Defaults")
        }
    }

    /**
     * Play button on focused game (Part 1.4 & 1.5):
     * Applies the game's profile (Global by default, with Native resolution & HUD off by default),
     * shows the 400ms "Game mode on" confirmation, and launches or brings game to front.
     */
    fun launchGameWithProfile(game: GameEntity) {
        viewModelScope.launch {
            val effectiveProfile = getEffectiveProfileImmediate(game.packageName)
            graph.overlayController.ensureObservingSession()
            graph.overlayController.setHudVisible(effectiveProfile.hudEnabled)
            _hudOverlayVisible.value = effectiveProfile.hudEnabled
            val launchGame = {
                runCatching {
                    val pm = getApplication<Application>().packageManager
                    val launchIntent = pm.getLaunchIntentForPackage(game.packageName)?.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    }
                    if (launchIntent != null) {
                        getApplication<Application>().startActivity(launchIntent)
                    }
                }
            }
            if (effectiveProfile.resolutionPreset == "OFF") {
                // Native resolution: nothing has to change before the game starts, so launch it right away and
                // apply the rest of the profile while it loads.
                launchGame()
                safetyNet.startSessionAndApplyProfile(game.packageName, game.title, effectiveProfile)
            } else {
                // A resolution change must land before the game's first frame, otherwise it would relayout.
                safetyNet.startSessionAndApplyProfile(game.packageName, game.title, effectiveProfile)
                launchGame()
            }
            dao.upsertGame(game.copy(lastPlayedMs = System.currentTimeMillis()))
            showBanner("Game mode on • ${effectiveProfile.summaryTags().take(2).joinToString(" • ")}")
        }
    }

    fun restoreDisplayAndSystemNow() {
        viewModelScope.launch {
            graph.overlayController.hideAndDestroyOverlays()
            safetyNet.restoreAllNow("Manual Restore Now button")
            if (settings.value.closeWindowsOnSessionEnd) {
                windows.closeAllWindows()
            }
            showBanner("Display & system settings restored to original snapshot")
        }
    }

    fun setHudVisible(visible: Boolean) {
        _hudOverlayVisible.value = visible
        graph.overlayController.setHudVisible(visible)
    }

    fun setNotesVisible(visible: Boolean) {
        _notesOverlayVisible.value = visible
    }

    fun updateNoteContent(text: String) {
        _currentNoteText.value = text
        viewModelScope.launch {
            dao.upsertNote(GameNoteEntity(packageName = "__GLOBAL__", content = text))
        }
    }

    fun setStopwatchVisible(visible: Boolean) {
        _stopwatchOverlayVisible.value = visible
    }

    fun toggleStopwatchStartPause() {
        val next = !_stopwatchRunning.value
        _stopwatchRunning.value = next
        if (next) {
            if (stopwatchJob?.isActive != true) {
                stopwatchJob = viewModelScope.launch {
                    while (isActive && _stopwatchRunning.value) {
                        delay(1000L)
                        if (_stopwatchRunning.value) {
                            _stopwatchSeconds.value += 1L
                        }
                    }
                }
            }
        }
    }

    fun resetStopwatch() {
        _stopwatchRunning.value = false
        _stopwatchSeconds.value = 0L
    }

    fun runMemoryBoostNow() {
        viewModelScope.launch {
            val report = safetyNet.freeMemoryWithWhitelist(settings.value.protectedPackagesCsv)
            _lastMemoryReport.value = report
            val delta = (report.afterAvailMb - report.beforeAvailMb).coerceAtLeast(0)
            showBanner("RAM Boost complete: ${report.beforeAvailMb} MB -> ${report.afterAvailMb} MB (+$delta MB)")
        }
    }

    fun runLatencyProbeNow(endpoint: String) {
        viewModelScope.launch {
            preferences.updateSettings { it.copy(latencyEndpoint = endpoint) }
            val ms = sampler.probeLatencyEndpoint(endpoint)
            if (ms != null) {
                showBanner("Latency to $endpoint: ${ms} ms")
            } else {
                showBanner("Probe to $endpoint timed out or unreachable")
            }
        }
    }

    fun takeShellScreenshot() {
        viewModelScope.launch {
            val msg = capture.takeScreenshot(settings.value.captureFolderUri)
            showBanner(msg)
        }
    }

    fun toggleShellRecording() {
        viewModelScope.launch {
            val msg = capture.toggleScreenRecord(settings.value.captureFolderUri)
            showBanner(msg)
        }
    }

    fun enableFreeformViaShizuku() {
        viewModelScope.launch {
            val msg = windows.setupFreeformSupport()
            showBanner(msg)
        }
    }

    fun openAppInFloatingWindow(packageName: String, title: String, openNewWindow: Boolean = false) {
        viewModelScope.launch {
            val activePkg = safetyNet.activeSessionPackage.value
            val activeProf = if (activePkg != null) getEffectiveProfileFor(activePkg) else getEffectiveProfileFor("__GLOBAL__")
            val cfg = settings.value
            val msg = windows.launchFloatingApp(
                packageName = packageName,
                title = title,
                maxWindows = cfg.maxFloatingWindows,
                openNewWindow = openNewWindow,
                allowFloatingForCurrentGame = activeProf.allowFloatingWindows,
                reduceMotion = cfg.motionSpeed == com.example.ui.theme.ArenaMotionSpeed.OFF,
                preferredMode = cfg.floatingWindowMode,
                defaultPresetName = cfg.defaultWindowPresetName,
                useTaskbarTrampolineHack = cfg.taskbarFreeformHackEnabled
            )
            showBanner(msg)
        }
    }

    fun moveResizeFloatingWindow(pkg: String, l: Int, t: Int, w: Int, h: Int) {
        viewModelScope.launch {
            windows.updateWindowBounds(pkg, l, t, w, h)
        }
    }

    fun snapFloatingWindow(pkg: String, preset: SnapPreset) {
        viewModelScope.launch {
            windows.applySnapPreset(pkg, preset)
        }
    }

    fun exportProfilesAsJson() {
        viewModelScope.launch(Dispatchers.IO) {
            val profiles = allProfiles.value.values
            val arr = JSONArray()
            for (p in profiles) {
                val obj = JSONObject().apply {
                    put("packageName", p.packageName)
                    put("useGlobalDefaults", p.useGlobalDefaults)
                    put("resolutionPreset", p.resolutionPreset)
                    put("gameMode", p.gameMode)
                    put("downscaleFactor", p.downscaleFactor.toDouble())
                    put("fpsCap", p.fpsCap)
                    put("refreshRateLockHz", p.refreshRateLockHz)
                    put("dndEnabled", p.dndEnabled)
                    put("suppressHeadsUp", p.suppressHeadsUp)
                    put("rotationLockLandscape", p.rotationLockLandscape)
                    put("brightnessLock", p.brightnessLock)
                    put("freeMemoryOnLaunch", p.freeMemoryOnLaunch)
                    put("wifiLowLatencyLock", p.wifiLowLatencyLock)
                    put("allowFloatingWindows", p.allowFloatingWindows)
                    put("centerOverlayEnabled", p.centerOverlayEnabled)
                }
                arr.put(obj)
            }
            val root = JSONObject().apply {
                put("app", "AnyArena")
                put("version", 2)
                put("profiles", arr)
            }
            withContext(Dispatchers.Main) {
                _backupJsonString.value = root.toString(2)
                showBanner("Exported ${profiles.size} profile(s) to JSON")
            }
        }
    }

    fun importProfilesFromJson(jsonText: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val root = JSONObject(jsonText)
                val arr = root.getJSONArray("profiles")
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val entity = ProfileEntity(
                        packageName = obj.getString("packageName"),
                        useGlobalDefaults = obj.optBoolean("useGlobalDefaults", true),
                        resolutionPreset = obj.optString("resolutionPreset", "OFF"),
                        gameMode = obj.optInt("gameMode", 2),
                        downscaleFactor = obj.optDouble("downscaleFactor", 1.0).toFloat(),
                        fpsCap = obj.optInt("fpsCap", 0),
                        refreshRateLockHz = obj.optInt("refreshRateLockHz", 0),
                        dndEnabled = obj.optBoolean("dndEnabled", false),
                        suppressHeadsUp = obj.optBoolean("suppressHeadsUp", false),
                        rotationLockLandscape = obj.optBoolean("rotationLockLandscape", true),
                        brightnessLock = obj.optBoolean("brightnessLock", false),
                        freeMemoryOnLaunch = obj.optBoolean("freeMemoryOnLaunch", true),
                        wifiLowLatencyLock = obj.optBoolean("wifiLowLatencyLock", true),
                        hudEnabled = obj.optBoolean("hudEnabled", false),
                        allowFloatingWindows = obj.optBoolean("allowFloatingWindows", true),
                        centerOverlayEnabled = obj.optBoolean("centerOverlayEnabled", false)
                    )
                    dao.upsertProfile(entity)
                }
                withContext(Dispatchers.Main) {
                    showBanner("Imported ${arr.length()} profile(s) from JSON")
                }
            }.onFailure { e ->
                withContext(Dispatchers.Main) {
                    showBanner("Invalid JSON backup: ${e.message}")
                }
            }
        }
    }

    fun updateAppSettings(transform: (ArenaAppSettings) -> ArenaAppSettings) {
        viewModelScope.launch {
            preferences.updateSettings(transform)
        }
    }

    fun showBanner(message: String) {
        viewModelScope.launch {
            _toastBanner.value = message
            delay(3200L)
            if (_toastBanner.value == message) {
                _toastBanner.value = null
            }
        }
    }
}
