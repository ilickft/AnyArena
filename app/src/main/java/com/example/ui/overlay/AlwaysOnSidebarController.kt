package com.example.ui.overlay

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.MainActivity
import com.example.data.ArenaAppSettings
import com.example.data.ArenaDatabase
import com.example.data.ArenaPreferences
import com.example.data.GameEntity
import com.example.system.ArenaSfx
import com.example.system.CaptureController
import com.example.system.FloatingWindowController
import com.example.system.PrivilegedBackend
import com.example.system.SafetyNetAndSessionEngine
import com.example.system.ShizukuConnectionState
import com.example.system.VideoApps
import com.example.ui.InstalledAppCandidate
import com.example.ui.theme.ArenaBlurLevel
import com.example.ui.theme.ArenaMotionSpeed
import com.example.ui.theme.ArenaPaletteSeeds
import com.example.ui.theme.ArenaThemeProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Xiaomi "Smart toolbox"-style always-on sidebar for every NON-game app (and the home screen).
 * Games keep the in-game sidebar ([InGameOverlayWindowController]); streaming apps from the Video Hub list get the
 * dedicated video toolbox. Fully independent of game sessions: it hides itself while a game session is active.
 */
class AlwaysOnSidebarController(
    context: Context,
    private val preferences: ArenaPreferences,
    private val database: ArenaDatabase,
    private val safetyNet: SafetyNetAndSessionEngine,
    private val windows: FloatingWindowController,
    private val capture: CaptureController,
    private val backend: PrivilegedBackend
) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _mode = MutableStateFlow(AlwaysOnMode.HIDDEN)
    private val _panelOpen = MutableStateFlow(false)
    private val _fgPackage = MutableStateFlow<String?>(null)
    private val _banner = MutableStateFlow<String?>(null)
    private val _pinned = MutableStateFlow<List<GameEntity>>(emptyList())
    private val _candidates = MutableStateFlow<List<InstalledAppCandidate>>(emptyList())
    private val _settings = MutableStateFlow(ArenaAppSettings())

    @Volatile
    private var libraryPackages: Set<String> = emptySet()

    @Volatile
    private var videoCsvCache: String? = "\u0000"

    @Volatile
    private var videoPackagesCache: Set<String> = emptySet()

    @Volatile
    private var videoCacheAtMs = 0L

    private var watcher: Job? = null
    private val observers = mutableListOf<Job>()

    private var handleView: View? = null
    private var handleLp: WindowManager.LayoutParams? = null
    private var panelView: FrameLayout? = null
    private var panelOwner: OverlayComposeLifecycleOwner? = null

    // ---------------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------------

    fun start() {
        if (watcher?.isActive == true) return
        ArenaSfx.init(appContext)
        observers += mainScope.launch {
            preferences.settingsFlow.collect { cfg ->
                _settings.value = cfg
                if (!cfg.alwaysOnSidebarEnabled) {
                    applyMode(AlwaysOnMode.HIDDEN)
                } else {
                    repositionHandle(cfg)
                }
            }
        }
        observers += mainScope.launch {
            kotlinx.coroutines.flow.combine(
                database.dao().observePinnedWindowApps(),
                com.example.system.InstalledPackages.version
            ) { list, _ -> list.filter { com.example.system.InstalledPackages.isInstalled(appContext, it.packageName) } }
                .collect { _pinned.value = it }
        }
        observers += mainScope.launch {
            com.example.system.InstalledPackages.version.collect {
                videoCsvCache = "\u0000"
                _candidates.value = emptyList() // rescanned the next time the panel opens
            }
        }
        observers += mainScope.launch {
            database.dao().observeVisibleGames().collect { games ->
                libraryPackages = games.map { it.packageName }.toSet()
            }
        }
        watcher = ioScope.launch {
            while (isActive) {
                val next = computeMode()
                withContext(Dispatchers.Main.immediate) { applyMode(next) }
                delay(if (next == AlwaysOnMode.HIDDEN) 2_500L else 1_500L)
            }
        }
    }

    /** Display size / density / rotation changed: re-place the handle. */
    fun onDisplayChanged() {
        mainScope.launch { repositionHandle(_settings.value) }
    }

    fun stop() {
        watcher?.cancel()
        watcher = null
        observers.forEach { it.cancel() }
        observers.clear()
        mainScope.launch { applyMode(AlwaysOnMode.HIDDEN) }
    }

    private suspend fun computeMode(): AlwaysOnMode {
        val cfg = _settings.value
        if (!cfg.alwaysOnSidebarEnabled || !Settings.canDrawOverlays(appContext)) return AlwaysOnMode.HIDDEN
        val power = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!power.isInteractive) return AlwaysOnMode.HIDDEN
        val keyguard = appContext.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (keyguard.isKeyguardLocked) return AlwaysOnMode.HIDDEN
        // Games (active session) and AnyArena itself have their own UI.
        if (safetyNet.activeSessionPackage.value != null || safetyNet.isAnyArenaInForeground.value) {
            return AlwaysOnMode.HIDDEN
        }
        val fg = safetyNet.peekForegroundPackage() ?: return _mode.value
        if (fg == appContext.packageName) return AlwaysOnMode.HIDDEN
        if (fg == "com.android.systemui") return _mode.value
        if (fg in libraryPackages) return AlwaysOnMode.HIDDEN
        _fgPackage.value = fg
        return if (cfg.alwaysOnVideoToolbox && fg in videoPackages(cfg.videoAppsCsv)) {
            AlwaysOnMode.VIDEO
        } else {
            AlwaysOnMode.GENERAL
        }
    }

    private fun videoPackages(csv: String?): Set<String> {
        val now = System.currentTimeMillis()
        if (csv != videoCsvCache || now - videoCacheAtMs > 60_000L) {
            videoPackagesCache = VideoApps.resolvePackages(appContext, csv).toSet()
            videoCsvCache = csv
            videoCacheAtMs = now
        }
        return videoPackagesCache
    }

    private fun applyMode(mode: AlwaysOnMode) {
        _mode.value = mode
        safetyNet.setAlwaysOnVisible(mode != AlwaysOnMode.HIDDEN)
        if (mode == AlwaysOnMode.HIDDEN) {
            _panelOpen.value = false
            removePanel()
            removeHandle()
        } else if (!_panelOpen.value) {
            ensureHandle()
            repositionHandle(_settings.value)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Handle window
    // ---------------------------------------------------------------------------------------------

    private fun screenBounds() = windowManager.currentWindowMetrics.bounds

    private fun handleHeightPx(cfg: ArenaAppSettings, density: Float): Int =
        (cfg.sidebarHandleHeightDp * density).roundToInt().coerceAtLeast((48f * density).roundToInt())

    private fun handleY(cfg: ArenaAppSettings, handleH: Int): Int {
        val screenH = screenBounds().height()
        val range = (screenH - handleH).coerceAtLeast(0)
        return (cfg.sidebarHandleYFraction * range).roundToInt().coerceIn(0, range)
    }

    private fun ensureHandle() {
        if (handleView != null || !Settings.canDrawOverlays(appContext)) return
        val cfg = _settings.value
        val density = appContext.resources.displayMetrics.density * com.example.ui.theme.ArenaUiScale.factor
        val handleH = handleHeightPx(cfg, density)
        val touchW = (28f * density).roundToInt()
        val barW = (4f * density).roundToInt()

        val bar = View(appContext).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = barW.toFloat()
                setColor(ArenaPaletteSeeds.handleTextColorArgb(cfg.themeMode))
            }
            alpha = (cfg.sidebarOpacity * 0.65f).coerceIn(0.18f, 0.85f)
        }

        val container = FrameLayout(appContext)
        container.addView(
            bar,
            FrameLayout.LayoutParams(
                barW,
                (handleH * 0.7f).roundToInt(),
                Gravity.CENTER_VERTICAL or (if (cfg.sidebarRightSide) Gravity.END else Gravity.START)
            ).apply {
                marginStart = (2f * density).roundToInt()
                marginEnd = (2f * density).roundToInt()
            }
        )

        // Tap or swipe in opens the toolbox; long-press then drag moves the handle (vertical position and side).
        var downX = 0f
        var downY = 0f
        var startLpY = 0
        var opened = false
        var dragging = false
        val longPress = Runnable {
            dragging = true
            container.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        }
        container.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    opened = false
                    dragging = false
                    startLpY = handleLp?.y ?: 0
                    container.postDelayed(longPress, 350L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging) {
                        val lpNow = handleLp
                        if (lpNow != null) {
                            val screen = screenBounds()
                            val range = (screen.height() - lpNow.height).coerceAtLeast(0)
                            lpNow.y = (startLpY + (ev.rawY - downY)).roundToInt().coerceIn(0, range)
                            lpNow.gravity = Gravity.TOP or (if (ev.rawX > screen.width() / 2f) Gravity.END else Gravity.START)
                            runCatching { windowManager.updateViewLayout(container, lpNow) }
                        }
                    } else {
                        val dx = ev.rawX - downX
                        val inward = if (_settings.value.sidebarRightSide) -dx else dx
                        if (!opened && inward > 16f * density) {
                            container.removeCallbacks(longPress)
                            opened = true
                            openPanel()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    container.removeCallbacks(longPress)
                    if (dragging) {
                        dragging = false
                        val lpNow = handleLp
                        if (lpNow != null) {
                            val range = (screenBounds().height() - lpNow.height).coerceAtLeast(1)
                            val fraction = (lpNow.y.toFloat() / range).coerceIn(0f, 1f)
                            val right = (lpNow.gravity and Gravity.END) == Gravity.END
                            ioScope.launch {
                                preferences.updateSettings { it.copy(sidebarHandleYFraction = fraction, sidebarRightSide = right) }
                            }
                        }
                    } else if (ev.actionMasked == MotionEvent.ACTION_UP && !opened) {
                        openPanel() // plain tap also opens, like the Xiaomi toolbox
                    }
                    true
                }
                else -> true
            }
        }

        val lp = WindowManager.LayoutParams(
            touchW,
            handleH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or (if (cfg.sidebarRightSide) Gravity.END else Gravity.START)
            x = 0
            y = handleY(cfg, handleH)
            title = "AnyArenaAlwaysOnHandle"
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }
        if (_settings.value.edgeGestureGuard) container.excludeGestures()
        runCatching {
            windowManager.addView(container, lp)
            handleView = container
            handleLp = lp
        }
    }

    private fun repositionHandle(cfg: ArenaAppSettings) {
        val view = handleView ?: return
        val lp = handleLp ?: return
        val density = appContext.resources.displayMetrics.density * com.example.ui.theme.ArenaUiScale.factor
        val handleH = handleHeightPx(cfg, density)
        lp.height = handleH
        lp.gravity = Gravity.TOP or (if (cfg.sidebarRightSide) Gravity.END else Gravity.START)
        lp.x = 0
        lp.y = handleY(cfg, handleH)
        if (view is FrameLayout && view.childCount > 0) {
            val bar = view.getChildAt(0)
            (bar.background as? GradientDrawable)?.setColor(ArenaPaletteSeeds.handleTextColorArgb(cfg.themeMode))
            bar.alpha = (cfg.sidebarOpacity * 0.65f).coerceIn(0.18f, 0.85f)
            (bar.layoutParams as? FrameLayout.LayoutParams)?.let {
                it.height = (handleH * 0.7f).roundToInt()
                it.gravity = Gravity.CENTER_VERTICAL or (if (cfg.sidebarRightSide) Gravity.END else Gravity.START)
                bar.layoutParams = it
            }
        }
        runCatching { windowManager.updateViewLayout(view, lp) }
    }

    private fun removeHandle() {
        val view = handleView ?: return
        handleView = null
        handleLp = null
        runCatching { windowManager.removeViewImmediate(view) }
    }

    // ---------------------------------------------------------------------------------------------
    // Panel window
    // ---------------------------------------------------------------------------------------------

    private fun openPanel() {
        if (_mode.value == AlwaysOnMode.HIDDEN || !Settings.canDrawOverlays(appContext)) return
        if (_candidates.value.isEmpty()) scanCandidates()
        ioScope.launch { capture.refreshRecordingState() }
        ArenaSfx.panelOpen()
        _panelOpen.value = true
        handleView?.visibility = View.GONE
        ensurePanel()
    }

    private fun closePanel() {
        if (_panelOpen.value) ArenaSfx.panelClose()
        _panelOpen.value = false
    }

    private fun onPanelExited() {
        if (_panelOpen.value) return
        removePanel()
        if (_mode.value != AlwaysOnMode.HIDDEN) {
            ensureHandle()
            handleView?.visibility = View.VISIBLE
        }
    }

    private fun ensurePanel() {
        if (panelView != null) return
        val owner = OverlayComposeLifecycleOwner().also { it.onCreateAndResume() }
        panelOwner = owner

        val compose = ComposeView(appContext).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                val cfg by _settings.collectAsState()
                val isOpen by _panelOpen.collectAsState()
                val mode by _mode.collectAsState()
                val pinned by _pinned.collectAsState()
                val candidates by _candidates.collectAsState()
                val isRec by capture.isRecording.collectAsState()
                val banner by _banner.collectAsState()
                val fg by _fgPackage.collectAsState()
                val title = remember(fg) { fg?.let { VideoApps.label(appContext, it) } ?: "" }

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
                    AlwaysOnSidebarOverlay(
                        isOpen = isOpen,
                        rightSide = cfg.sidebarRightSide,
                        mode = if (mode == AlwaysOnMode.HIDDEN) AlwaysOnMode.GENERAL else mode,
                        currentAppTitle = title,
                        pinned = pinned,
                        candidates = candidates,
                        isRecording = isRec,
                        banner = banner,
                        initialBrightness = safetyNet.readCurrentBrightness0to255(),
                        initialVolume = currentVolumeFraction(),
                        actions = actions
                    )
                }
            }
        }

        val host = object : FrameLayout(appContext) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    closePanel()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            addView(
                compose,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        if (_settings.value.edgeGestureGuard) {
            host.excludeGestures(stripWidthDp = 520, dockedRight = _settings.value.sidebarRightSide)
        }

        // Blur behind the toolbox only when the user enabled "blur everywhere" (games always blur in their own panel).
        val blurOn = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && _settings.value.blurEverywhere &&
            _settings.value.blurLevel != ArenaBlurLevel.OFF
        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        if (blurOn) flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (blurOn) {
                blurBehindRadius = when (_settings.value.blurLevel) {
                    ArenaBlurLevel.OFF -> 0
                    ArenaBlurLevel.LOW -> 40
                    ArenaBlurLevel.MEDIUM -> 70
                    ArenaBlurLevel.HIGH -> 100
                }
            }
            title = "AnyArenaAlwaysOnPanel"
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }
        runCatching {
            windowManager.addView(host, lp)
            panelView = host
        }
    }

    private fun removePanel() {
        val view = panelView ?: return
        panelView = null
        panelOwner?.onDestroy()
        panelOwner = null
        runCatching { windowManager.removeViewImmediate(view) }
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private fun View.excludeGestures(stripWidthDp: Int? = null, dockedRight: Boolean = false) {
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

    private fun scanCandidates() {
        ioScope.launch {
            val pm = appContext.packageManager
            val intent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
            val list = mutableListOf<InstalledAppCandidate>()
            for (ri in pm.queryIntentActivities(intent, 0)) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == appContext.packageName) continue
                val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: continue
                val isGame = (info.category == ApplicationInfo.CATEGORY_GAME) ||
                    ((info.flags and ApplicationInfo.FLAG_IS_GAME) != 0)
                val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                list.add(InstalledAppCandidate(pkg, label, isGameCategory = isGame))
            }
            val sorted = list.distinctBy { it.packageName }.sortedBy { it.title.lowercase() }
            _candidates.value = sorted

            // First run: seed the rail with streaming apps (or a few apps) so it is never empty.
            if (_pinned.value.isEmpty() && sorted.isNotEmpty()) {
                val videoFirst = VideoApps.resolvePackages(appContext, _settings.value.videoAppsCsv)
                val seed = (videoFirst.mapNotNull { pkg -> sorted.firstOrNull { it.packageName == pkg } } +
                    sorted.filter { !it.isGameCategory }).distinctBy { it.packageName }.take(4)
                seed.forEachIndexed { idx, app -> pinApp(app.packageName, app.title, true, idx) }
            }
        }
    }

    private suspend fun pinApp(pkg: String, title: String, pin: Boolean, order: Int) {
        val existing = database.dao().getGame(pkg)
        if (existing != null) {
            database.dao().upsertGame(
                existing.copy(isPinnedWindow = pin, manualOrder = if (pin) order else existing.manualOrder)
            )
        } else if (pin) {
            database.dao().upsertGame(
                GameEntity(packageName = pkg, title = title, isHidden = true, isPinnedWindow = true, manualOrder = order)
            )
        }
    }

    private fun currentVolumeFraction(): Float {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    }

    private fun showBanner(message: String) {
        _banner.value = message
        ioScope.launch {
            delay(2_500L)
            if (_banner.value == message) _banner.value = null
        }
    }

    private fun toast(message: String) {
        mainScope.launch { Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show() }
    }

    private fun startActivitySafely(intent: Intent): Boolean = runCatching {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
        true
    }.getOrDefault(false)

    // ---------------------------------------------------------------------------------------------
    // Actions
    // ---------------------------------------------------------------------------------------------

    private val actions = AlwaysOnActions(
        onClose = { closePanel() },
        onExited = { onPanelExited() },
        onLaunchFloating = { pkg, title -> launchFloating(pkg, title) },
        onTogglePin = { pkg, title, pin ->
            ioScope.launch {
                val count = _pinned.value.size
                val next = (_pinned.value.maxOfOrNull { it.manualOrder } ?: -1) + 1
                pinApp(pkg, title, pin, next)
            }
        },
        onScreenshot = {
            closePanel()
            ioScope.launch {
                delay(550L)
                toast(capture.takeScreenshot(_settings.value.captureFolderUri))
            }
        },
        onToggleRecord = {
            ioScope.launch { showBanner(capture.toggleScreenRecord(_settings.value.captureFolderUri)) }
        },
        onCast = {
            closePanel()
            if (!startActivitySafely(Intent(Settings.ACTION_CAST_SETTINGS))) toast("No cast settings available")
        },
        onScreenOffAudio = {
            closePanel()
            ioScope.launch {
                if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
                    delay(350L)
                    backend.runShell("input keyevent 223")
                    toast("Screen off. Audio keeps playing in apps that support it.")
                } else {
                    toast("Screen-off audio needs Shizuku")
                }
            }
        },
        onSoundEffects = {
            val fg = _fgPackage.value
            val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, fg ?: appContext.packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MOVIE)
            }
            closePanel()
            if (!startActivitySafely(intent)) toast("No sound effects panel found on this device")
        },
        onFloatCurrent = {
            val fg = _fgPackage.value
            if (fg == null) {
                showBanner("No app detected")
            } else {
                launchFloating(fg, VideoApps.label(appContext, fg))
            }
        },
        onRotationLock = { toggleRotationLock() },
        onFreeMemory = {
            ioScope.launch {
                val report = safetyNet.freeMemoryWithWhitelist(_fgPackage.value.orEmpty())
                val freed = (report.afterAvailMb - report.beforeAvailMb).coerceAtLeast(0)
                showBanner("Freed $freed MB, stopped ${report.stoppedCount} apps")
            }
        },
        onOpenAnyArena = {
            closePanel()
            startActivitySafely(
                Intent(appContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        },
        onBrightness = { value ->
            ioScope.launch { safetyNet.setSystemBrightness(value, lockManual = true) }
        },
        onVolume = { fraction ->
            val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, (fraction * max).roundToInt().coerceIn(0, max), 0)
        }
    )

    private fun launchFloating(pkg: String, title: String) {
        closePanel()
        val cfg = _settings.value
        ioScope.launch {
            preferences.updateSettings { c ->
                val next = (listOf(pkg) + c.recentWindowAppsCsv.orEmpty().split(',').filter { it.isNotBlank() && it != pkg })
                    .take(4).joinToString(",")
                c.copy(recentWindowAppsCsv = next)
            }
            val message = windows.launchFloatingApp(
                packageName = pkg,
                title = title,
                maxWindows = cfg.maxFloatingWindows,
                openNewWindow = false,
                afterPanelCloseDelayMs = 180L,
                allowFloatingForCurrentGame = true,
                reduceMotion = cfg.motionSpeed == ArenaMotionSpeed.OFF,
                preferredMode = cfg.floatingWindowMode,
                defaultPresetName = cfg.defaultWindowPresetName,
                useTaskbarTrampolineHack = cfg.taskbarFreeformHackEnabled,
                rememberPosition = cfg.rememberWindowPosition,
                rememberSize = cfg.rememberWindowSize
            )
            if (message.isNotBlank()) toast(message)
        }
    }

    private fun toggleRotationLock() {
        ioScope.launch {
            val resolver = appContext.contentResolver
            val auto = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 1
            val next = if (auto) 0 else 1
            val ok = if (Settings.System.canWrite(appContext)) {
                runCatching { Settings.System.putInt(resolver, Settings.System.ACCELEROMETER_ROTATION, next) }.isSuccess
            } else if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
                backend.runShell("settings put system accelerometer_rotation $next").isSuccess
            } else {
                false
            }
            showBanner(
                when {
                    !ok -> "Needs Shizuku or Modify system settings"
                    next == 0 -> "Rotation locked"
                    else -> "Auto-rotate on"
                }
            )
        }
    }
}
