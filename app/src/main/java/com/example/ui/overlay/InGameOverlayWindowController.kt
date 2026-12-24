package com.example.ui.overlay

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.MainActivity
import com.example.data.ArenaAppSettings
import com.example.data.ArenaDatabase
import com.example.data.ArenaPreferences
import com.example.data.FloatingWindowMode
import com.example.data.GameEntity
import com.example.data.GameNoteEntity
import com.example.data.ProfileEntity
import com.example.system.CaptureController
import com.example.system.FloatingWindowController
import com.example.system.FloatingWindowSession
import com.example.system.HardwareMetricsSampler
import com.example.system.PermissionBootstrapAndProbes
import com.example.system.SafetyNetAndSessionEngine
import com.example.ui.InstalledAppCandidate
import com.example.system.ArenaSfx
import com.example.system.DesktopModeDetector
import com.example.ui.theme.ArenaPaletteSeeds
import com.example.ui.theme.ArenaThemeProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Self-contained LifecycleOwner + ViewModelStoreOwner + SavedStateRegistryOwner
 * for real TYPE_APPLICATION_OVERLAY Compose windows owned by ArenaService / OverlayController.
 */
internal class OverlayComposeLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    fun onCreateAndResume() {
        if (lifecycleRegistry.currentState == Lifecycle.State.INITIALIZED) {
            savedStateController.performRestore(null)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        }
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun onDestroy() {
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        store.clear()
    }
}

private class FloatingWindowOverlayHolder(
    val sessionId: String,
    val packageName: String,
    val view: ComposeView,
    val lp: WindowManager.LayoutParams,
    val lifecycleOwner: OverlayComposeLifecycleOwner,
    val sessionFlow: MutableStateFlow<FloatingWindowSession>,
    var leftCornerView: ComposeView? = null,
    var leftCornerLp: WindowManager.LayoutParams? = null,
    var leftCornerLifecycle: OverlayComposeLifecycleOwner? = null,
    var rightCornerView: ComposeView? = null,
    var rightCornerLp: WindowManager.LayoutParams? = null,
    var rightCornerLifecycle: OverlayComposeLifecycleOwner? = null
)

/**
 * Owns the real TYPE_APPLICATION_OVERLAY windows for AnyArena's In-Game Sidebar,
 * Live HUD, Floating Window Overlays (Taskbar Control Pill / Minimized Bubble / Virtual Display Container),
 * Notes, and Stopwatch (Addendum 6 & 7).
 *
 * Key guarantees:
 * 1. NEVER composed inside MainActivity or any AnyArena screen.
 * 2. Exists ONLY while a library game is in the foreground (active session) or a floating window opened
 *    from that game is on top (`safetyNet.isInGameOverlayVisible`).
 * 3. Closed handle is a tiny `FLAG_NOT_FOCUSABLE` edge window (`18.dp x handleHeightDp`) that intercepts
 *    touches ONLY on its own area and never intercepts game input elsewhere.
 * 4. Each open `FloatingWindowSession` gets its own dedicated `TYPE_APPLICATION_OVERLAY` window positioned
 *    directly via `WindowManager.LayoutParams.x` and `y` in real screen pixels so it never clips or draws
 *    an opaque card over the native Freeform window.
 */
