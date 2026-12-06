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
import com.example.data.GameEntity
import com.example.data.GameNoteEntity
import com.example.data.ProfileEntity
import com.example.system.CaptureController
import com.example.system.FloatingWindowController
import com.example.system.HardwareMetricsSampler
import com.example.system.PermissionBootstrapAndProbes
import com.example.system.SafetyNetAndSessionEngine
import com.example.ui.InstalledAppCandidate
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
private class OverlayComposeLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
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

/**
 * Owns the real TYPE_APPLICATION_OVERLAY windows for AnyArena's In-Game Sidebar,
 * Live HUD, Floating Window Chrome, Notes, and Stopwatch (Addendum 6 & 7).
 *
 * Key guarantees:
 * 1. NEVER composed inside MainActivity or any AnyArena screen.
 * 2. Exists ONLY while a library game is in the foreground (active session) or a floating window opened
 *    from that game is on top (`safetyNet.isInGameOverlayVisible`).
 * 3. Closed handle is a tiny `FLAG_NOT_FOCUSABLE` edge window (`18.dp x handleHeightDp`) that intercepts
 *    touches ONLY on its own area and never intercepts game input elsewhere.
 *    - Inward swipe opens the fixed-size Game Assistant panel. Plain tap does nothing.
 *    - Long-press (~400ms) enters move mode with haptic tick, lifts (1.1x scale), follows X & Y freely,
 *      and snaps X to the nearest screen edge (left or right only) with a spring on release, saving side
 *      and Y as a fraction of the real window height.
 * 4. Open panel switches the overlay window to full-screen focusable (`FLAG_BLUR_BEHIND` when supported)
 *    so outside taps and Back key are consumed and close the panel without reaching the game.
 */