class InGameOverlayWindowController(
    private val context: Context,
    private val database: ArenaDatabase,
    private val preferences: ArenaPreferences,
    private val bootstrap: PermissionBootstrapAndProbes,
    private val sampler: HardwareMetricsSampler,
    private val safetyNet: SafetyNetAndSessionEngine,
    private val windows: FloatingWindowController,
    private val capture: CaptureController,
    private val backend: com.example.system.PrivilegedBackend
) {
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var sessionObserverJob: Job? = null
    private var stopwatchJob: Job? = null

    private var handleWindowView: View? = null
    private var handleWindowLp: WindowManager.LayoutParams? = null
    private var panelWindowView: View? = null
    private var panelWindowLp: WindowManager.LayoutParams? = null
    private var panelLifecycleOwner: OverlayComposeLifecycleOwner? = null

    private var hudWindowView: ComposeView? = null
    private var hudWindowLp: WindowManager.LayoutParams? = null
    private var hudLifecycleOwner: OverlayComposeLifecycleOwner? = null

    private var auxOverlayView: ComposeView? = null
    private var auxOverlayLp: WindowManager.LayoutParams? = null
    private var auxLifecycleOwner: OverlayComposeLifecycleOwner? = null

    private val floatingWindowOverlays = mutableMapOf<String, FloatingWindowOverlayHolder>()

    private val _isPanelOpen = MutableStateFlow(false)
    val isPanelOpen: StateFlow<Boolean> = _isPanelOpen.asStateFlow()

    private val _isHandleDragging = MutableStateFlow(false)
    val isHandleDragging: StateFlow<Boolean> = _isHandleDragging.asStateFlow()

    private val _hudVisible = MutableStateFlow(false)
    val hudVisible: StateFlow<Boolean> = _hudVisible.asStateFlow()

    private val _notesVisible = MutableStateFlow(false)
    val notesVisible: StateFlow<Boolean> = _notesVisible.asStateFlow()

    private val _stopwatchVisible = MutableStateFlow(false)
    val stopwatchVisible: StateFlow<Boolean> = _stopwatchVisible.asStateFlow()

    private val _stopwatchSeconds = MutableStateFlow(0L)
    val stopwatchSeconds: StateFlow<Long> = _stopwatchSeconds.asStateFlow()

    private val _stopwatchRunning = MutableStateFlow(false)
    val stopwatchRunning: StateFlow<Boolean> = _stopwatchRunning.asStateFlow()

    private val _currentSettings = MutableStateFlow(ArenaAppSettings())
    private val _activeProfile = MutableStateFlow(ProfileEntity(packageName = "__GLOBAL__", useGlobalDefaults = false))
    private val _activeGameEntity = MutableStateFlow<GameEntity?>(null)
    private val _pinnedApps = MutableStateFlow<List<GameEntity>>(emptyList())
    private val _helperApps = MutableStateFlow<List<InstalledAppCandidate>>(emptyList())
    private val _noteText = MutableStateFlow("")
    private val _panelStatusBanner = MutableStateFlow<String?>(null)
    private val _sevenDayPlaytimeMinutes = MutableStateFlow(0)
    private var lastObservedSessionPkg: String? = null


    // ---------------------------------------------------------------------------------------------
    // Extra sidebar tools (customisable Tools tab): DND, flashlight, mute, show touches, battery saver
    // ---------------------------------------------------------------------------------------------

    private data class ExtraToolState(
        val dnd: Boolean = false,
        val torch: Boolean = false,
        val muted: Boolean = false,
        val showTouches: Boolean = false,
        val batterySaver: Boolean = false
    )

    private val _extraTools = MutableStateFlow(ExtraToolState())

    private fun refreshExtraTools() {
        ioScope.launch {
            val cr = context.contentResolver
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val power = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
            _extraTools.value = _extraTools.value.copy(
                dnd = runCatching { Settings.Global.getInt(cr, "zen_mode", 0) != 0 }.getOrDefault(false),
                muted = runCatching { audio.isStreamMute(android.media.AudioManager.STREAM_MUSIC) }.getOrDefault(false),
                showTouches = runCatching { Settings.System.getInt(cr, "show_touches", 0) == 1 }.getOrDefault(false),
                batterySaver = runCatching { power.isPowerSaveMode }.getOrDefault(false)
            )
        }
    }

    private fun shellSetting(command: String, needsShizukuText: String) {
        ioScope.launch {
            if (backend.state.value != com.example.system.ShizukuConnectionState.READY_BOUND) {
                showPanelBanner(needsShizukuText)
            } else {
                backend.runShell(command)
                refreshExtraTools()
            }
        }
    }

    private fun toggleTorch() {
        ioScope.launch {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
            val id = runCatching {
                cm.cameraIdList.firstOrNull { cid ->
                    val ch = cm.getCameraCharacteristics(cid)
                    ch.get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                        ch.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING) ==
                        android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
                }
            }.getOrNull()
            if (id == null) {
                showPanelBanner("No flashlight on this device")
            } else {
                val next = !_extraTools.value.torch
                val ok = runCatching { cm.setTorchMode(id, next) }.isSuccess
                if (ok) _extraTools.value = _extraTools.value.copy(torch = next)
            }
        }
    }

    private fun buildSidebarExtras(state: ExtraToolState, brightness: Int): com.example.ui.overlay.SidebarExtras {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val maxVol = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return SidebarExtras(
            dndOn = state.dnd,
            torchOn = state.torch,
            muted = state.muted,
            showTouchesOn = state.showTouches,
            batterySaverOn = state.batterySaver,
            brightness = brightness,
            volume = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / maxVol,
            onToggleDnd = { shellSetting("settings put global zen_mode ${if (state.dnd) 0 else 1}", "Do Not Disturb needs Shizuku") },
            onToggleTorch = { toggleTorch() },
            onToggleMute = {
                runCatching {
                    audio.adjustStreamVolume(
                        android.media.AudioManager.STREAM_MUSIC,
                        android.media.AudioManager.ADJUST_TOGGLE_MUTE,
                        0
                    )
                }
                refreshExtraTools()
            },
            onToggleShowTouches = { shellSetting("settings put system show_touches ${if (state.showTouches) 0 else 1}", "Show touches needs Shizuku") },
            onToggleBatterySaver = { shellSetting("settings put global low_power ${if (state.batterySaver) 0 else 1}", "Battery saver needs Shizuku") },
            onBrightness = { value -> ioScope.launch { safetyNet.setSystemBrightness(value, lockManual = true) } },
            onVolume = { fraction ->
                audio.setStreamVolume(
                    android.media.AudioManager.STREAM_MUSIC,
                    (fraction * maxVol).roundToInt().coerceIn(0, maxVol),
                    0
                )
            },
            onMediaKey = { code ->
                runCatching {
                    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                }
            }
        )
    }

    private suspend fun recordRecentWindowApp(pkg: String) {
        preferences.updateSettings { cfg ->
            val next = (listOf(pkg) + cfg.recentWindowAppsCsv.orEmpty().split(',').filter { it.isNotBlank() && it != pkg })
                .take(4)
                .joinToString(",")
            cfg.copy(recentWindowAppsCsv = next)
        }
    }

    /** Display size / density / rotation changed: keep the handle and floating window chrome in place. */
    fun onDisplayChanged() {
        mainScope.launch {
            updateHandleWindowPositionFromSettings(_currentSettings.value)
            syncFloatingWindowOverlays()
        }
    }

    fun currentLatencyEndpoint(): String = _currentSettings.value.latencyEndpoint

    fun currentHudSampleIntervalSec(): Int = _currentSettings.value.hudSampleIntervalSec

    fun ensureObservingSession() {
        if (sessionObserverJob?.isActive == true) return
        sessionObserverJob = mainScope.launch {
            launch {
                preferences.settingsFlow.collect { cfg ->
                    _currentSettings.value = cfg
                    updateHandleWindowPositionFromSettings(cfg)
                    syncFloatingWindowOverlays()
                }
            }
            launch {
                kotlinx.coroutines.flow.combine(
                    database.dao().observePinnedWindowApps(),
                    com.example.system.InstalledPackages.version
                ) { list, _ -> list.filter { com.example.system.InstalledPackages.isInstalled(context, it.packageName) } }
                    .collect { _pinnedApps.value = it }
            }
            launch {
                com.example.system.InstalledPackages.version.collect {
                    // Drop uninstalled apps from the cached windows-tray list.
                    _helperApps.value = _helperApps.value.filter {
                        com.example.system.InstalledPackages.isInstalled(context, it.packageName)
                    }
                }
            }
            launch {
                database.dao().observeNote("__GLOBAL__").collect { note ->
                    _noteText.value = note?.content ?: ""
                }
            }
            launch {
                database.dao().observeRecentSessions().collect { sessions ->
                    val sevenDaysAgo = System.currentTimeMillis() - 7L * 24L * 3600L * 1000L
                    val activePkg = safetyNet.activeSessionPackage.value
                    _sevenDayPlaytimeMinutes.value = sessions
                        .filter { it.startTimeMs >= sevenDaysAgo && (activePkg == null || it.packageName == activePkg) }
                        .sumOf { it.durationMinutes }
                }
            }
            launch {
                combine(
                    safetyNet.activeSessionPackage,
                    database.dao().observeAllProfiles(),
                    database.dao().observeAllGames()
                ) { activePkg, profiles, games ->
                    Triple(activePkg, profiles, games)
                }.collect { (activePkg, profiles, games) ->
                    if (activePkg != null) {
                        val map = profiles.associateBy { it.packageName }
                        val global = map["__GLOBAL__"] ?: ProfileEntity(packageName = "__GLOBAL__", useGlobalDefaults = false)
                        val specific = map[activePkg]
                        val eff = if (specific == null && !_currentSettings.value.defaultProfileGlobal) {
                            global.copy(packageName = activePkg, useGlobalDefaults = false)
                        } else if (specific == null || specific.useGlobalDefaults) {
                            global.copy(packageName = activePkg, useGlobalDefaults = true)
                        } else {
                            specific
                        }
                        val prevProf = _activeProfile.value
                        _activeProfile.value = eff
                        _activeGameEntity.value = games.firstOrNull { it.packageName == activePkg }

                        if (lastObservedSessionPkg != activePkg || prevProf.hudEnabled != eff.hudEnabled) {
                            lastObservedSessionPkg = activePkg
                            _hudVisible.value = eff.hudEnabled
                        }
                        if (safetyNet.isInGameOverlayVisible.value && Settings.canDrawOverlays(context)) {
                            ensureOverlaysAttachedAndVisible()
                        }
                    } else {
                        lastObservedSessionPkg = null
                        _hudVisible.value = false
                    }
                }
            }
            launch {
                combine(
                    safetyNet.activeSessionPackage,
                    safetyNet.isInGameOverlayVisible
                ) { activePkg, visibleInGame ->
                    activePkg to visibleInGame
                }.collect { (activePkg, visibleInGame) ->
                    if (activePkg == null) {
                        hideAndDestroyOverlays()
                    } else if (visibleInGame && Settings.canDrawOverlays(context)) {
                        ensureOverlaysAttachedAndVisible()
                    } else {
                        setOverlaysTemporarilyHidden()
                    }
                }
            }
            launch {
                _hudVisible.collect {
                    syncHudWindowVisibility()
                }
            }
            launch {
                combine(
                    _notesVisible,
                    _stopwatchVisible
                ) { notes, sw ->
                    notes || sw
                }.collect {
                    syncAuxOverlayVisibility()
                }
            }
            launch {
                windows.openWindows.collect {
                    syncFloatingWindowOverlays()
                }
            }
            launch {
                safetyNet.isAlwaysOnVisible.collect {
                    syncFloatingWindowOverlays()
                }
            }
        }
    }

    private fun scanHelperAppsInBackground() {
        ioScope.launch {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = pm.queryIntentActivities(intent, 0)
            val list = mutableListOf<InstalledAppCandidate>()
            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == context.packageName) continue
                val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: continue
                val isGame = (appInfo.category == ApplicationInfo.CATEGORY_GAME) ||
                    ((appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0)
                val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                list.add(InstalledAppCandidate(pkg, label, isGameCategory = isGame))
            }
            val sorted = list.distinctBy { it.packageName }.sortedBy { it.title.lowercase() }
            _helperApps.value = sorted

            // Seed initial pinned apps if the database has no pinned apps yet so users can immediately see and remove/add them
            if (_pinnedApps.value.isEmpty() && sorted.isNotEmpty()) {
                val initialApps = sorted.filter { !it.isGameCategory }.ifEmpty { sorted }.take(4)
                initialApps.forEachIndexed { idx, app ->
                    val existing = database.dao().getGame(app.packageName)
                    if (existing != null) {
                        if (!existing.isPinnedWindow) {
                            database.dao().upsertGame(existing.copy(isPinnedWindow = true, manualOrder = idx))
                        }
                    } else {
                        database.dao().upsertGame(
                            GameEntity(
                                packageName = app.packageName,
                                title = app.title,
                                isHidden = true,
                                isPinnedWindow = true,
                                manualOrder = idx
                            )
                        )
                    }
                }
            }
        }
    }

    fun setHudVisible(visible: Boolean) {
        _hudVisible.value = visible
        mainScope.launch {
            syncHudWindowVisibility()
        }
    }

    fun setNotesVisible(visible: Boolean) {
        _notesVisible.value = visible
    }

    fun setStopwatchVisible(visible: Boolean) {
        _stopwatchVisible.value = visible
    }

    fun toggleStopwatch() {
        val next = !_stopwatchRunning.value
        _stopwatchRunning.value = next
        if (next && stopwatchJob?.isActive != true) {
            stopwatchJob = mainScope.launch {
                while (isActive && _stopwatchRunning.value) {
                    delay(1000L)
                    if (_stopwatchRunning.value) {
                        _stopwatchSeconds.value += 1L
                    }
                }
            }
        }
    }

    fun resetStopwatch() {
        _stopwatchRunning.value = false
        _stopwatchSeconds.value = 0L
    }

    private fun showPanelBanner(msg: String) {
        mainScope.launch {
            _panelStatusBanner.value = msg
            delay(2800L)
            if (_panelStatusBanner.value == msg) {
                _panelStatusBanner.value = null
            }
        }
    }

    /**
     * Computes real window dimensions & clamped Y pixel offset from a fraction of screen height (Addendum 6.2).
     * Never uses hardcoded `fraction * 260 dp`.
     */
    private fun computeRealWindowGeometry(yFraction: Float, handleHeightPx: Int): Triple<Int, Int, Int> {
        val metrics = windowManager.currentWindowMetrics
        val bounds = metrics.bounds
        val sysInsets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        )
        val density = context.resources.displayMetrics.density * com.example.ui.theme.ArenaUiScale.factor
        val margin16Px = (16f * density).roundToInt()

        val realW = bounds.width().coerceAtLeast(640)
        val realH = bounds.height().coerceAtLeast(360)
        val minY = (sysInsets.top + margin16Px).coerceAtLeast(margin16Px)
        val maxY = (realH - sysInsets.bottom - margin16Px - handleHeightPx).coerceAtLeast(minY + 1)

        val rawY = (yFraction.coerceIn(0f, 1f) * realH).roundToInt()
        val clampedY = rawY.coerceIn(minY, maxY)
        return Triple(realW, realH, clampedY)
    }


    /**
     * Lets an overlay window extend into the display cutout (notch / punch-hole) and ignores system-bar fitting,
     * exactly like the built-in OEM game bars: a left-side handle sits at the true screen edge instead of
     * being pushed away from the camera cutout.
     */
    private fun WindowManager.LayoutParams.ignoreDisplayCutout() {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
    }


    /**
     * Keeps the system back gesture away from an overlay window: swiping in from the screen edge through the
     * sidebar handle or panel must not trigger "back" in the game. Android caps exclusion at 200dp of height
     * per screen edge, so the rect is centred on the window and limited to that height.
     */
    private fun View.excludeFromSystemGestures(stripWidthDp: Int? = null, dockedRight: Boolean = false) {
        val density = resources.displayMetrics.density * com.example.ui.theme.ArenaUiScale.factor
        val apply = {
            if (width > 0 && height > 0) {
                val maxH = (200f * density).roundToInt()
                val h = minOf(height, maxH)
                val top = ((height - h) / 2).coerceAtLeast(0)
                val w = if (stripWidthDp == null) width else minOf(width, (stripWidthDp * density).roundToInt())
                val left = if (dockedRight) width - w else 0
                systemGestureExclusionRects = listOf(android.graphics.Rect(left, top, left + w, top + h))
            }
        }
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> apply() }
        post { apply() }
    }

    private fun ensureOverlaysAttachedAndVisible() {
        if (!Settings.canDrawOverlays(context)) return
        if (safetyNet.activeSessionPackage.value == null) {
            // No game session: the always-on sidebar owns the handle; only floating window chrome is synced here.
            syncFloatingWindowOverlays()
            return
        }
        if (_activeProfile.value.sidebarEnabled) {
            ensureHandleWindowAttached()
            handleWindowView?.visibility = if (_isPanelOpen.value) View.GONE else View.VISIBLE
            if (_isPanelOpen.value) {
                ensurePanelWindowAttached()
                panelWindowView?.visibility = View.VISIBLE
            }
        } else {
            _isPanelOpen.value = false
            removePanelWindow()
            removeHandleWindow()
        }
        syncHudWindowVisibility()
        syncAuxOverlayVisibility()
        syncFloatingWindowOverlays()
    }

    private fun setOverlaysTemporarilyHidden() {
        _isPanelOpen.value = false
        removePanelWindow()
        handleWindowView?.visibility = View.GONE
        removeHudWindow()
        removeAuxOverlay()
        removeAllFloatingWindowOverlays()
    }

    fun hideAndDestroyOverlays() {
        mainScope.launch {
            _isPanelOpen.value = false
            removePanelWindow()
            removeHandleWindow()
            removeHudWindow()
            removeAuxOverlay()
            removeAllFloatingWindowOverlays()
        }
    }

    private fun syncHudWindowVisibility() {
        val visibleInGame = safetyNet.isInGameOverlayVisible.value &&
            safetyNet.activeSessionPackage.value != null &&
            Settings.canDrawOverlays(context)
        if (_hudVisible.value && visibleInGame) {
            ensureHudWindowAttached()
        } else {
            removeHudWindow()
        }
    }

    private fun syncAuxOverlayVisibility() {
        val hasAuxContent = _notesVisible.value || _stopwatchVisible.value
        val visibleInGame = safetyNet.isInGameOverlayVisible.value &&
            safetyNet.activeSessionPackage.value != null &&
            Settings.canDrawOverlays(context)
        if (hasAuxContent && visibleInGame) {
            ensureAuxOverlayAttached()
        } else {
            removeAuxOverlay()
        }
    }

    /**
     * Synchronizes dedicated per-window `TYPE_APPLICATION_OVERLAY` views for each active
     * `FloatingWindowSession`.
     * - When `windowMode == TASKBAR_FREEFORM` and `!showTaskbarControlPill && !isMinimized`,
     *   NO overlay window is attached at all so native Taskbar freeform runs 100% pure.
     * - When `windowMode == TASKBAR_FREEFORM` and `showTaskbarControlPill`, a slim `34.dp`
     *   pill is positioned directly ABOVE `win.boundsTop` (`lp.x = win.boundsLeft`, `lp.y = win.boundsTop - 38.dp`).
     * - When `windowMode == VIRTUAL_DISPLAY`, a movable/resizable container (`lp.width = win.boundsWidth`,
     *   `lp.height = win.boundsHeight`) hosts the live `TextureView` bound to `VirtualDisplay`.
     */
    private fun syncFloatingWindowOverlays() {
        val visibleInGame = (
            (safetyNet.isInGameOverlayVisible.value && safetyNet.activeSessionPackage.value != null) ||
                safetyNet.isAlwaysOnVisible.value
            ) && Settings.canDrawOverlays(context)
        if (!visibleInGame) {
            removeAllFloatingWindowOverlays()
            return
        }

        val cfg = _currentSettings.value
        val showOwnHeader = DesktopModeDetector.shouldShowOwnHeader(context, cfg.ownHeaderMode)
        val activeWins = windows.openWindows.value
        val desiredIds = activeWins.map { it.id }.toSet()

        // Remove any overlay holders no longer needed
        val toRemove = floatingWindowOverlays.keys.filter { it !in desiredIds }
        for (id in toRemove) {
            removeFloatingWindowOverlay(id)
        }

        val density = context.resources.displayMetrics.density * com.example.ui.theme.ArenaUiScale.factor
        val metrics = windowManager.currentWindowMetrics
        val screenW = metrics.bounds.width().coerceAtLeast(640)
        val screenH = metrics.bounds.height().coerceAtLeast(360)
        val topInsetPx = metrics.windowInsets
            .getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            .top
            .coerceAtLeast((8f * density).roundToInt())

        for (win in activeWins) {
            val existing = floatingWindowOverlays[win.id]
            val targetX: Int
            val targetY: Int
            val targetW: Int
            val targetH: Int

            if (win.isMinimized) {
                val bubblePx = (56f * density).roundToInt()
                targetX = win.boundsLeft.coerceIn(0, (screenW - bubblePx).coerceAtLeast(0))
                targetY = win.boundsTop.coerceIn(topInsetPx, (screenH - bubblePx).coerceAtLeast(topInsetPx))
                targetW = WindowManager.LayoutParams.WRAP_CONTENT
                targetH = WindowManager.LayoutParams.WRAP_CONTENT
            } else if (win.windowMode == FloatingWindowMode.TASKBAR_FREEFORM) {
                val pillOffsetPx = (38f * density).roundToInt()
                val pillWidthPx = win.boundsWidth.coerceIn((220f * density).roundToInt(), (440f * density).roundToInt())
                targetX = win.boundsLeft.coerceIn(0, (screenW - pillWidthPx).coerceAtLeast(0))
                targetY = (win.boundsTop - pillOffsetPx).coerceIn(topInsetPx, (screenH - pillOffsetPx).coerceAtLeast(topInsetPx))
                targetW = WindowManager.LayoutParams.WRAP_CONTENT
                targetH = WindowManager.LayoutParams.WRAP_CONTENT
            } else {
                // VIRTUAL_DISPLAY mode: container matches window bounds directly
                targetW = win.boundsWidth.coerceIn((220f * density).roundToInt(), screenW)
                targetH = win.boundsHeight.coerceIn((160f * density).roundToInt(), screenH)
                targetX = win.boundsLeft.coerceIn(0, (screenW - targetW).coerceAtLeast(0))
                targetY = win.boundsTop.coerceIn(topInsetPx, (screenH - targetH).coerceAtLeast(topInsetPx))
            }

            val holder = if (existing != null) {
                existing.sessionFlow.value = win
                val showMainView = win.isMinimized ||
                    win.windowMode == FloatingWindowMode.VIRTUAL_DISPLAY ||
                    (win.windowMode == FloatingWindowMode.TASKBAR_FREEFORM && showOwnHeader)
                existing.view.visibility = if (showMainView) View.VISIBLE else View.GONE

                val lp = existing.lp
                if (lp.x != targetX || lp.y != targetY || lp.width != targetW || lp.height != targetH) {
                    lp.x = targetX
                    lp.y = targetY
                    lp.width = targetW
                    lp.height = targetH
                    runCatching { windowManager.updateViewLayout(existing.view, lp) }
                }
                existing
            } else {
                attachFloatingWindowOverlay(
                    win = win,
                    initialX = targetX,
                    initialY = targetY,
                    initialW = targetW,
                    initialH = targetH,
                    showMainView = win.isMinimized ||
                        win.windowMode == FloatingWindowMode.VIRTUAL_DISPLAY ||
                        (win.windowMode == FloatingWindowMode.TASKBAR_FREEFORM && showOwnHeader)
                )
            }

            if (holder != null) {
                syncTaskbarCornerHandles(
                    holder = holder,
                    win = win,
                    screenW = screenW,
                    screenH = screenH,
                    topInsetPx = topInsetPx,
                    density = density,
                    showOwnHeader = showOwnHeader
                )
            }
        }
    }

    private fun attachFloatingWindowOverlay(
        win: FloatingWindowSession,
        initialX: Int,
        initialY: Int,
        initialW: Int,
        initialH: Int,
        showMainView: Boolean
    ): FloatingWindowOverlayHolder? {
        if (!Settings.canDrawOverlays(context)) return null
        val lifecycleOwner = OverlayComposeLifecycleOwner().also { it.onCreateAndResume() }
        val sessionFlow = MutableStateFlow(win)

        val composeView = ComposeView(context).apply {
            visibility = if (showMainView) View.VISIBLE else View.GONE
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                val cfg by _currentSettings.collectAsState()
                val session by sessionFlow.collectAsState()

                ArenaThemeProvider(
                    themeMode = cfg.themeMode,
                    accentSource = cfg.accentSource,
                    customSeedIndex = cfg.customSeedIndex,
                    ambientAccent = ArenaPaletteSeeds.CyanSeed,
                    blurLevel = cfg.blurLevel,
                    tintStrength = cfg.tintStrength,
                    cornerStep = cfg.cornerStep,
                    motionSpeed = cfg.motionSpeed
                ) {
                    FloatingWindowOverlayHost(
                        window = session,
                        onDragWindowBy = { dxPx, dyPx ->
                            val bounds = windowManager.currentWindowMetrics.bounds
                            val maxW = bounds.width().coerceAtLeast(640)
                            val maxH = bounds.height().coerceAtLeast(360)
                            windows.adjustWindowBounds(sessionFlow.value.packageName) { l, t, w, h ->
                                intArrayOf(
                                    (l + dxPx).coerceIn(0, (maxW - 120).coerceAtLeast(0)),
                                    (t + dyPx).coerceIn(16, (maxH - 80).coerceAtLeast(16)),
                                    w,
                                    h
                                )
                            }
                        },
                        onResizeWindowBy = { dwPx, dhPx ->
                            val bounds = windowManager.currentWindowMetrics.bounds
                            val maxW = (bounds.width() - 32).coerceAtLeast(320)
                            val maxH = (bounds.height() - 48).coerceAtLeast(240)
                            windows.adjustWindowBounds(sessionFlow.value.packageName) { l, t, w, h ->
                                intArrayOf(l, t, (w + dwPx).coerceIn(240, maxW), (h + dhPx).coerceIn(190, maxH))
                            }
                        },
                        onSnapPreset = { preset ->
                            val curr = sessionFlow.value
                            ioScope.launch {
                                windows.applySnapPreset(curr.packageName, preset)
                            }
                        },
                        onSwitchMode = { targetMode ->
                            val curr = sessionFlow.value
                            ioScope.launch {
                                windows.switchWindowMode(
                                    packageName = curr.packageName,
                                    targetMode = targetMode
                                )
                            }
                        },
                        onToggleMinimize = {
                            windows.toggleMinimize(sessionFlow.value.packageName)
                        },
                        onOpacityChange = { op ->
                            windows.updateWindowOpacity(sessionFlow.value.packageName, op)
                        },
                        onFocusRealApp = {
                            val curr = sessionFlow.value
                            ioScope.launch {
                                windows.launchFloatingApp(
                                    packageName = curr.packageName,
                                    title = curr.title,
                                    maxWindows = _currentSettings.value.maxFloatingWindows,
                                    openNewWindow = false,
                                    preferredMode = curr.windowMode,
                                    defaultPresetName = _currentSettings.value.defaultWindowPresetName,
                                    useTaskbarTrampolineHack = _currentSettings.value.taskbarFreeformHackEnabled
                                )
                            }
                        },
                        onClose = {
                            val closedPkg = sessionFlow.value.packageName
                            val activeGamePkg = safetyNet.activeSessionPackage.value
                            // Notify safetyNet first so closing any window NEVER hides the in-game sidebar
                            safetyNet.notifyFloatingWindowClosed(closedPkg)
                            windows.closeWindow(closedPkg, activeGamePkg)
                            ensureOverlaysAttachedAndVisible()
                        },
                        onAttachVirtualDisplaySurface = { surface, w, h ->
                            val curr = sessionFlow.value
                            windows.attachVirtualDisplaySurface(
                                sessionId = curr.id,
                                packageName = curr.packageName,
                                componentShortName = curr.componentShortName,
                                surface = surface,
                                widthPx = w,
                                heightPx = h
                            )
                        },
                        onResizeVirtualDisplaySurface = { w, h ->
                            windows.resizeVirtualDisplaySurface(sessionFlow.value.id, w, h)
                        },
                        onDetachVirtualDisplaySurface = {
                            windows.detachVirtualDisplaySurface(sessionFlow.value.id)
                        },
                        onForwardVirtualDisplayTouch = { ev, x, y, downTime ->
                            windows.forwardTouchToVirtualDisplay(sessionFlow.value.id, ev, x, y, downTime)
                        },
                        onSendVirtualDisplayKey = { keyCode ->
                            windows.sendKeyToVirtualDisplay(sessionFlow.value.id, keyCode)
                        },
                        onRelaunchVirtualDisplay = {
                            windows.relaunchOnVirtualDisplay(sessionFlow.value.id)
                        }
                    )
                }
            }
        }

        val lp = WindowManager.LayoutParams(
            initialW,
            initialH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
            title = "AnyArenaFloatingWin_${win.packageName}"
            ignoreDisplayCutout()
        }

        return runCatching {
            windowManager.addView(composeView, lp)
            val holder = FloatingWindowOverlayHolder(
                sessionId = win.id,
                packageName = win.packageName,
                view = composeView,
                lp = lp,
                lifecycleOwner = lifecycleOwner,
                sessionFlow = sessionFlow
            )
            floatingWindowOverlays[win.id] = holder
            holder
        }.getOrNull()
    }

    /**
     * Attaches or updates the bottom-left and bottom-right curved corner bracket resize handles
     * for Taskbar Freeform (`TASKBAR_FREEFORM`) windows so the user can drag either bottom corner
     * to resize the window live while keeping 100% of the app's interior touch-passthrough.
     */
    private fun syncTaskbarCornerHandles(
        holder: FloatingWindowOverlayHolder,
        win: FloatingWindowSession,
        screenW: Int,
        screenH: Int,
        topInsetPx: Int,
        density: Float,
        showOwnHeader: Boolean
    ) {
        // With Android's own desktop header the system already provides move / resize, so no extra corner handles.
        val shouldShowCorners = showOwnHeader && !win.isMinimized && win.windowMode == FloatingWindowMode.TASKBAR_FREEFORM
        if (!shouldShowCorners) {
            removeTaskbarCornerHandles(holder)
            return
        }

        val cornerSizePx = (32f * density).roundToInt()
        val overhangPx = (3f * density).roundToInt()
        val leftX = (win.boundsLeft - overhangPx).coerceIn(0, (screenW - cornerSizePx).coerceAtLeast(0))
        val cornerY = (win.boundsTop + win.boundsHeight - cornerSizePx + overhangPx)
            .coerceIn(topInsetPx, (screenH - cornerSizePx).coerceAtLeast(topInsetPx))
        val rightX = (win.boundsLeft + win.boundsWidth - cornerSizePx + overhangPx)
            .coerceIn(0, (screenW - cornerSizePx).coerceAtLeast(0))

        // 1. Bottom-Left Corner Resize Handle
        val existingLeft = holder.leftCornerView
        val existingLeftLp = holder.leftCornerLp
        if (existingLeft != null && existingLeftLp != null) {
            if (existingLeftLp.x != leftX || existingLeftLp.y != cornerY) {
                existingLeftLp.x = leftX
                existingLeftLp.y = cornerY
                runCatching { windowManager.updateViewLayout(existingLeft, existingLeftLp) }
            }
        } else {
            val leftOwner = OverlayComposeLifecycleOwner().also { it.onCreateAndResume() }
            val leftCompose = ComposeView(context).apply {
                setViewTreeLifecycleOwner(leftOwner)
                setViewTreeViewModelStoreOwner(leftOwner)
                setViewTreeSavedStateRegistryOwner(leftOwner)
                setContent {
                    val cfg by _currentSettings.collectAsState()
                    val session by holder.sessionFlow.collectAsState()
                    ArenaThemeProvider(
                        themeMode = cfg.themeMode,
                        accentSource = cfg.accentSource,
                        customSeedIndex = cfg.customSeedIndex,
                        ambientAccent = ArenaPaletteSeeds.CyanSeed,
                        blurLevel = cfg.blurLevel,
                        tintStrength = cfg.tintStrength,
                        cornerStep = cfg.cornerStep,
                        motionSpeed = cfg.motionSpeed
                    ) {
                        TaskbarCornerResizeHandle(
                            isRightCorner = false,
                            packageName = session.packageName,
                            onResizeDragBy = { dxPx, dyPx ->
                                val bounds = windowManager.currentWindowMetrics.bounds
                                val maxW = (bounds.width() - 32).coerceAtLeast(320)
                                val maxH = (bounds.height() - 48).coerceAtLeast(240)
                                val minW = (240f * density).roundToInt().coerceAtMost(maxW)
                                val minH = (190f * density).roundToInt().coerceAtMost(maxH)
                                windows.adjustWindowBounds(holder.sessionFlow.value.packageName) { l, t, w, h ->
                                    val rightEdge = l + w
                                    val newLeft = (l + dxPx).coerceIn(0, (rightEdge - minW).coerceAtLeast(0))
                                    val newW = (rightEdge - newLeft).coerceIn(minW, maxW)
                                    val newH = (h + dyPx).coerceIn(minH, maxH)
                                    intArrayOf(newLeft, t, newW, newH)
                                }
                            }
                        )
                    }
                }
            }
            val leftLp = WindowManager.LayoutParams(
                cornerSizePx,
                cornerSizePx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = leftX
                y = cornerY
                title = "AnyArenaCornerL_${win.packageName}"
                ignoreDisplayCutout()
            }
            runCatching {
                windowManager.addView(leftCompose, leftLp)
                holder.leftCornerView = leftCompose
                holder.leftCornerLp = leftLp
                holder.leftCornerLifecycle = leftOwner
            }
        }

        // 2. Bottom-Right Corner Resize Handle
        val existingRight = holder.rightCornerView
        val existingRightLp = holder.rightCornerLp
        if (existingRight != null && existingRightLp != null) {
            if (existingRightLp.x != rightX || existingRightLp.y != cornerY) {
                existingRightLp.x = rightX
                existingRightLp.y = cornerY
                runCatching { windowManager.updateViewLayout(existingRight, existingRightLp) }
            }
        } else {
            val rightOwner = OverlayComposeLifecycleOwner().also { it.onCreateAndResume() }
            val rightCompose = ComposeView(context).apply {
                setViewTreeLifecycleOwner(rightOwner)
                setViewTreeViewModelStoreOwner(rightOwner)
                setViewTreeSavedStateRegistryOwner(rightOwner)
                setContent {
                    val cfg by _currentSettings.collectAsState()
                    val session by holder.sessionFlow.collectAsState()
                    ArenaThemeProvider(
                        themeMode = cfg.themeMode,
                        accentSource = cfg.accentSource,
                        customSeedIndex = cfg.customSeedIndex,
                        ambientAccent = ArenaPaletteSeeds.CyanSeed,
                        blurLevel = cfg.blurLevel,
                        tintStrength = cfg.tintStrength,
                        cornerStep = cfg.cornerStep,
                        motionSpeed = cfg.motionSpeed
                    ) {
                        TaskbarCornerResizeHandle(
                            isRightCorner = true,
                            packageName = session.packageName,
                            onResizeDragBy = { dxPx, dyPx ->
                                val bounds = windowManager.currentWindowMetrics.bounds
                                val maxW = (bounds.width() - 32).coerceAtLeast(320)
                                val maxH = (bounds.height() - 48).coerceAtLeast(240)
                                val minW = (240f * density).roundToInt().coerceAtMost(maxW)
                                val minH = (190f * density).roundToInt().coerceAtMost(maxH)
                                windows.adjustWindowBounds(holder.sessionFlow.value.packageName) { l, t, w, h ->
                                    intArrayOf(l, t, (w + dxPx).coerceIn(minW, maxW), (h + dyPx).coerceIn(minH, maxH))
                                }
                            }
                        )
                    }
                }
            }
            val rightLp = WindowManager.LayoutParams(
                cornerSizePx,
                cornerSizePx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = rightX
                y = cornerY
                title = "AnyArenaCornerR_${win.packageName}"
                ignoreDisplayCutout()
            }
            runCatching {
                windowManager.addView(rightCompose, rightLp)
                holder.rightCornerView = rightCompose
                holder.rightCornerLp = rightLp
                holder.rightCornerLifecycle = rightOwner
            }
        }
    }

    private fun removeTaskbarCornerHandles(holder: FloatingWindowOverlayHolder) {
        holder.leftCornerView?.let { v ->
            runCatching { windowManager.removeViewImmediate(v) }
        }
        holder.leftCornerLifecycle?.onDestroy()
        holder.leftCornerView = null
        holder.leftCornerLp = null
        holder.leftCornerLifecycle = null

        holder.rightCornerView?.let { v ->
            runCatching { windowManager.removeViewImmediate(v) }
        }
        holder.rightCornerLifecycle?.onDestroy()
        holder.rightCornerView = null
        holder.rightCornerLp = null
        holder.rightCornerLifecycle = null
    }

    private fun removeFloatingWindowOverlay(sessionId: String) {
        val holder = floatingWindowOverlays.remove(sessionId) ?: return
        removeTaskbarCornerHandles(holder)
        runCatching { windowManager.removeViewImmediate(holder.view) }
        holder.lifecycleOwner.onDestroy()
    }

    private fun removeAllFloatingWindowOverlays() {
        val ids = floatingWindowOverlays.keys.toList()
        for (id in ids) {
            removeFloatingWindowOverlay(id)
        }
    }

    /**
     * Attaches the thin, touch-isolated Edge Handle overlay window (`TYPE_APPLICATION_OVERLAY`).
     * - Intercepts touches ONLY on its own `18.dp x handleHeightDp` rect.
     * - Plain tap does nothing.
     * - Inward horizontal swipe opens the fixed-size Game Assistant panel.
     * - 400ms long-press enters move mode (haptic tick, 1.1x scale lift, free X & Y follow, spring snap
     *   to nearest screen edge on release, saving side and Y fraction of real window height).
     */
    private fun ensureHandleWindowAttached() {
        if (handleWindowView != null) return
        val cfg = _currentSettings.value
        val density = context.resources.displayMetrics.density * com.example.ui.theme.ArenaUiScale.factor
        val handleTouchW = (18f * density).roundToInt()
        val handleBarW = (5f * density).roundToInt()
        val handleH = (cfg.sidebarHandleHeightDp * density).roundToInt().coerceAtLeast((48f * density).roundToInt())

        val (realW, realH, clampedY) = computeRealWindowGeometry(cfg.sidebarHandleYFraction, handleH)

        val pillBar = View(context).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = 999f
                // Handle uses theme text color at low opacity, NOT accent color (Addendum 6.2)
                setColor(ArenaPaletteSeeds.handleTextColorArgb(cfg.themeMode))
            }
            alpha = (cfg.sidebarOpacity * 0.65f).coerceIn(0.18f, 0.85f)
        }

        val container = object : FrameLayout(context) {
            private var downRawX = 0f
            private var downRawY = 0f
            private var initialWinX = 0
            private var initialWinY = 0
            private var isMoveMode = false
            private var swipeTriggered = false
            private var longPressJob: Job? = null
            private var snapAnimJob: Job? = null

            override fun onTouchEvent(event: MotionEvent): Boolean {
                val selfView = this
                val lp = handleWindowLp ?: return false
                val currentCfg = _currentSettings.value
                val (winW, winH, _) = computeRealWindowGeometry(currentCfg.sidebarHandleYFraction, lp.height)

                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        snapAnimJob?.cancel()
                        downRawX = event.rawX
                        downRawY = event.rawY
                        isMoveMode = false
                        swipeTriggered = false

                        // Switch gravity to TOP|START during tracking so X can move smoothly across screen
                        val currentLeftX = if (currentCfg.sidebarRightSide) (winW - lp.width) else 0
                        lp.gravity = Gravity.TOP or Gravity.START
                        lp.x = currentLeftX
                        initialWinX = currentLeftX
                        initialWinY = lp.y
                        runCatching { windowManager.updateViewLayout(selfView, lp) }

                        // Schedule 400ms long-press to enter move mode (Addendum 6.2)
                        longPressJob?.cancel()
                        longPressJob = mainScope.launch {
                            delay(400L)
                            if (!swipeTriggered) {
                                isMoveMode = true
                                _isHandleDragging.value = true
                                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                pillBar.animate().scaleX(1.15f).scaleY(1.1f).setDuration(120L).start()
                            }
                        }
                        return true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - downRawX
                        val dy = event.rawY - downRawY

                        if (!isMoveMode) {
                            // If finger moves significantly before 400ms, check for inward swipe to open panel
                            if (abs(dx) > 12f * density || abs(dy) > 14f * density) {
                                longPressJob?.cancel()
                            }
                            val inwardSwipe = (currentCfg.sidebarRightSide && dx < -18f * density) ||
                                (!currentCfg.sidebarRightSide && dx > 18f * density)
                            if (inwardSwipe && !swipeTriggered) {
                                swipeTriggered = true
                                longPressJob?.cancel()
                                openSidebarPanel()
                            }
                        } else {
                            // Move mode: X and Y follow the finger freely; Y clamped inside window with 16dp margins & insets
                            val sysInsets = windowManager.currentWindowMetrics.windowInsets
                                .getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                            val margin16 = (16f * density).roundToInt()
                            val minY = (sysInsets.top + margin16).coerceAtLeast(margin16)
                            val maxY = (winH - sysInsets.bottom - margin16 - lp.height).coerceAtLeast(minY + 1)

                            lp.x = (initialWinX + dx.roundToInt()).coerceIn(0, (winW - lp.width).coerceAtLeast(0))
                            lp.y = (initialWinY + dy.roundToInt()).coerceIn(minY, maxY)
                            runCatching { windowManager.updateViewLayout(selfView, lp) }
                        }
                        return true
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        longPressJob?.cancel()
                        if (isMoveMode) {
                            isMoveMode = false
                            _isHandleDragging.value = false
                            pillBar.animate().scaleX(1f).scaleY(1f).setDuration(150L).start()

                            // Snap X to nearest side (left or right only) with spring animation
                            val centerX = lp.x + lp.width / 2
                            val snapRight = centerX >= winW / 2
                            val targetX = if (snapRight) (winW - lp.width).coerceAtLeast(0) else 0
                            val startX = lp.x
                            val finalY = lp.y
                            val savedFraction = (finalY.toFloat() / winH.toFloat()).coerceIn(0.05f, 0.90f)

                            snapAnimJob?.cancel()
                            snapAnimJob = mainScope.launch {
                                val steps = 14
                                for (i in 1..steps) {
                                    val t = i.toFloat() / steps.toFloat()
                                    // Spring overshoot curve
                                    val springT = 1f - kotlin.math.exp(-4.5f * t) * kotlin.math.cos(5.5f * t)
                                    lp.x = (startX + (targetX - startX) * springT).roundToInt()
                                        .coerceIn(0, (winW - lp.width).coerceAtLeast(0))
                                    runCatching { windowManager.updateViewLayout(selfView, lp) }
                                    delay(12L)
                                }
                                // Anchor back to edge gravity so rotation / resolution changes keep it on the edge
                                lp.gravity = Gravity.TOP or (if (snapRight) Gravity.END else Gravity.START)
                                lp.x = 0
                                lp.y = finalY
                                (pillBar.layoutParams as? LayoutParams)?.let { barLp ->
                                    barLp.gravity = Gravity.CENTER_VERTICAL or (if (snapRight) Gravity.END else Gravity.START)
                                    pillBar.layoutParams = barLp
                                }
                                runCatching { windowManager.updateViewLayout(selfView, lp) }

                                ioScope.launch {
                                    preferences.updateSettings {
                                        it.copy(
                                            sidebarRightSide = snapRight,
                                            sidebarHandleYFraction = savedFraction
                                        )
                                    }
                                    val global = database.dao().getProfile("__GLOBAL__")
                                    if (global != null) {
                                        database.dao().upsertProfile(
                                            global.copy(
                                                sidebarRightSide = snapRight,
                                                sidebarHandleYFraction = savedFraction
                                            )
                                        )
                                    }
                                }
                            }
                        } else {
                            // Restore edge gravity if plain tap / cancelled swipe (plain tap does nothing per Addendum 6.2)
                            lp.gravity = Gravity.TOP or (if (currentCfg.sidebarRightSide) Gravity.END else Gravity.START)
                            lp.x = 0
                            runCatching { windowManager.updateViewLayout(selfView, lp) }
                        }
                        return true
                    }
                }
                return super.onTouchEvent(event)
            }
        }.apply {
            val barLp = FrameLayout.LayoutParams(
                handleBarW,
                (handleH * 0.86f).roundToInt(),
                Gravity.CENTER_VERTICAL or (if (cfg.sidebarRightSide) Gravity.END else Gravity.START)
            ).apply {
                marginStart = (2f * density).roundToInt()
                marginEnd = (2f * density).roundToInt()
            }
            addView(pillBar, barLp)
        }

        val lp = WindowManager.LayoutParams(
            handleTouchW,
            handleH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or (if (cfg.sidebarRightSide) Gravity.END else Gravity.START)
            x = 0
            y = clampedY
            title = "AnyArenaSidebarHandle"
            ignoreDisplayCutout()
        }

        // Swiping inward from the edge through the handle must open the panel, not trigger back.
        if (_currentSettings.value.edgeGestureGuard) container.excludeFromSystemGestures()
        runCatching {
            windowManager.addView(container, lp)
            handleWindowView = container
            handleWindowLp = lp
        }
    }

    private fun updateHandleWindowPositionFromSettings(cfg: ArenaAppSettings) {
        val view = handleWindowView ?: return
        val lp = handleWindowLp ?: return
        if (_isHandleDragging.value) return
        val density = context.resources.displayMetrics.density * com.example.ui.theme.ArenaUiScale.factor
        val handleH = (cfg.sidebarHandleHeightDp * density).roundToInt().coerceAtLeast((48f * density).roundToInt())
        val (_, _, clampedY) = computeRealWindowGeometry(cfg.sidebarHandleYFraction, handleH)

        lp.height = handleH
        lp.gravity = Gravity.TOP or (if (cfg.sidebarRightSide) Gravity.END else Gravity.START)
        lp.x = 0
        lp.y = clampedY

        if (view is FrameLayout && view.childCount > 0) {
            val bar = view.getChildAt(0)
            (bar.background as? android.graphics.drawable.GradientDrawable)
                ?.setColor(ArenaPaletteSeeds.handleTextColorArgb(cfg.themeMode))
            bar.alpha = (cfg.sidebarOpacity * 0.65f).coerceIn(0.18f, 0.85f)
            (bar.layoutParams as? FrameLayout.LayoutParams)?.let { barLp ->
                barLp.height = (handleH * 0.86f).roundToInt()
                barLp.gravity = Gravity.CENTER_VERTICAL or (if (cfg.sidebarRightSide) Gravity.END else Gravity.START)
                bar.layoutParams = barLp
            }
        }
        runCatching { windowManager.updateViewLayout(view, lp) }
    }

    private fun removeHandleWindow() {
        val view = handleWindowView ?: return
        handleWindowView = null
        handleWindowLp = null
        runCatching { windowManager.removeViewImmediate(view) }
    }

    fun openSidebarPanel() {
        if (!Settings.canDrawOverlays(context)) return
        if (_helperApps.value.isEmpty()) {
            scanHelperAppsInBackground()
        }
        ArenaSfx.init(context)
        refreshExtraTools()
        ioScope.launch { capture.refreshRecordingState() }
        ArenaSfx.panelOpen()
        _isPanelOpen.value = true
        handleWindowView?.visibility = View.GONE
        ensurePanelWindowAttached()
        panelWindowView?.visibility = View.VISIBLE
    }

    fun closeSidebarPanel() {
        if (_isPanelOpen.value) ArenaSfx.panelClose()
        _isPanelOpen.value = false
    }

    private fun onPanelExitAnimationCompleted() {
        if (!_isPanelOpen.value) {
            removePanelWindow()
            if (safetyNet.isInGameOverlayVisible.value && safetyNet.activeSessionPackage.value != null) {
                ensureHandleWindowAttached()
                handleWindowView?.visibility = View.VISIBLE
            }
        }
    }

    /**
     * Attaches the full-screen focusable Game Assistant Sidebar Panel overlay window (`TYPE_APPLICATION_OVERLAY`).
     * Consumes outside taps and Back key presses so they never reach the underlying game.
     * Applies `setBlurBehindRadius` when supported on Android 12+ (API 31+).
     */
    private fun ensurePanelWindowAttached() {
        if (panelWindowView != null) return
        val lifecycleOwner = OverlayComposeLifecycleOwner().also { it.onCreateAndResume() }
        panelLifecycleOwner = lifecycleOwner

        val composeView = ComposeView(context).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                val cfg by _currentSettings.collectAsState()
                val activeProf by _activeProfile.collectAsState()
                val activeGame by _activeGameEntity.collectAsState()
                val pinned by _pinnedApps.collectAsState()
                val helpers by _helperApps.collectAsState()
                val caps by bootstrap.capabilities.collectAsState()
                val metrics by sampler.metrics.collectAsState()
                val isOpen by _isPanelOpen.collectAsState()
                val isRec by capture.isRecording.collectAsState()
                val hudOn by _hudVisible.collectAsState()
                val notesOn by _notesVisible.collectAsState()
                val swOn by _stopwatchVisible.collectAsState()
                val extraState by _extraTools.collectAsState()
                val sessionStartMs by safetyNet.activeSessionStartMs.collectAsState()
                val sevenDayMins by _sevenDayPlaytimeMinutes.collectAsState()
                val banner by _panelStatusBanner.collectAsState()

                ArenaThemeProvider(
                    themeMode = cfg.themeMode,
                    accentSource = cfg.accentSource,
                    customSeedIndex = cfg.customSeedIndex,
                    ambientAccent = ArenaPaletteSeeds.CyanSeed,
                    blurLevel = cfg.blurLevel,
                    tintStrength = cfg.tintStrength,
                    cornerStep = cfg.cornerStep,
                    motionSpeed = cfg.motionSpeed
                ) {
                    GameAssistantSidebarOverlayWindow(
                        isOpen = isOpen,
                        rightSide = cfg.sidebarRightSide,
                        activeGame = activeGame,
                        activeProfile = activeProf,
                        capabilities = caps,
                        metrics = metrics,
                        pinnedWindowApps = pinned,
                        helperAppCandidates = helpers,
                        floatingWindowMode = cfg.floatingWindowMode,
                        sessionStartMs = sessionStartMs,
                        sevenDayPlaytimeMinutes = sevenDayMins,
                        isRecording = isRec,
                        hudVisible = hudOn,
                        notesVisible = notesOn,
                        stopwatchVisible = swOn,
                        initialBrightness = safetyNet.readCurrentBrightness0to255(),
                        statusBanner = banner,
                        onRequestClose = { closeSidebarPanel() },
                        onExitAnimationFinished = { onPanelExitAnimationCompleted() },
                        onBrightnessChanged = { bVal, lock ->
                            ioScope.launch {
                                safetyNet.setSystemBrightness(bVal, lock)
                            }
                        },
                        onUpdateProfile = { updated ->
                            val wasUsingGlobal = _activeProfile.value.useGlobalDefaults
                            ioScope.launch {
                                val activePkg = safetyNet.activeSessionPackage.value ?: updated.packageName
                                val effectiveToApply = if (!wasUsingGlobal && updated.useGlobalDefaults) {
                                    // User explicitly switched from Custom to "Use Global Defaults"
                                    val global = database.dao().getProfile("__GLOBAL__")
                                        ?: ProfileEntity(packageName = "__GLOBAL__", useGlobalDefaults = false)
                                    val synced = global.copy(packageName = activePkg, useGlobalDefaults = true)
                                    database.dao().upsertProfile(synced)
                                    synced
                                } else if (updated.useGlobalDefaults) {
                                    // Editing while in Global mode updates both __GLOBAL__ and activePkg
                                    val globalCopy = updated.copy(packageName = "__GLOBAL__", useGlobalDefaults = false)
                                    val pkgCopy = updated.copy(packageName = activePkg, useGlobalDefaults = true)
                                    database.dao().upsertProfile(globalCopy)
                                    database.dao().upsertProfile(pkgCopy)
                                    pkgCopy
                                } else {
                                    // Custom per-game override
                                    val customCopy = updated.copy(packageName = activePkg, useGlobalDefaults = false)
                                    database.dao().upsertProfile(customCopy)
                                    customCopy
                                }
                                _activeProfile.value = effectiveToApply
                                if (safetyNet.activeSessionPackage.value != null) {
                                    safetyNet.startSessionAndApplyProfile(
                                        activePkg,
                                        activeGame?.title ?: activePkg,
                                        effectiveToApply
                                    )
                                }
                            }
                            showPanelBanner(
                                if (updated.useGlobalDefaults) "Applied to Global profile" else "Applied custom profile setting"
                            )
                        },
                        onSwitchFloatingWindowMode = { mode ->
                            ioScope.launch {
                                preferences.updateSettings { it.copy(floatingWindowMode = mode) }
                            }
                        },
                        onLaunchFloatingWindow = { pkg, title, openNewInstance ->
                            // Addendum 7.2 & 7.6: Close panel, wait ~180 ms, launch in selected floating window mode
                            closeSidebarPanel()
                            ioScope.launch {
                                recordRecentWindowApp(pkg)
                                val resMsg = windows.launchFloatingApp(
                                    packageName = pkg,
                                    title = title,
                                    maxWindows = cfg.maxFloatingWindows,
                                    openNewWindow = openNewInstance,
                                    afterPanelCloseDelayMs = 180L,
                                    allowFloatingForCurrentGame = activeProf.allowFloatingWindows,
                                    reduceMotion = cfg.motionSpeed == com.example.ui.theme.ArenaMotionSpeed.OFF,
                                    preferredMode = cfg.floatingWindowMode,
                                    defaultPresetName = cfg.defaultWindowPresetName,
                                    useTaskbarTrampolineHack = cfg.taskbarFreeformHackEnabled,
                                    rememberPosition = cfg.rememberWindowPosition,
                                    rememberSize = cfg.rememberWindowSize
                                )
                                showPanelBanner(resMsg)
                            }
                        },
                        onTogglePinnedWindowApp = { pkg, title, shouldPin ->
                            ioScope.launch {
                                val currentPinnedCount = _pinnedApps.value.size
                                if (!shouldPin && currentPinnedCount <= 1) {
                                    showPanelBanner("Keep at least 1 app in the floating window list")
                                    return@launch
                                }
                                val existing = database.dao().getGame(pkg)
                                val nextOrder = (_pinnedApps.value.maxOfOrNull { it.manualOrder } ?: -1) + 1
                                if (existing != null) {
                                    database.dao().upsertGame(
                                        existing.copy(
                                            isPinnedWindow = shouldPin,
                                            manualOrder = if (shouldPin) nextOrder else existing.manualOrder
                                        )
                                    )
                                } else if (shouldPin) {
                                    database.dao().upsertGame(
                                        GameEntity(
                                            packageName = pkg,
                                            title = title,
                                            isHidden = true,
                                            isPinnedWindow = true,
                                            manualOrder = nextOrder
                                        )
                                    )
                                }
                            }
                        },
                        onAddCurrentAppToLibrary = {
                            val fgPkg = safetyNet.currentForegroundPackage.value ?: safetyNet.activeSessionPackage.value
                            if (fgPkg != null) {
                                ioScope.launch {
                                    val pm = context.packageManager
                                    val label = runCatching {
                                        val ai = pm.getApplicationInfo(fgPkg, 0)
                                        pm.getApplicationLabel(ai).toString()
                                    }.getOrDefault(fgPkg)
                                    val existing = database.dao().getGame(fgPkg)
                                    database.dao().upsertGame(
                                        (existing ?: GameEntity(packageName = fgPkg, title = label)).copy(
                                            isHidden = false,
                                            isUserAdded = true
                                        )
                                    )
                                }
                                showPanelBanner("Added to AnyArena library")
                            }
                        },
                        onProbeNetworkAndToggleLowLatency = {
                            val nextLock = !activeProf.wifiLowLatencyLock
                            val updated = activeProf.copy(wifiLowLatencyLock = nextLock)
                            _activeProfile.value = updated
                            ioScope.launch {
                                if (updated.useGlobalDefaults) {
                                    database.dao().upsertProfile(updated.copy(packageName = "__GLOBAL__", useGlobalDefaults = false))
                                }
                                database.dao().upsertProfile(updated)
                                val activePkg = safetyNet.activeSessionPackage.value
                                if (activePkg != null) {
                                    safetyNet.startSessionAndApplyProfile(
                                        activePkg,
                                        activeGame?.title ?: activePkg,
                                        updated
                                    )
                                }
                                val ms = sampler.probeLatencyEndpoint(cfg.latencyEndpoint)
                                showPanelBanner(
                                    "Wi-Fi Low-Latency ${if (nextLock) "ON" else "OFF"} • Ping: ${ms?.let { "${it}ms" } ?: "—"}"
                                )
                            }
                        },
                        onToggleHud = {
                            val nextHud = !_hudVisible.value
                            _hudVisible.value = nextHud
                            syncHudWindowVisibility()
                            val updated = activeProf.copy(hudEnabled = nextHud)
                            _activeProfile.value = updated
                            ioScope.launch {
                                if (updated.useGlobalDefaults) {
                                    database.dao().upsertProfile(updated.copy(packageName = "__GLOBAL__", useGlobalDefaults = false))
                                }
                                database.dao().upsertProfile(updated)
                            }
                            showPanelBanner(if (nextHud) "System status HUD ON" else "System status HUD OFF")
                        },
                        onToggleNotes = {
                            _notesVisible.value = !_notesVisible.value
                        },
                        onToggleStopwatch = {
                            _stopwatchVisible.value = !_stopwatchVisible.value
                        },
                        onFreeMemory = {
                            ioScope.launch {
                                val rep = safetyNet.freeMemoryWithWhitelist(cfg.protectedPackagesCsv)
                                val gained = (rep.afterAvailMb - rep.beforeAvailMb).coerceAtLeast(0)
                                showPanelBanner("Freed +$gained MB (${rep.afterAvailMb} MB free)")
                            }
                        },
                        onTakeScreenshot = {
                            closeSidebarPanel()
                            ioScope.launch {
                                delay(220L)
                                capture.takeScreenshot(cfg.captureFolderUri)
                            }
                        },
                        onToggleRecord = {
                            ioScope.launch {
                                val msg = capture.toggleScreenRecord(cfg.captureFolderUri)
                                showPanelBanner(msg)
                            }
                        },
                        onOpenGameProfileInAnyArena = {
                            closeSidebarPanel()
                            runCatching {
                                val intent = Intent(context, MainActivity::class.java).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                    putExtra("open_profile_pkg", activeProf.packageName)
                                }
                                context.startActivity(intent)
                            }
                        },
                        onOpenAnyArenaHome = {
                            closeSidebarPanel()
                            runCatching {
                                val intent = Intent(context, MainActivity::class.java).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                }
                                context.startActivity(intent)
                            }
                        },
                        onRestoreDisplayNow = {
                            closeSidebarPanel()
                            ioScope.launch {
                                if (cfg.closeWindowsOnSessionEnd) {
                                    windows.closeAllWindows()
                                }
                                safetyNet.restoreAllNow("In-Game Sidebar Restore display now")
                            }
                        },
                        onShowUnavailableReason = { reason ->
                            showPanelBanner(reason)
                        },
                        extras = buildSidebarExtras(extraState, safetyNet.readCurrentBrightness0to255()),
                        toolLayoutCsv = cfg.toolLayoutCsv,
                        recentWindowAppsCsv = cfg.recentWindowAppsCsv,
                        onSaveToolLayout = { csv ->
                            ioScope.launch { preferences.updateSettings { it.copy(toolLayoutCsv = csv) } }
                        }
                    )
                }
            }
        }

        val panelHost = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    closeSidebarPanel()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            addView(
                composeView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }

        if (_currentSettings.value.edgeGestureGuard) {
            panelHost.excludeFromSystemGestures(
                stripWidthDp = 520,
                dockedRight = _currentSettings.value.sidebarRightSide
            )
        }

        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val radiusPx = when (_currentSettings.value.blurLevel) {
                    com.example.ui.theme.ArenaBlurLevel.OFF -> 0
                    com.example.ui.theme.ArenaBlurLevel.LOW -> 40
                    com.example.ui.theme.ArenaBlurLevel.MEDIUM -> 70
                    com.example.ui.theme.ArenaBlurLevel.HIGH -> 100
                }
                runCatching { blurBehindRadius = radiusPx }
            }
            title = "AnyArenaSidebarPanel"
            ignoreDisplayCutout()
        }

        runCatching {
            windowManager.addView(panelHost, lp)
            panelWindowView = panelHost
            panelWindowLp = lp
        }
    }

    private fun removePanelWindow() {
        val view = panelWindowView ?: return
        panelWindowView = null
        panelWindowLp = null
        runCatching { windowManager.removeViewImmediate(view) }
        panelLifecycleOwner?.onDestroy()
        panelLifecycleOwner = null
    }

    /**
     * Dedicated compact `WRAP_CONTENT` in-game overlay window (`TYPE_APPLICATION_OVERLAY`) for the
     * Live Stats HUD. Strictly OFF by default (`hudEnabled = false`), never composed in MainActivity,
     * and only attached while in an active game session when explicitly enabled.
     */
    private fun ensureHudWindowAttached() {
        if (hudWindowView != null || !Settings.canDrawOverlays(context)) return
        val lifecycleOwner = OverlayComposeLifecycleOwner().also { it.onCreateAndResume() }
        hudLifecycleOwner = lifecycleOwner

        val density = context.resources.displayMetrics.density * com.example.ui.theme.ArenaUiScale.factor
        val initialX = if (_activeProfile.value.centerOverlayEnabled) {
            (180f * density).roundToInt()
        } else {
            (20f * density).roundToInt()
        }
        val initialY = (44f * density).roundToInt()

        val composeView = ComposeView(context).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                val cfg by _currentSettings.collectAsState()
                val activeProf by _activeProfile.collectAsState()
                val metrics by sampler.metrics.collectAsState()

                ArenaThemeProvider(
                    themeMode = cfg.themeMode,
                    accentSource = cfg.accentSource,
                    customSeedIndex = cfg.customSeedIndex,
                    ambientAccent = ArenaPaletteSeeds.CyanSeed,
                    blurLevel = cfg.blurLevel,
                    tintStrength = cfg.tintStrength,
                    cornerStep = cfg.cornerStep,
                    motionSpeed = cfg.motionSpeed
                ) {
                    DraggableLiveHudOverlay(
                        metrics = metrics,
                        compactLine = cfg.hudCompactLine,
                        opacity = cfg.hudOpacity,
                        centerAligned = activeProf.centerOverlayEnabled,
                        useWindowPosition = true,
                        onDragHudBy = { dx, dy ->
                            val view = hudWindowView ?: return@DraggableLiveHudOverlay
                            val lp = hudWindowLp ?: return@DraggableLiveHudOverlay
                            val bounds = windowManager.currentWindowMetrics.bounds
                            val maxX = (bounds.width() - (120f * density).roundToInt()).coerceAtLeast(0)
                            val maxY = (bounds.height() - (48f * density).roundToInt()).coerceAtLeast(0)
                            lp.x = (lp.x + dx.roundToInt()).coerceIn(0, maxX)
                            lp.y = (lp.y + dy.roundToInt()).coerceIn(0, maxY)
                            runCatching { windowManager.updateViewLayout(view, lp) }
                        },
                        onSwitchLayout = {
                            ioScope.launch {
                                preferences.updateSettings { it.copy(hudCompactLine = !it.hudCompactLine) }
                            }
                        },
                        onClose = {
                            _hudVisible.value = false
                            removeHudWindow()
                            val updated = _activeProfile.value.copy(hudEnabled = false)
                            _activeProfile.value = updated
                            ioScope.launch {
                                if (updated.useGlobalDefaults) {
                                    database.dao().upsertProfile(updated.copy(packageName = "__GLOBAL__", useGlobalDefaults = false))
                                }
                                database.dao().upsertProfile(updated)
                            }
                        }
                    )
                }
            }
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
            title = "AnyArenaLiveStatsHud"
            ignoreDisplayCutout()
        }

        runCatching {
            windowManager.addView(composeView, lp)
            hudWindowView = composeView
            hudWindowLp = lp
            sampler.startFpsCounter()
        }
    }

    private fun removeHudWindow() {
        sampler.stopFpsCounter()
        val view = hudWindowView ?: return
        hudWindowView = null
        hudWindowLp = null
        runCatching { windowManager.removeViewImmediate(view) }
        hudLifecycleOwner?.onDestroy()
        hudLifecycleOwner = null
    }

    /**
     * Auxiliary non-focusable overlay window for Notes and Stopwatch while in-game.
     */
    private fun ensureAuxOverlayAttached() {
        if (auxOverlayView != null || !Settings.canDrawOverlays(context)) return
        val lifecycleOwner = OverlayComposeLifecycleOwner().also { it.onCreateAndResume() }
        auxLifecycleOwner = lifecycleOwner

        val density = context.resources.displayMetrics.density * com.example.ui.theme.ArenaUiScale.factor

        val composeView = ComposeView(context).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                val cfg by _currentSettings.collectAsState()
                val notesOn by _notesVisible.collectAsState()
                val swOn by _stopwatchVisible.collectAsState()
                val swSec by _stopwatchSeconds.collectAsState()
                val swRun by _stopwatchRunning.collectAsState()
                val noteStr by _noteText.collectAsState()

                ArenaThemeProvider(
                    themeMode = cfg.themeMode,
                    accentSource = cfg.accentSource,
                    customSeedIndex = cfg.customSeedIndex,
                    ambientAccent = ArenaPaletteSeeds.CyanSeed,
                    blurLevel = cfg.blurLevel,
                    tintStrength = cfg.tintStrength,
                    cornerStep = cfg.cornerStep,
                    motionSpeed = cfg.motionSpeed
                ) {
                    InGameAuxiliaryOverlaysLayer(
                        notesVisible = notesOn,
                        noteText = noteStr,
                        onNoteTextChange = { text ->
                            _noteText.value = text
                            ioScope.launch {
                                database.dao().upsertNote(GameNoteEntity(packageName = "__GLOBAL__", content = text))
                            }
                        },
                        onCloseNotes = { _notesVisible.value = false },
                        stopwatchVisible = swOn,
                        stopwatchSeconds = swSec,
                        stopwatchRunning = swRun,
                        onToggleStopwatch = { toggleStopwatch() },
                        onResetStopwatch = { resetStopwatch() },
                        onCloseStopwatch = { _stopwatchVisible.value = false },
                        onDragAuxBy = { dx, dy ->
                            val view = auxOverlayView ?: return@InGameAuxiliaryOverlaysLayer
                            val lp = auxOverlayLp ?: return@InGameAuxiliaryOverlaysLayer
                            val bounds = windowManager.currentWindowMetrics.bounds
                            val maxX = (bounds.width() - (160f * density).roundToInt()).coerceAtLeast(0)
                            val maxY = (bounds.height() - (100f * density).roundToInt()).coerceAtLeast(0)
                            lp.x = (lp.x + dx.roundToInt()).coerceIn(0, maxX)
                            lp.y = (lp.y + dy.roundToInt()).coerceIn(0, maxY)
                            runCatching { windowManager.updateViewLayout(view, lp) }
                        }
                    )
                }
            }
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (24f * density).roundToInt()
            y = (84f * density).roundToInt()
            title = "AnyArenaAuxOverlay"
            ignoreDisplayCutout()
        }

        runCatching {
            windowManager.addView(composeView, lp)
            auxOverlayView = composeView
            auxOverlayLp = lp
        }
    }

    private fun removeAuxOverlay() {
        val view = auxOverlayView ?: return
        auxOverlayView = null
        auxOverlayLp = null
        runCatching { windowManager.removeViewImmediate(view) }
        auxLifecycleOwner?.onDestroy()
        auxLifecycleOwner = null
    }
}