class InGameOverlayWindowController(
    private val context: Context,
    private val database: ArenaDatabase,
    private val preferences: ArenaPreferences,
    private val bootstrap: PermissionBootstrapAndProbes,
    private val sampler: HardwareMetricsSampler,
    private val safetyNet: SafetyNetAndSessionEngine,
    private val windows: FloatingWindowController,
    private val capture: CaptureController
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

    fun ensureObservingSession() {
        if (sessionObserverJob?.isActive == true) return
        scanHelperAppsInBackground()
        sessionObserverJob = mainScope.launch {
            launch {
                preferences.settingsFlow.collect { cfg ->
                    _currentSettings.value = cfg
                    updateHandleWindowPositionFromSettings(cfg)
                }
            }
            launch {
                database.dao().observePinnedWindowApps().collect { list ->
                    _pinnedApps.value = list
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
                        val eff = if (specific == null || specific.useGlobalDefaults) {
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
                    _stopwatchVisible,
                    windows.openWindows
                ) { notes, sw, wins ->
                    notes || sw || wins.isNotEmpty()
                }.collect {
                    syncAuxOverlayVisibility()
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
                if (!isGame) {
                    val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                    list.add(InstalledAppCandidate(pkg, label, isGameCategory = false))
                }
            }
            _helperApps.value = list.distinctBy { it.packageName }.sortedBy { it.title.lowercase() }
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
        val density = context.resources.displayMetrics.density
        val margin16Px = (16f * density).roundToInt()

        val realW = bounds.width().coerceAtLeast(640)
        val realH = bounds.height().coerceAtLeast(360)
        val minY = (sysInsets.top + margin16Px).coerceAtLeast(margin16Px)
        val maxY = (realH - sysInsets.bottom - margin16Px - handleHeightPx).coerceAtLeast(minY + 1)

        val rawY = (yFraction.coerceIn(0f, 1f) * realH).roundToInt()
        val clampedY = rawY.coerceIn(minY, maxY)
        return Triple(realW, realH, clampedY)
    }

    private fun ensureOverlaysAttachedAndVisible() {
        if (!Settings.canDrawOverlays(context)) return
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
    }

    private fun setOverlaysTemporarilyHidden() {
        _isPanelOpen.value = false
        removePanelWindow()
        handleWindowView?.visibility = View.GONE
        removeHudWindow()
        removeAuxOverlay()
    }

    fun hideAndDestroyOverlays() {
        mainScope.launch {
            _isPanelOpen.value = false
            removePanelWindow()
            removeHandleWindow()
            removeHudWindow()
            removeAuxOverlay()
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
        val hasAuxContent = _notesVisible.value || _stopwatchVisible.value || windows.openWindows.value.isNotEmpty()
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
        val density = context.resources.displayMetrics.density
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
        }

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
        val density = context.resources.displayMetrics.density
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
        _isPanelOpen.value = true
        handleWindowView?.visibility = View.GONE
        ensurePanelWindowAttached()
        panelWindowView?.visibility = View.VISIBLE
    }

    fun closeSidebarPanel() {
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
                        onLaunchFloatingWindow = { pkg, title, openNewInstance ->
                            // Addendum 7.2 & 7.6: Close panel, wait ~180 ms, launch freeform with saved/default bounds
                            closeSidebarPanel()
                            ioScope.launch {
                                val resMsg = windows.launchFloatingApp(
                                    packageName = pkg,
                                    title = title,
                                    maxWindows = cfg.maxFloatingWindows,
                                    openNewWindow = openNewInstance,
                                    afterPanelCloseDelayMs = 180L,
                                    allowFloatingForCurrentGame = activeProf.allowFloatingWindows,
                                    reduceMotion = cfg.motionSpeed == com.example.ui.theme.ArenaMotionSpeed.OFF
                                )
                                showPanelBanner(resMsg)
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
                    com.example.ui.theme.ArenaBlurLevel.LOW -> 24
                    com.example.ui.theme.ArenaBlurLevel.MEDIUM -> 44
                    com.example.ui.theme.ArenaBlurLevel.HIGH -> 68
                }
                runCatching { blurBehindRadius = radiusPx }
            }
            title = "AnyArenaSidebarPanel"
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

        val density = context.resources.displayMetrics.density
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
        }

        runCatching {
            windowManager.addView(composeView, lp)
            hudWindowView = composeView
            hudWindowLp = lp
        }
    }

    private fun removeHudWindow() {
        val view = hudWindowView ?: return
        hudWindowView = null
        hudWindowLp = null
        runCatching { windowManager.removeViewImmediate(view) }
        hudLifecycleOwner?.onDestroy()
        hudLifecycleOwner = null
    }

    /**
     * Auxiliary non-focusable overlay window for Custom Floating Window Chrome,
     * Notes, and Stopwatch while in-game.
     */
    private fun ensureAuxOverlayAttached() {
        if (auxOverlayView != null || !Settings.canDrawOverlays(context)) return
        val lifecycleOwner = OverlayComposeLifecycleOwner().also { it.onCreateAndResume() }
        auxLifecycleOwner = lifecycleOwner

        val composeView = ComposeView(context).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                val cfg by _currentSettings.collectAsState()
                val activeProf by _activeProfile.collectAsState()
                val metrics by sampler.metrics.collectAsState()
                val openWins by windows.openWindows.collectAsState()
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
                        openWindows = openWins,
                        hudVisible = false,
                        centerOverlayEnabled = activeProf.centerOverlayEnabled,
                        metrics = metrics,
                        compactLine = cfg.hudCompactLine,
                        hudOpacity = cfg.hudOpacity,
                        onSwitchHudLayout = {
                            ioScope.launch {
                                preferences.updateSettings { it.copy(hudCompactLine = !it.hudCompactLine) }
                            }
                        },
                        onCloseHud = { _hudVisible.value = false },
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
                        onMoveResizeWindow = { pkg, l, t, w, h ->
                            ioScope.launch { windows.updateWindowBounds(pkg, l, t, w, h) }
                        },
                        onSnapWindow = { pkg, preset ->
                            ioScope.launch { windows.applySnapPreset(pkg, preset) }
                        },
                        onToggleMinimizeWindow = { pkg -> windows.toggleMinimize(pkg) },
                        onWindowOpacityChange = { pkg, op -> windows.updateWindowOpacity(pkg, op) },
                        onTogglePinWindow = { pkg -> windows.togglePinOnTop(pkg) },
                        onFocusRealApp = { pkg, title ->
                            ioScope.launch {
                                windows.launchFloatingApp(
                                    packageName = pkg,
                                    title = title,
                                    maxWindows = cfg.maxFloatingWindows,
                                    openNewWindow = false
                                )
                            }
                        },
                        onCloseWindow = { pkg -> windows.closeWindow(pkg) }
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
            x = 0
            y = 0
            title = "AnyArenaAuxOverlay"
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
