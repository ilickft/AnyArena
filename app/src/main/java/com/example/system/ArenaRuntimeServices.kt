/*
 * Freeform floating-window support check, launch options, and window bounds calculations
 * in FloatingWindowController are adapted from Taskbar by Braden Farmer (farmerbb/Taskbar):
 *
 * Copyright 2016 Braden Farmer
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Modifications for AnyArena (2026):
 * - Ported to Kotlin + Coroutines for minSdk 30 (removed legacy Android 7/8 invisible hack activity).
 * - Added HiddenApiBypass exemption for ActivityOptions.setLaunchWindowingMode(5).
 * - Added Shizuku shell fallback (`am start --windowingMode 5` + `am task resize`) and custom window chrome sync.
 * - Added per-app saved window preset & bounds persistence in Room.
 */

package com.example.system

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.ArenaDatabase
import com.example.data.ArenaPreferences
import com.example.data.FloatingWindowMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.hypot

enum class SnapPreset(val label: String) {
    PORTRAIT_PANEL("Left Portrait Panel (Default)"),
    STANDARD("Standard (Centered 1/4 inset)"),
    LARGE("Large (Centered 1/8 inset)"),
    MAXIMIZED("Maximized"),
    LEFT_HALF("Left half"),
    RIGHT_HALF("Right half"),
    PHONE_SIZE("Phone size (Centered)")
}

enum class FreeformLaunchMethod(val description: String) {
    UNPROBED("Not yet launched"),
    IN_PROCESS_ACTIVITY_OPTIONS("Taskbar ActivityOptions (windowingMode 5)"),
    TASKBAR_TRAMPOLINE_FREEFORM("Taskbar Trampoline Activity (windowingMode 5)"),
    SHIZUKU_SHELL_AM_START("Shizuku shell am start --windowingMode 5 + am task resize"),
    VIRTUAL_DISPLAY_CONTAINER("Android VirtualDisplay Container"),
    SPLIT_SCREEN_ADJACENT("Split-screen fallback (FLAG_ACTIVITY_LAUNCH_ADJACENT)"),
    BLOCKED("Blocked")
}

data class FloatingWindowSession(
    val id: String,
    val packageName: String,
    val componentShortName: String = "",
    val title: String,
    val windowMode: FloatingWindowMode = FloatingWindowMode.TASKBAR_FREEFORM,
    val taskId: Int = -1,
    val virtualDisplayId: Int = -1,
    val virtualDisplayStatus: String = "",
    val preset: SnapPreset = SnapPreset.STANDARD,
    val boundsLeft: Int = 120,
    val boundsTop: Int = 70,
    val boundsWidth: Int = 480,
    val boundsHeight: Int = 300,
    val opacity: Float = 0.96f,
    val pinnedOnTop: Boolean = true,
    val isMinimized: Boolean = false,
    val isFreeformMode5: Boolean = false,
    val launchMethod: FreeformLaunchMethod = FreeformLaunchMethod.IN_PROCESS_ACTIVITY_OPTIONS
)

/**
 * Transparent, zero-animation trampoline activity inspired by farmerbb/Taskbar's
 * DummyActivity / InvisibleActivityFreeform.
 *
 * Launching a freeform window from inside a real resizeable Activity context
 * ensures Android's WindowManager honours ActivityOptions.setLaunchWindowingMode(5)
 * and setLaunchBounds(Rect) even when triggered from a background overlay service.
 */
class TaskbarFreeformTrampolineActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        handleLaunchIntent(intent)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            handleLaunchIntent(intent)
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun handleLaunchIntent(trampolineIntent: Intent) {
        val pkg = trampolineIntent.getStringExtra(EXTRA_TARGET_PKG) ?: return
        val cls = trampolineIntent.getStringExtra(EXTRA_TARGET_CLS) ?: return
        val left = trampolineIntent.getIntExtra(EXTRA_BOUNDS_L, 120)
        val top = trampolineIntent.getIntExtra(EXTRA_BOUNDS_T, 70)
        val right = trampolineIntent.getIntExtra(EXTRA_BOUNDS_R, 720)
        val bottom = trampolineIntent.getIntExtra(EXTRA_BOUNDS_B, 420)
        val openNew = trampolineIntent.getBooleanExtra(EXTRA_OPEN_NEW, false)
        val reduceMotion = trampolineIntent.getBooleanExtra(EXTRA_REDUCE_MOTION, false)
        val isSingleTaskOrInstance = trampolineIntent.getBooleanExtra(EXTRA_SINGLE_TASK, false)

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                HiddenApiBypass.addHiddenApiExemptions(
                    "Landroid/app/ActivityOptions;",
                    "Landroid/app/ActivityTaskManager;"
                )
            }
            val targetIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = ComponentName(pkg, cls)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (reduceMotion) {
                    addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
                }
                if (openNew) {
                    addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                    if (isSingleTaskOrInstance) {
                        addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
                    }
                }
            }
            val options = ActivityOptions.makeBasic()
            val setModeMethod = ActivityOptions::class.java.getMethod(
                "setLaunchWindowingMode",
                Int::class.javaPrimitiveType
            )
            setModeMethod.isAccessible = true
            setModeMethod.invoke(options, 5) // WINDOWING_MODE_FREEFORM = 5
            options.setLaunchBounds(Rect(left, top, right, bottom))
            startActivity(targetIntent, options.toBundle())
        }
    }

    companion object {
        private const val EXTRA_TARGET_PKG = "extra_target_pkg"
        private const val EXTRA_TARGET_CLS = "extra_target_cls"
        private const val EXTRA_BOUNDS_L = "extra_bounds_l"
        private const val EXTRA_BOUNDS_T = "extra_bounds_t"
        private const val EXTRA_BOUNDS_R = "extra_bounds_r"
        private const val EXTRA_BOUNDS_B = "extra_bounds_b"
        private const val EXTRA_OPEN_NEW = "extra_open_new"
        private const val EXTRA_REDUCE_MOTION = "extra_reduce_motion"
        private const val EXTRA_SINGLE_TASK = "extra_single_task"

        fun createIntent(
            context: Context,
            componentName: ComponentName,
            bounds: Rect,
            openNewWindow: Boolean,
            reduceMotion: Boolean,
            isSingleTaskOrInstance: Boolean
        ): Intent {
            return Intent(context, TaskbarFreeformTrampolineActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                putExtra(EXTRA_TARGET_PKG, componentName.packageName)
                putExtra(EXTRA_TARGET_CLS, componentName.className)
                putExtra(EXTRA_BOUNDS_L, bounds.left)
                putExtra(EXTRA_BOUNDS_T, bounds.top)
                putExtra(EXTRA_BOUNDS_R, bounds.right)
                putExtra(EXTRA_BOUNDS_B, bounds.bottom)
                putExtra(EXTRA_OPEN_NEW, openNewWindow)
                putExtra(EXTRA_REDUCE_MOTION, reduceMotion)
                putExtra(EXTRA_SINGLE_TASK, isSingleTaskOrInstance)
            }
        }
    }
}

private class ActiveVirtualDisplayHolder(
    val sessionId: String,
    val packageName: String,
    val componentShortName: String,
    var virtualDisplay: VirtualDisplay,
    var surface: Surface,
    var widthPx: Int,
    var heightPx: Int,
    var densityDpi: Int,
    var appliedWidth: Int = widthPx,
    var appliedHeight: Int = heightPx
)

class FloatingWindowController(
    private val context: Context,
    private val backend: PrivilegedBackend,
    private val database: ArenaDatabase,
    private val bootstrap: PermissionBootstrapAndProbes
) {
    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _openWindows = MutableStateFlow<List<FloatingWindowSession>>(emptyList())
    val openWindows: StateFlow<List<FloatingWindowSession>> = _openWindows.asStateFlow()

    private val _freeformEnabled = MutableStateFlow(false)
    val freeformEnabled: StateFlow<Boolean> = _freeformEnabled.asStateFlow()

    private val _activeLaunchMethod = MutableStateFlow(FreeformLaunchMethod.UNPROBED)
    val activeLaunchMethod: StateFlow<FreeformLaunchMethod> = _activeLaunchMethod.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val virtualDisplays = ConcurrentHashMap<String, ActiveVirtualDisplayHolder>()

    /** One conflated resize queue per package: only the newest requested bounds are ever applied. */
    private val resizeWorkers = ConcurrentHashMap<String, Channel<Rect>>()
    private val persistJobs = ConcurrentHashMap<String, Job>()
    private val taskIdCache = ConcurrentHashMap<String, Int>()

    private var hasWarnedFocusPause = false
    private var hiddenApiExempted = false

    init {
        ensureHiddenApiExemption()
        refreshFreeformState()
    }

    private fun ensureHiddenApiExemption() {
        if (hiddenApiExempted) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                HiddenApiBypass.addHiddenApiExemptions(
                    "Landroid/app/ActivityOptions;",
                    "Landroid/app/ActivityTaskManager;",
                    "Landroid/hardware/input/InputManager;",
                    "Landroid/view/MotionEvent;"
                )
            }
            hiddenApiExempted = true
        }
    }

    fun refreshFreeformState(): Pair<Boolean, String> {
        val (supported, reason) = bootstrap.checkTaskbarFreeformSupport()
        _freeformEnabled.value = supported
        return supported to reason
    }

    /**
     * One-time Freeform setup through the Shizuku UserService backend (Addendum 7.1).
     * Sets both global and secure variants of enable_freeform_support + force_resizable_activities and reads back.
     */
    suspend fun setupFreeformSupport(): String {
        if (backend.state.value != ShizukuConnectionState.READY_BOUND) {
            val (ok, reason) = refreshFreeformState()
            val msg = if (ok) {
                "Freeform already enabled: $reason"
            } else {
                "Shizuku not active — $reason"
            }
            _statusBanner.value = msg
            return msg
        }
        val cmd = buildString {
            append("settings put global enable_freeform_support 1; ")
            append("settings put secure enable_freeform_support 1; ")
            append("settings put global force_resizable_activities 1; ")
            append("settings put global enable_non_resizable_multi_window 1; ")
            append("settings get global enable_freeform_support; ")
            append("settings get secure enable_freeform_support")
        }
        val res = backend.runShell(cmd)
        val verified = res.output.lines().any { it.trim() == "1" }
        refreshFreeformState()
        _freeformEnabled.value = verified || _freeformEnabled.value
        val message = if (_freeformEnabled.value) {
            bootstrap.updateFreeformCapability(
                true,
                "Freeform enabled (global & secure enable_freeform_support = 1)"
            )
            "Freeform support verified (global & secure = 1)."
        } else {
            bootstrap.updateFreeformCapability(
                false,
                "OEM restricts enable_freeform_support — Virtual Display or Split-Screen available"
            )
            "OEM restricts freeform key — use Virtual Display mode or Split-Screen."
        }
        _statusBanner.value = message
        return message
    }

    /** Re-clamps every floating window into the (possibly resized / rotated) display. */
    fun reclampAllWindows() {
        _openWindows.value.forEach { win ->
            adjustWindowBounds(win.packageName) { l, t, w, h -> intArrayOf(l, t, w, h) }
        }
    }

    /**
     * Drops sessions whose freeform task no longer exists, so only really open windows count toward the limit.
     * Needs Shizuku; without it nothing is pruned (we cannot tell).
     */
    suspend fun pruneClosedWindows() {
        if (backend.state.value != ShizukuConnectionState.READY_BOUND) return
        val freeform = _openWindows.value.filter { it.windowMode == FloatingWindowMode.TASKBAR_FREEFORM }
        if (freeform.isEmpty()) return
        val dump = backend.runShell("dumpsys activity activities | grep -F 'Task{'")
        if (!dump.isSuccess || dump.output.isBlank()) return
        val gone = freeform.filter { win ->
            !Regex("[:=]${Regex.escape(win.packageName)}[\\s}]").containsMatchIn(dump.output)
        }
        if (gone.isEmpty()) return
        val goneIds = gone.map { it.id }.toSet()
        gone.forEach { stopResizeWorker(it.packageName) }
        _openWindows.update { list -> list.filterNot { it.id in goneIds } }
    }

    /**
     * Checks if a package is a game (Addendum 7.3: Games are never opened as floating windows).
     */
    suspend fun isPackageGame(packageName: String): Boolean {
        val pm = context.packageManager
        val appInfo = runCatching { pm.getApplicationInfo(packageName, 0) }.getOrNull()
        val systemMarkedGame = appInfo != null && (
            appInfo.category == ApplicationInfo.CATEGORY_GAME ||
                (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
            )
        val dbEntry = database.dao().getGame(packageName)
        val inGameLibrary = dbEntry != null && !dbEntry.isHidden
        return systemMarkedGame || inGameLibrary
    }

    /**
     * Computes Taskbar window bounds from the real display size minus the status bar (Addendum 7.3).
     */
    fun computePresetBounds(preset: SnapPreset, targetActivityInfo: ActivityInfo? = null): Rect {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = wm.currentWindowMetrics
        val winBounds = metrics.bounds
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())
        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val dw = winBounds.width().coerceAtLeast(dp(640))
        val dh = winBounds.height().coerceAtLeast(dp(360))
        val topBar = (insets.top + dp(38)).coerceAtLeast(dp(44))
        val usableH = (dh - topBar).coerceAtLeast(dp(260))

        return when (preset) {
            SnapPreset.PORTRAIT_PANEL -> {
                // Tall portrait panel positioned cleanly on the left side of the screen (as shown in screenshot: ~27% width, ~84% height)
                val panelW = (dw * 0.27f).toInt().coerceIn(dp(260), dp(370))
                val panelH = (usableH * 0.88f).toInt().coerceIn(dp(260), (usableH - dp(10)).coerceAtLeast(dp(260)))
                val left = (dw * 0.048f).toInt().coerceAtLeast(dp(28))
                val top = (topBar + (usableH - panelH) / 2).coerceAtLeast(topBar)
                Rect(left, top, left + panelW, (top + panelH).coerceAtMost(dh - dp(10)))
            }
            SnapPreset.STANDARD -> {
                // Centered, inset 1/4 on each side (farmerbb/Taskbar standard size)
                val insetX = dw / 4
                val insetY = usableH / 5
                Rect(
                    insetX,
                    (topBar + insetY / 2).coerceAtLeast(topBar),
                    dw - insetX,
                    (dh - insetY / 2).coerceAtMost(dh - dp(12))
                )
            }
            SnapPreset.LARGE -> {
                // Centered, inset 1/8 on each side
                val insetX = dw / 8
                val insetY = usableH / 8
                Rect(
                    insetX,
                    (topBar + insetY / 2).coerceAtLeast(topBar),
                    dw - insetX,
                    (dh - insetY / 2).coerceAtMost(dh - dp(10))
                )
            }
            SnapPreset.MAXIMIZED -> {
                val margin = dp(12)
                Rect(
                    margin,
                    topBar,
                    dw - margin,
                    dh - margin
                )
            }
            SnapPreset.LEFT_HALF -> {
                val margin = dp(12)
                Rect(
                    margin,
                    topBar,
                    dw / 2 - dp(6),
                    dh - margin
                )
            }
            SnapPreset.RIGHT_HALF -> {
                val margin = dp(12)
                Rect(
                    dw / 2 + dp(6),
                    topBar,
                    dw - margin,
                    dh - margin
                )
            }
            SnapPreset.PHONE_SIZE -> {
                // Portrait or landscape chosen from target activity's declared screenOrientation
                val orientation = targetActivityInfo?.screenOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                val isLandscapeTarget = orientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE ||
                    orientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE ||
                    orientation == ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE ||
                    orientation == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE ||
                    orientation == ActivityInfo.SCREEN_ORIENTATION_FULL_USER

                val phoneW = if (isLandscapeTarget) dp(560).coerceAtMost(dw - dp(48)) else dp(320).coerceAtMost(dw / 2)
                val phoneH = if (isLandscapeTarget) dp(310).coerceAtMost(usableH - dp(16)) else dp(500).coerceAtMost(usableH - dp(12))
                val left = (dw - phoneW) / 2
                val top = (topBar + (usableH - phoneH) / 2).coerceAtLeast(topBar)
                Rect(left, top, left + phoneW, top + phoneH)
            }
        }
    }

    /**
     * Resolves the explicit launcher activity ComponentName and ActivityInfo for [packageName].
     */
    private fun resolveLauncherActivity(packageName: String): Pair<ComponentName, ActivityInfo>? {
        val pm = context.packageManager
        val queryIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setPackage(packageName)
        }
        val resolved = pm.queryIntentActivities(queryIntent, 0).firstOrNull()?.activityInfo
        if (resolved != null) {
            return ComponentName(resolved.packageName, resolved.name) to resolved
        }
        val fallbackIntent = pm.getLaunchIntentForPackage(packageName)
        val comp = fallbackIntent?.component
        if (comp != null) {
            val info = runCatching { pm.getActivityInfo(comp, 0) }.getOrNull()
            if (info != null) return comp to info
        }
        return null
    }

    /**
     * Launches a floating window in either:
     * 1. [FloatingWindowMode.TASKBAR_FREEFORM]: Native Android Freeform window (farmerbb/Taskbar style),
     *    using ActivityOptions.setLaunchWindowingMode(5) + setLaunchBounds(Rect), optional Taskbar
     *    trampoline activity, and Shizuku `am start --windowingMode 5` / `am task resize`.
     *    Never covers the app with an opaque box; only optionally docks a slim 34dp control pill above it.
     * 2. [FloatingWindowMode.VIRTUAL_DISPLAY]: In-overlay Android VirtualDisplay container (`DisplayManager.createVirtualDisplay`)
     *    where the target app is projected onto a live TextureView surface inside a movable, resizable overlay window.
     */
    suspend fun launchFloatingApp(
        packageName: String,
        title: String,
        maxWindows: Int = 3,
        openNewWindow: Boolean = false,
        afterPanelCloseDelayMs: Long = 0L,
        allowFloatingForCurrentGame: Boolean = true,
        reduceMotion: Boolean = false,
        preferredMode: FloatingWindowMode = FloatingWindowMode.TASKBAR_FREEFORM,
        defaultPresetName: String = "STANDARD",
        useTaskbarTrampolineHack: Boolean = true,
        rememberPosition: Boolean = true,
        rememberSize: Boolean = true
    ): String {
        if (!allowFloatingForCurrentGame) {
            val msg = "Floating windows are disabled in this game's profile."
            _statusBanner.value = msg
            return msg
        }

        // Closed windows must not count toward the limit (freeform windows can be closed from their own caption).
        pruneClosedWindows()

        val current = _openWindows.value
        val existingWindow = current.firstOrNull { it.packageName == packageName }

        // Normal tap when app already has a window: un-minimize and bring to front instead of creating a duplicate
        if (existingWindow != null && !openNewWindow) {
            if (afterPanelCloseDelayMs > 0L) {
                delay(afterPanelCloseDelayMs.coerceIn(100L, 300L))
            }
            if (existingWindow.isMinimized) {
                _openWindows.value = _openWindows.value.map { win ->
                    if (win.id == existingWindow.id) win.copy(isMinimized = false) else win
                }
            }
            if (existingWindow.windowMode == FloatingWindowMode.TASKBAR_FREEFORM) {
                bringExistingWindowToFront(existingWindow)
            } else {
                relaunchOnVirtualDisplay(existingWindow.id)
            }
            val msg = "Brought ${existingWindow.title} to front"
            _statusBanner.value = msg
            return msg
        }

        if (current.size >= maxWindows && existingWindow == null) {
            val msg = context.getString(R.string.windows_limit_reached)
            _statusBanner.value = msg
            return msg
        }

        val resolvedPair = resolveLauncherActivity(packageName)
        if (resolvedPair == null) {
            val msg = "Launch blocked: No MAIN/LAUNCHER activity found for $title"
            _statusBanner.value = msg
            return msg
        }
        val (componentName, activityInfo) = resolvedPair

        val fallbackPreset = runCatching { SnapPreset.valueOf(defaultPresetName) }.getOrDefault(SnapPreset.STANDARD)
        val savedEntity = database.dao().getGame(packageName)
        val (savedPreset, parsedRect) = parseSavedBoundsOrDefault(
            csv = savedEntity?.floatingBoundsCsv,
            activityInfo = activityInfo,
            defaultPreset = fallbackPreset
        )
        // "Remember position" and "Remember size" are independent: whatever is not remembered comes from the preset.
        val savedRect = if (savedEntity?.floatingBoundsCsv.isNullOrBlank()) {
            parsedRect
        } else if (!rememberPosition && !rememberSize) {
            computePresetBounds(fallbackPreset, activityInfo)
        } else {
            val presetRect = computePresetBounds(fallbackPreset, activityInfo)
            val w = if (rememberSize) parsedRect.width() else presetRect.width()
            val h = if (rememberSize) parsedRect.height() else presetRect.height()
            val l = if (rememberPosition) parsedRect.left else presetRect.left
            val t = if (rememberPosition) parsedRect.top else presetRect.top
            Rect(l, t, l + w, t + h)
        }

        if (afterPanelCloseDelayMs > 0L) {
            delay(afterPanelCloseDelayMs.coerceIn(100L, 300L))
        }

        val sessionId = if (openNewWindow) "${packageName}_${System.currentTimeMillis()}" else packageName

        // Branch 1: VIRTUAL DISPLAY MODE
        if (preferredMode == FloatingWindowMode.VIRTUAL_DISPLAY && DesktopModeDetector.isDesktopModeOn(context)) {
            // With "Force desktop mode" on, Android runs apps on secondary displays as freeform windows, so they can
            // never fill the virtual display. The mode stays disabled until it is switched off in Developer options.
            val msg = "Virtual display is disabled while Force desktop mode is on. Turn it off in Developer options."
            _statusBanner.value = msg
            return msg
        }
        if (preferredMode == FloatingWindowMode.VIRTUAL_DISPLAY) {
            val vdSession = FloatingWindowSession(
                id = sessionId,
                packageName = packageName,
                componentShortName = componentName.flattenToShortString(),
                title = title,
                windowMode = FloatingWindowMode.VIRTUAL_DISPLAY,
                taskId = -1,
                virtualDisplayId = -1,
                virtualDisplayStatus = "Initializing VirtualDisplay surface...",
                preset = savedPreset,
                boundsLeft = savedRect.left,
                boundsTop = savedRect.top,
                boundsWidth = savedRect.width(),
                boundsHeight = savedRect.height(),
                isFreeformMode5 = true,
                launchMethod = FreeformLaunchMethod.VIRTUAL_DISPLAY_CONTAINER
            )
            _openWindows.value = if (openNewWindow) {
                current + vdSession
            } else {
                current.filterNot { it.packageName == packageName } + vdSession
            }
            persistAppBounds(packageName, title, savedPreset, savedRect)
            val msg = "Opened $title in Virtual Display (${savedPreset.name.lowercase()})"
            _statusBanner.value = msg
            return msg
        }

        // Branch 2: TASKBAR STYLE (NATIVE FREEFORM MODE 5)
        val (freeformSupported, freeformReason) = refreshFreeformState()
        if (!freeformSupported && backend.state.value == ShizukuConnectionState.READY_BOUND) {
            setupFreeformSupport()
        }

        val isSingleTaskOrInstance = activityInfo.launchMode == ActivityInfo.LAUNCH_SINGLE_TASK ||
            activityInfo.launchMode == ActivityInfo.LAUNCH_SINGLE_INSTANCE

        val launchIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = componentName
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (reduceMotion) {
                addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            if (openNewWindow) {
                addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                if (isSingleTaskOrInstance) {
                    addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
                }
            }
        }

        var usedMethod = FreeformLaunchMethod.BLOCKED
        var launchedMode5 = false
        var resolvedTaskId = -1
        var failureDetail = ""

        // Step 1: Try Taskbar in-process ActivityOptions launch with reflection setLaunchWindowingMode(5) + setLaunchBounds(savedRect)
        ensureHiddenApiExemption()
        val inProcessResult = runCatching {
            val options = ActivityOptions.makeBasic()
            val setModeMethod = ActivityOptions::class.java.getMethod(
                "setLaunchWindowingMode",
                Int::class.javaPrimitiveType
            )
            setModeMethod.isAccessible = true
            setModeMethod.invoke(options, 5) // WINDOWING_MODE_FREEFORM = 5
            options.setLaunchBounds(savedRect)
            context.startActivity(launchIntent, options.toBundle())
        }
        if (inProcessResult.isSuccess) {
            launchedMode5 = true
            usedMethod = FreeformLaunchMethod.IN_PROCESS_ACTIVITY_OPTIONS
            _activeLaunchMethod.value = usedMethod
            bootstrap.updateFreeformCapability(
                true,
                "Verified: Taskbar ActivityOptions.setLaunchWindowingMode(5)"
            )
            if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
                resolvedTaskId = findAndResizeTaskViaShizuku(packageName, savedRect)
            }
        } else {
            failureDetail = inProcessResult.exceptionOrNull()?.javaClass?.simpleName ?: "Reflection blocked"
        }

        // Step 2: If direct service startActivity failed and Taskbar Freeform Hack is enabled, use TaskbarFreeformTrampolineActivity
        if (!launchedMode5 && useTaskbarTrampolineHack) {
            val trampolineRes = runCatching {
                val trampIntent = TaskbarFreeformTrampolineActivity.createIntent(
                    context = context,
                    componentName = componentName,
                    bounds = savedRect,
                    openNewWindow = openNewWindow,
                    reduceMotion = reduceMotion,
                    isSingleTaskOrInstance = isSingleTaskOrInstance
                )
                context.startActivity(trampIntent)
            }
            if (trampolineRes.isSuccess) {
                launchedMode5 = true
                usedMethod = FreeformLaunchMethod.TASKBAR_TRAMPOLINE_FREEFORM
                _activeLaunchMethod.value = usedMethod
                if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
                    delay(120L)
                    resolvedTaskId = findAndResizeTaskViaShizuku(packageName, savedRect)
                }
            }
        }

        // Step 3: Fallback A — Shizuku shell `am start --windowingMode 5` + `am task resize`
        if (!launchedMode5 && backend.state.value == ShizukuConnectionState.READY_BOUND) {
            val multiFlag = if (openNewWindow) "--activity-multiple-task " else ""
            val compStr = componentName.flattenToShortString()
            val startRes = backend.runShell("am start --windowingMode 5 ${multiFlag}-n $compStr")
            if (startRes.isSuccess && !startRes.output.contains("Error", ignoreCase = true)) {
                resolvedTaskId = findAndResizeTaskViaShizuku(packageName, savedRect)
                launchedMode5 = true
                usedMethod = FreeformLaunchMethod.SHIZUKU_SHELL_AM_START
                _activeLaunchMethod.value = usedMethod
                bootstrap.updateFreeformCapability(
                    true,
                    "Verified: Shizuku shell am start --windowingMode 5 + am task resize"
                )
            } else {
                failureDetail = "Shizuku am start rejected: ${startRes.output.lineSequence().firstOrNull() ?: "Error"}"
            }
        }

        // Step 4: Fallback B — Split-screen launch (FLAG_ACTIVITY_LAUNCH_ADJACENT)
        if (!launchedMode5) {
            val splitRes = runCatching {
                val adjacentIntent = Intent(launchIntent).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
                }
                context.startActivity(adjacentIntent)
            }
            if (splitRes.isSuccess) {
                usedMethod = FreeformLaunchMethod.SPLIT_SCREEN_ADJACENT
                bootstrap.updateFreeformCapability(
                    false,
                    "Freeform blocked ($failureDetail) — using Split-Screen adjacent fallback"
                )
            } else {
                usedMethod = FreeformLaunchMethod.BLOCKED
                val exactReason = if (!freeformSupported) {
                    freeformReason
                } else {
                    "Launch blocked ($failureDetail): ${splitRes.exceptionOrNull()?.message ?: "restricted by OS"}"
                }
                bootstrap.updateFreeformCapability(false, exactReason)
                _statusBanner.value = exactReason
                return exactReason
            }
        }

        val session = FloatingWindowSession(
            id = sessionId,
            packageName = packageName,
            componentShortName = componentName.flattenToShortString(),
            title = title,
            windowMode = FloatingWindowMode.TASKBAR_FREEFORM,
            taskId = resolvedTaskId,
            preset = savedPreset,
            boundsLeft = savedRect.left,
            boundsTop = savedRect.top,
            boundsWidth = savedRect.width(),
            boundsHeight = savedRect.height(),
            isFreeformMode5 = launchedMode5,
            launchMethod = usedMethod
        )
        _openWindows.value = if (openNewWindow) {
            current + session
        } else {
            current.filterNot { it.packageName == packageName } + session
        }

        persistAppBounds(packageName, title, savedPreset, savedRect)

        val focusNote = if (!hasWarnedFocusPause) {
            hasWarnedFocusPause = true
            " (Note: some games pause when a floating window takes input focus)"
        } else {
            ""
        }

        val status = when (usedMethod) {
            FreeformLaunchMethod.IN_PROCESS_ACTIVITY_OPTIONS,
            FreeformLaunchMethod.TASKBAR_TRAMPOLINE_FREEFORM ->
                "Opened $title in Taskbar Freeform (${savedPreset.name.lowercase()})$focusNote"
            FreeformLaunchMethod.SHIZUKU_SHELL_AM_START ->
                "Opened $title via Shizuku Freeform task #$resolvedTaskId$focusNote"
            FreeformLaunchMethod.SPLIT_SCREEN_ADJACENT ->
                "Freeform unavailable ($failureDetail) — opened $title in Split-Screen"
            else -> "Could not open $title"
        }
        _statusBanner.value = status
        return status
    }

    /**
     * Switches an open floating window between [FloatingWindowMode.TASKBAR_FREEFORM]
     * and [FloatingWindowMode.VIRTUAL_DISPLAY] live without losing its bounds.
     */
    suspend fun switchWindowMode(packageName: String, targetMode: FloatingWindowMode) {
        val win = _openWindows.value.firstOrNull { it.packageName == packageName } ?: return
        if (win.windowMode == targetMode) return

        if (targetMode == FloatingWindowMode.TASKBAR_FREEFORM) {
            releaseVirtualDisplayForSession(win.id)
            _openWindows.value = _openWindows.value.map {
                if (it.id == win.id) {
                    it.copy(
                        windowMode = FloatingWindowMode.TASKBAR_FREEFORM,
                        virtualDisplayId = -1,
                        virtualDisplayStatus = "",
                        isMinimized = false,
                        launchMethod = FreeformLaunchMethod.IN_PROCESS_ACTIVITY_OPTIONS
                    )
                } else {
                    it
                }
            }
            val updated = _openWindows.value.firstOrNull { it.id == win.id } ?: return
            bringExistingWindowToFront(updated)
            _statusBanner.value = "Switched ${win.title} to Taskbar Style (Native Freeform)"
        } else {
            _openWindows.value = _openWindows.value.map {
                if (it.id == win.id) {
                    it.copy(
                        windowMode = FloatingWindowMode.VIRTUAL_DISPLAY,
                        isMinimized = false,
                        virtualDisplayStatus = "Creating VirtualDisplay surface...",
                        launchMethod = FreeformLaunchMethod.VIRTUAL_DISPLAY_CONTAINER
                    )
                } else {
                    it
                }
            }
            _statusBanner.value = "Switched ${win.title} to Virtual Display Container"
        }
    }

    /**
     * Called when the `TextureView` inside a `VIRTUAL_DISPLAY` overlay window has a ready [Surface].
     * Creates an Android [VirtualDisplay] via [DisplayManager.createVirtualDisplay] and launches
     * the target activity onto its `displayId`.
     */
    fun attachVirtualDisplaySurface(
        sessionId: String,
        packageName: String,
        componentShortName: String,
        surface: Surface,
        widthPx: Int,
        heightPx: Int
    ) {
        val safeW = widthPx.coerceAtLeast(240)
        val safeH = heightPx.coerceAtLeast(160)
        // "Normal Android" logical size: ~411dp wide in portrait, ~840dp in landscape, so apps lay out like on a
        // regular phone / tablet and fill the whole virtual display instead of scaling a desktop-sized layout.
        val targetWidthDp = if (safeW >= safeH) 840f else 411f
        val dpi = (safeW * 160f / targetWidthDp).toInt().coerceIn(120, 640)
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

        val existing = virtualDisplays[sessionId]
        if (existing != null) {
            existing.surface = surface
            existing.widthPx = safeW
            existing.heightPx = safeH
            runCatching {
                existing.virtualDisplay.surface = surface
                existing.virtualDisplay.resize(safeW, safeH, dpi)
            }
            existing.appliedWidth = safeW
            existing.appliedHeight = safeH
            return
        }

        val vdName = "AnyArenaVD_${packageName.substringAfterLast('.').take(10)}"
        val flagsPublic = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
        val vd = runCatching {
            dm.createVirtualDisplay(vdName, safeW, safeH, dpi, surface, flagsPublic)
        }.getOrElse {
            runCatching {
                dm.createVirtualDisplay(
                    vdName,
                    safeW,
                    safeH,
                    dpi,
                    surface,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                )
            }.getOrNull()
        }

        if (vd == null) {
            updateVirtualDisplaySessionStatus(
                sessionId = sessionId,
                displayId = -1,
                status = "VirtualDisplay creation blocked by ROM — tap Freeform to pop out"
            )
            return
        }

        val displayId = vd.display?.displayId ?: -1
        virtualDisplays[sessionId] = ActiveVirtualDisplayHolder(
            sessionId = sessionId,
            packageName = packageName,
            componentShortName = componentShortName,
            virtualDisplay = vd,
            surface = surface,
            widthPx = safeW,
            heightPx = safeH,
            densityDpi = dpi
        )
        updateVirtualDisplaySessionStatus(
            sessionId = sessionId,
            displayId = displayId,
            status = "Display #$displayId active (${safeW}×${safeH})"
        )
        controllerScope.launch {
            launchActivityOntoVirtualDisplay(sessionId, packageName, componentShortName, displayId)
        }
    }

    private val vdResizeJobs = ConcurrentHashMap<String, Job>()

    /**
     * The TextureView reports a size on every drag frame. Resizing the VirtualDisplay each time makes the hosted app
     * relayout constantly (black / stretched glitches), so the view just scales the last frame while dragging and
     * the display is resized once, shortly after the size settles.
     */
    fun resizeVirtualDisplaySurface(sessionId: String, widthPx: Int, heightPx: Int) {
        val holder = virtualDisplays[sessionId] ?: return
        val safeW = widthPx.coerceAtLeast(240)
        val safeH = heightPx.coerceAtLeast(160)
        holder.widthPx = safeW
        holder.heightPx = safeH
        vdResizeJobs.remove(sessionId)?.cancel()
        vdResizeJobs[sessionId] = controllerScope.launch {
            delay(150L)
            if (holder.appliedWidth != safeW || holder.appliedHeight != safeH) {
                runCatching { holder.virtualDisplay.resize(safeW, safeH, holder.densityDpi) }
                holder.appliedWidth = safeW
                holder.appliedHeight = safeH
            }
        }
    }

    fun detachVirtualDisplaySurface(sessionId: String) {
        // Keep VirtualDisplay alive across surface size adjustments; full release happens on closeWindow
        val holder = virtualDisplays[sessionId] ?: return
        runCatching { holder.virtualDisplay.surface = null }
    }

    private fun releaseVirtualDisplayForSession(sessionId: String) {
        vdResizeJobs.remove(sessionId)?.cancel()
        val holder = virtualDisplays.remove(sessionId) ?: return
        runCatching { holder.virtualDisplay.release() }
        runCatching { holder.surface.release() }
    }

    fun relaunchOnVirtualDisplay(sessionId: String) {
        val holder = virtualDisplays[sessionId] ?: return
        val dispId = holder.virtualDisplay.display?.displayId ?: return
        controllerScope.launch {
            launchActivityOntoVirtualDisplay(
                sessionId = sessionId,
                packageName = holder.packageName,
                componentShortName = holder.componentShortName,
                displayId = dispId
            )
        }
    }

    private suspend fun launchActivityOntoVirtualDisplay(
        sessionId: String,
        packageName: String,
        componentShortName: String,
        displayId: Int
    ) {
        if (displayId <= 0) return
        val resolved = resolveLauncherActivity(packageName)
        val compName = resolved?.first
        val compStr = componentShortName.ifBlank { compName?.flattenToShortString() ?: packageName }

        var projectedOk = false
        var detail = ""

        // 1. Prefer Shizuku shell `am start --display <displayId>` because shell UID 2000 can embed any activity onto a VirtualDisplay
        if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
            val res = backend.runShell(
                "am start --display $displayId --windowingMode 1 -n $compStr 2>&1 || am start --display $displayId -n $compStr 2>&1"
            )
            if (res.isSuccess && !res.output.contains("SecurityException", ignoreCase = true) &&
                !res.output.contains("Error:", ignoreCase = true)
            ) {
                projectedOk = true
                detail = "Projected via Shizuku onto VirtualDisplay #$displayId"
            } else {
                detail = res.output.lineSequence().firstOrNull { it.isNotBlank() } ?: "Shizuku display launch warning"
            }
        }

        // 2. Also attempt in-process ActivityOptions.setLaunchDisplayId(displayId)
        if (!projectedOk && compName != null) {
            ensureHiddenApiExemption()
            val inProc = runCatching {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    component = compName
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                }
                val options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId)
                context.startActivity(intent, options.toBundle())
            }
            if (inProc.isSuccess) {
                projectedOk = true
                detail = "Projected onto VirtualDisplay #$displayId"
            } else {
                val errMsg = inProc.exceptionOrNull()?.message ?: "Activity embedding restricted"
                detail = if (backend.state.value != ShizukuConnectionState.READY_BOUND) {
                    "Bind Shizuku to project non-embeddable apps, or tap Freeform button (↗)"
                } else {
                    "OEM restricts VirtualDisplay embedding ($errMsg) — tap Freeform (↗)"
                }
            }
        }

        updateVirtualDisplaySessionStatus(
            sessionId = sessionId,
            displayId = displayId,
            status = detail
        )
    }

    private fun updateVirtualDisplaySessionStatus(sessionId: String, displayId: Int, status: String) {
        _openWindows.value = _openWindows.value.map { win ->
            if (win.id == sessionId) {
                win.copy(
                    virtualDisplayId = if (displayId > 0) displayId else win.virtualDisplayId,
                    virtualDisplayStatus = status
                )
            } else {
                win
            }
        }
    }

    /**
     * Forwards touch events from the VirtualDisplay `TextureView` to the underlying virtual display ID.
     * Uses reflection `MotionEvent.setDisplayId` + `InputManager.injectInputEvent` when permitted,
     * and falls back to Shizuku `input -d <displayId> tap/swipe` on gesture completion.
     */
    private val inputExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "arena-vd-input").apply { isDaemon = true }
    }

    fun forwardTouchToVirtualDisplay(
        sessionId: String,
        rawEvent: MotionEvent,
        downX: Float,
        downY: Float,
        downTimeMs: Long
    ) {
        val holder = virtualDisplays[sessionId] ?: return
        val displayId = holder.virtualDisplay.display?.displayId ?: return
        if (displayId <= 0) return
        if (backend.state.value != ShizukuConnectionState.READY_BOUND) return

        // Only the primary pointer is forwarded; secondary pointer events would break the single-pointer stream.
        val action = when (rawEvent.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> rawEvent.actionMasked
            else -> return
        }
        // View pixels -> virtual display pixels (they only differ briefly while a resize is being applied).
        val sx = if (holder.widthPx > 0) holder.appliedWidth.toFloat() / holder.widthPx else 1f
        val sy = if (holder.heightPx > 0) holder.appliedHeight.toFloat() / holder.heightPx else 1f
        val x = (rawEvent.x * sx).coerceIn(0f, holder.appliedWidth.toFloat())
        val y = (rawEvent.y * sy).coerceIn(0f, holder.appliedHeight.toFloat())
        val downTime = rawEvent.downTime
        val eventTime = rawEvent.eventTime
        // Single thread keeps DOWN / MOVE / UP strictly ordered without blocking the UI thread on the binder call.
        inputExecutor.execute {
            backend.injectMotion(displayId, action, x, y, downTime, eventTime)
        }
    }

    fun sendKeyToVirtualDisplay(sessionId: String, keyCode: Int) {
        val holder = virtualDisplays[sessionId] ?: return
        val displayId = holder.virtualDisplay.display?.displayId ?: return
        if (displayId <= 0 || backend.state.value != ShizukuConnectionState.READY_BOUND) return
        controllerScope.launch {
            backend.runShell("input -d $displayId keyevent $keyCode")
        }
    }

    suspend fun bringExistingWindowToFront(session: FloatingWindowSession) {
        val rect = Rect(
            session.boundsLeft,
            session.boundsTop,
            session.boundsLeft + session.boundsWidth,
            session.boundsTop + session.boundsHeight
        )
        if (backend.state.value == ShizukuConnectionState.READY_BOUND && session.componentShortName.isNotBlank()) {
            enqueueTaskResize(session.packageName, rect)
            backend.runShell("am start --windowingMode 5 -n ${session.componentShortName}")
            enqueueTaskResize(session.packageName, rect)
            return
        }
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        if (session.taskId > 0) {
            runCatching { am.moveTaskToFront(session.taskId, 0) }
        }
        val resolved = resolveLauncherActivity(session.packageName) ?: return
        ensureHiddenApiExemption()
        runCatching {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = resolved.first
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val options = ActivityOptions.makeBasic()
            runCatching {
                val m = ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                m.isAccessible = true
                m.invoke(options, 5)
                options.setLaunchBounds(rect)
            }
            context.startActivity(intent, options.toBundle())
        }
    }

    private fun resizeCommand(taskId: Int, r: Rect): String =
        // `cmd` is a native binary (~tens of ms); `am` boots a Java process every call (~200+ ms) so it is only a fallback.
        "cmd activity task resize $taskId ${r.left} ${r.top} ${r.right} ${r.bottom} 2>&1 || " +
            "am task resize $taskId ${r.left} ${r.top} ${r.right} ${r.bottom} 2>&1"

    /**
     * Finds the freeform task of [packageName] from `dumpsys activity activities`.
     * Matches the package exactly, prefers a task that is in freeform mode, then the newest task id.
     * Retries because the task does not exist yet right after startActivity().
     */
    private suspend fun resolveTaskId(packageName: String, attempts: Int = 1, intervalMs: Long = 0L): Int {
        if (backend.state.value != ShizukuConnectionState.READY_BOUND) return -1
        val pkgRegex = Regex("""[:=]${Regex.escape(packageName)}[\s}]""")
        val idRegex = Regex("""#(\d+)""")
        repeat(attempts.coerceAtLeast(1)) { attempt ->
            val dump = backend.runShell("dumpsys activity activities | grep -F 'Task{' | grep -F '$packageName'")
            val candidates = dump.output.lineSequence()
                .filter { it.contains("Task{") && pkgRegex.containsMatchIn(it) }
                .mapNotNull { line ->
                    val id = idRegex.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
                    id to line.contains("mode=freeform")
                }
                .toList()
            val best = candidates.filter { it.second }.maxByOrNull { it.first }
                ?: candidates.maxByOrNull { it.first }
            if (best != null) return best.first
            if (attempt < attempts - 1) delay(intervalMs)
        }
        return -1
    }

    private fun setSessionTaskId(packageName: String, taskId: Int) {
        _openWindows.update { list ->
            list.map { if (it.packageName == packageName && it.taskId != taskId) it.copy(taskId = taskId) else it }
        }
    }

    /** Resolves the task (with retries, used right after launch) and applies [rect] to it. */
    private suspend fun findAndResizeTaskViaShizuku(packageName: String, rect: Rect): Int {
        if (backend.state.value != ShizukuConnectionState.READY_BOUND) return -1
        val taskId = resolveTaskId(packageName, attempts = 8, intervalMs = 120L)
        if (taskId > 0) {
            taskIdCache[packageName] = taskId
            backend.runShell(resizeCommand(taskId, rect))
        }
        return taskId
    }

    /** Queues [rect] for the task of [packageName]; if a newer rect arrives first, the older one is dropped. */
    private fun enqueueTaskResize(packageName: String, rect: Rect) {
        if (backend.state.value != ShizukuConnectionState.READY_BOUND) return
        val channel = resizeWorkers.computeIfAbsent(packageName) {
            val c = Channel<Rect>(Channel.CONFLATED)
            controllerScope.launch { runResizeWorker(packageName, c) }
            c
        }
        channel.trySend(Rect(rect))
    }

    private suspend fun runResizeWorker(packageName: String, channel: Channel<Rect>) {
        var lastW = -1
        var lastH = -1
        for (rect in channel) {
            var taskId = taskIdCache[packageName]
                ?: _openWindows.value.firstOrNull { it.packageName == packageName }?.taskId?.takeIf { it > 0 }
                ?: -1
            if (taskId <= 0) {
                taskId = resolveTaskId(packageName, attempts = 4, intervalMs = 100L)
                if (taskId > 0) {
                    taskIdCache[packageName] = taskId
                    setSessionTaskId(packageName, taskId)
                }
            }
            if (taskId <= 0) continue
            val res = backend.runShell(resizeCommand(taskId, rect))
            if (!res.isSuccess || res.output.contains("Error", ignoreCase = true) ||
                res.output.contains("Exception", ignoreCase = true)
            ) {
                // Stale task id (task was closed or recreated): resolve it again on the next request.
                taskIdCache.remove(packageName)
            }
            val sizeChanged = rect.width() != lastW || rect.height() != lastH
            lastW = rect.width()
            lastH = rect.height()
            // Pure moves never relayout the app, so they can run much faster than real resizes.
            delay(if (sizeChanged) 45L else 8L)
        }
    }

    private fun stopResizeWorker(packageName: String) {
        resizeWorkers.remove(packageName)?.close()
        persistJobs.remove(packageName)?.cancel()
        taskIdCache.remove(packageName)
    }

    private fun schedulePersistBounds(packageName: String, title: String, preset: SnapPreset, rect: Rect) {
        persistJobs.remove(packageName)?.cancel()
        persistJobs[packageName] = controllerScope.launch {
            delay(350L)
            persistAppBounds(packageName, title, preset, rect)
        }
    }

    /** "L" while the display is landscape, "P" in portrait. */
    private fun orientationTag(): String {
        val b = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).currentWindowMetrics.bounds
        return if (b.width() > b.height()) "L" else "P"
    }

    private fun parseSavedBoundsOrDefault(
        csv: String?,
        activityInfo: ActivityInfo?,
        defaultPreset: SnapPreset = SnapPreset.STANDARD
    ): Pair<SnapPreset, Rect> {
        if (!csv.isNullOrBlank()) {
            val parts = csv.split(",")
            // Saved window geometry from another screen orientation would put the window off-screen: ignore it.
            if (parts.size == 6 && parts[5] != orientationTag()) {
                return defaultPreset to computePresetBounds(defaultPreset, activityInfo)
            }
            if (parts.size == 5 || parts.size == 6) {
                val preset = runCatching { SnapPreset.valueOf(parts[0]) }.getOrDefault(defaultPreset)
                val l = parts[1].toIntOrNull()
                val t = parts[2].toIntOrNull()
                val r = parts[3].toIntOrNull()
                val b = parts[4].toIntOrNull()
                if (l != null && t != null && r != null && b != null && r > l + 160 && b > t + 120) {
                    return preset to Rect(l, t, r, b)
                }
            } else if (parts.size == 4) {
                val l = parts[0].toIntOrNull()
                val t = parts[1].toIntOrNull()
                val w = parts[2].toIntOrNull()
                val h = parts[3].toIntOrNull()
                if (l != null && t != null && w != null && h != null && w > 160 && h > 120) {
                    return defaultPreset to Rect(l, t, l + w, t + h)
                }
            }
        }
        val defaultRect = computePresetBounds(defaultPreset, activityInfo)
        return defaultPreset to defaultRect
    }

    private suspend fun persistAppBounds(
        packageName: String,
        title: String,
        preset: SnapPreset,
        rect: Rect
    ) {
        val csv = "${preset.name},${rect.left},${rect.top},${rect.right},${rect.bottom},${orientationTag()}"
        val existing = database.dao().getGame(packageName)
        if (existing != null) {
            database.dao().upsertGame(existing.copy(floatingBoundsCsv = csv))
        } else {
            database.dao().upsertGame(
                com.example.data.GameEntity(
                    packageName = packageName,
                    title = title,
                    isHidden = true,
                    floatingBoundsCsv = csv
                )
            )
        }
    }

    /**
     * Sets absolute bounds. Kept for presets / restore; drag gestures should use [adjustWindowBounds].
     */
    suspend fun updateWindowBounds(
        packageName: String,
        newLeft: Int,
        newTop: Int,
        newWidth: Int,
        newHeight: Int,
        presetOverride: SnapPreset? = null
    ) {
        adjustWindowBounds(packageName, presetOverride) { _, _, _, _ ->
            intArrayOf(newLeft, newTop, newWidth, newHeight)
        }
    }

    /**
     * Atomically derives new bounds from the CURRENT bounds (no stale snapshots, so no lost drag deltas),
     * publishes them to the overlay immediately and queues a single conflated resize for the real task.
     * Never blocks: safe to call for every touch event.
     */
    fun adjustWindowBounds(
        packageName: String,
        presetOverride: SnapPreset? = null,
        transform: (left: Int, top: Int, width: Int, height: Int) -> IntArray
    ) {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val bounds = wm.currentWindowMetrics.bounds
        val maxW = bounds.width().coerceAtLeast(640)
        val maxH = bounds.height().coerceAtLeast(360)

        var updatedSession: FloatingWindowSession? = null
        _openWindows.update { list ->
            list.map { win ->
                if (win.packageName != packageName) return@map win
                val t = transform(win.boundsLeft, win.boundsTop, win.boundsWidth, win.boundsHeight)
                val w = t[2].coerceIn(240, maxW)
                val h = t[3].coerceIn(160, maxH)
                val l = t[0].coerceIn(0, (maxW - w).coerceAtLeast(0))
                val tp = t[1].coerceIn(0, (maxH - h).coerceAtLeast(0))
                win.copy(
                    preset = presetOverride ?: win.preset,
                    boundsLeft = l,
                    boundsTop = tp,
                    boundsWidth = w,
                    boundsHeight = h
                ).also { updatedSession = it }
            }
        }

        val session = updatedSession ?: return
        val rect = Rect(
            session.boundsLeft,
            session.boundsTop,
            session.boundsLeft + session.boundsWidth,
            session.boundsTop + session.boundsHeight
        )
        if (session.windowMode == FloatingWindowMode.VIRTUAL_DISPLAY) {
            // The hosted TextureView reports its real size and drives the (debounced) display resize.
        } else if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
            // While minimized the task is parked off-screen; it is moved back on restore.
            if (!session.isMinimized) enqueueTaskResize(packageName, rect)
        } else if (presetOverride != null) {
            // Re-apply bounds via ActivityOptions.setLaunchBounds when no Shizuku is available
            controllerScope.launch { bringExistingWindowToFront(session) }
        }
        schedulePersistBounds(packageName, session.title, session.preset, rect)
    }

    suspend fun applySnapPreset(packageName: String, preset: SnapPreset) {
        val info = resolveLauncherActivity(packageName)?.second
        val rect = computePresetBounds(preset, info)
        updateWindowBounds(
            packageName = packageName,
            newLeft = rect.left,
            newTop = rect.top,
            newWidth = rect.width(),
            newHeight = rect.height(),
            presetOverride = preset
        )
    }

    fun toggleMinimize(packageName: String) {
        var changed: FloatingWindowSession? = null
        _openWindows.update { list ->
            list.map { win ->
                if (win.packageName == packageName) {
                    win.copy(isMinimized = !win.isMinimized).also { changed = it }
                } else {
                    win
                }
            }
        }
        val session = changed ?: return
        if (session.windowMode != FloatingWindowMode.TASKBAR_FREEFORM) return
        if (session.isMinimized) {
            // Remember where the window was so it reopens exactly there (when "remember position / size" is on).
            controllerScope.launch {
                persistAppBounds(
                    session.packageName, session.title, session.preset,
                    Rect(session.boundsLeft, session.boundsTop, session.boundsLeft + session.boundsWidth, session.boundsTop + session.boundsHeight)
                )
            }
            // Real freeform task must disappear too, otherwise the app stays visible next to its minimized bubble.
            if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
                val screen = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).currentWindowMetrics.bounds
                val l = screen.width() - 1
                val t = screen.height() - 1
                enqueueTaskResize(packageName, Rect(l, t, l + session.boundsWidth, t + session.boundsHeight))
            }
        } else {
            controllerScope.launch { bringExistingWindowToFront(session) }
        }
    }

    fun updateWindowOpacity(packageName: String, opacity: Float) {
        _openWindows.value = _openWindows.value.map { win ->
            if (win.packageName == packageName) win.copy(opacity = opacity.coerceIn(0.4f, 1f)) else win
        }
    }

    fun togglePinOnTop(packageName: String) {
        _openWindows.value = _openWindows.value.map { win ->
            if (win.packageName == packageName) win.copy(pinnedOnTop = !win.pinnedOnTop) else win
        }
    }

    fun closeWindow(packageName: String, activeGamePackage: String? = null) {
        val toRemove = _openWindows.value.filter { it.packageName == packageName }
        _openWindows.value = _openWindows.value.filterNot { it.packageName == packageName }
        stopResizeWorker(packageName)

        controllerScope.launch {
            // A released VirtualDisplay moves its tasks to the main display (the app would pop up fullscreen), so the
            // app is stopped first and the display is released afterwards. Same for native freeform windows.
            if (backend.state.value == ShizukuConnectionState.READY_BOUND && toRemove.isNotEmpty()) {
                backend.runShell("am force-stop $packageName 2>/dev/null || true")
                if (toRemove.any { it.windowMode == FloatingWindowMode.VIRTUAL_DISPLAY }) delay(250L)
            }
            toRemove.forEach { win -> releaseVirtualDisplayForSession(win.id) }
            if (!activeGamePackage.isNullOrBlank()) {
                runCatching {
                    val launchIntent = context.packageManager.getLaunchIntentForPackage(activeGamePackage)?.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    if (launchIntent != null) {
                        context.startActivity(launchIntent)
                    }
                }
            }
        }
    }

    fun closeAllWindows() {
        val all = _openWindows.value
        _openWindows.value = emptyList()
        all.forEach { stopResizeWorker(it.packageName) }
        controllerScope.launch {
            if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
                all.filter { it.windowMode == FloatingWindowMode.VIRTUAL_DISPLAY }.forEach {
                    backend.runShell("am force-stop ${it.packageName} 2>/dev/null || true")
                }
                if (all.any { it.windowMode == FloatingWindowMode.VIRTUAL_DISPLAY }) delay(250L)
            }
            all.forEach { releaseVirtualDisplayForSession(it.id) }
        }
    }
}

/**
 * Capture Controller: zero-prompt shell `screencap` / `screenrecord` through the Shizuku user service.
 *
 * Recording is verified instead of assumed: the recorder PID is captured, checked a moment after start, the real
 * process state drives [isRecording], recordings longer than screenrecord's 3 minute cap roll over into numbered
 * parts automatically, and every file is registered with MediaStore so it shows up in the gallery.
 */
class CaptureController(
    private val backend: PrivilegedBackend,
    private val appContext: Context? = null
) {
    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _lastCaptureStatus = MutableStateFlow<String?>(null)
    val lastCaptureStatus: StateFlow<String?> = _lastCaptureStatus.asStateFlow()

    @Volatile
    private var currentBase: String? = null

    /** Recording options mirrored from the launcher settings (engine, fps, bitrate, resolution, sound). */
    @Volatile
    var recorderMode: com.example.data.RecorderMode = com.example.data.RecorderMode.NORMAL
    @Volatile var recFps: Int = 60
    @Volatile var recBitrateMbps: Int = 16
    @Volatile var recScalePercent: Int = 100
    @Volatile var recAudio: com.example.data.RecordAudioSource = com.example.data.RecordAudioSource.SYSTEM

    @Volatile
    private var usingShellEngine = false
    @Volatile
    private var shellEnginePath: String? = null

    private companion object {
        const val STOP_FLAG = "/data/local/tmp/anyarena_rec.stop"
        const val ERR_LOG = "/data/local/tmp/anyarena_rec.log"
        const val DEFAULT_PICTURES = "/sdcard/Pictures/AnyArena"
        const val DEFAULT_MOVIES = "/sdcard/Movies/AnyArena"
        const val SEGMENT_SECONDS = 170
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    /** Folder from settings -> a real filesystem path (content:// or blank values fall back to defaults). */
    private fun resolveFolder(raw: String, video: Boolean): String {
        val cleaned = raw.trim().trimEnd('/')
        val usable = cleaned.startsWith("/") && !cleaned.contains("..")
        val base = if (usable) cleaned else DEFAULT_PICTURES
        // Videos belong in Movies, not next to screenshots, when the user kept the default folder.
        return if (video && base == DEFAULT_PICTURES) DEFAULT_MOVIES else base
    }

    private suspend fun isScreenrecordRunning(): Boolean {
        val res = backend.runShell("pidof screenrecord")
        return res.isSuccess && res.output.trim().any { it.isDigit() }
    }

    private fun publish(paths: List<String>) {
        val ctx = appContext ?: return
        if (paths.isEmpty()) return
        runCatching {
            android.media.MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null, null)
        }
    }

    private fun friendly(path: String): String =
        path.removePrefix("/sdcard/").removePrefix("/storage/emulated/0/")

    /** Re-reads the real recorder state so the UI can never get stuck on a recording that is not running. */
    suspend fun refreshRecordingState() {
        if (backend.state.value != ShizukuConnectionState.READY_BOUND) return
        if (usingShellEngine) {
            val stillRunning = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { backend.isShellRecording() }
            if (!stillRunning) usingShellEngine = false
            _isRecording.value = stillRunning
            return
        }
        if (ScreenRecorderService.state.value.recording) {
            _isRecording.value = true
            return
        }
        if (usingProjection) {
            usingProjection = false
            _isRecording.value = false
            return
        }
        val running = isScreenrecordRunning()
        if (_isRecording.value && !running) finishRecording()
        _isRecording.value = running
    }

    suspend fun takeScreenshot(folderPath: String): String {
        if (backend.state.value != ShizukuConnectionState.READY_BOUND) {
            val msg = "Screenshots need Shizuku"
            _lastCaptureStatus.value = msg
            return msg
        }
        val folder = resolveFolder(folderPath, video = false)
        val target = "$folder/AnyArena_${System.currentTimeMillis()}.png"
        val res = backend.runShell("mkdir -p ${shellQuote(folder)} && screencap -p ${shellQuote(target)} && ls ${shellQuote(target)}")
        val msg = if (res.isSuccess) {
            publish(listOf(target))
            "Screenshot saved: ${friendly(target)}"
        } else {
            "Screenshot failed: ${res.output.lines().lastOrNull { it.isNotBlank() } ?: "unknown error"}"
        }
        _lastCaptureStatus.value = msg
        return msg
    }

    suspend fun toggleScreenRecord(folderPath: String): String {
        if (backend.state.value != ShizukuConnectionState.READY_BOUND) {
            val msg = "Screen recording needs Shizuku"
            _lastCaptureStatus.value = msg
            return msg
        }
        refreshRecordingState()
        val msg = if (_isRecording.value) stopRecording() else startRecording(folderPath)
        _lastCaptureStatus.value = msg
        return msg
    }

    @Volatile
    private var usingProjection = false

    /**
     * Preferred path: MediaProjection recorder (sound, fps / bitrate / resolution settings). The screen-capture grant is
     * given silently through Shizuku. If it cannot start, the old shell recorder is used as a fallback.
     */
    /** scrcpy-style engine: runs in the shell process, does not use MediaProjection. */
    private suspend fun startScrcpyEngine(folderPath: String): String {
        val folder = resolveFolder(folderPath, video = true)
        val path = "$folder/AnyArena_Rec_${System.currentTimeMillis()}.mp4"
        val audioMode = when (recAudio) {
            com.example.data.RecordAudioSource.OFF -> 0
            com.example.data.RecordAudioSource.SYSTEM -> 1
            com.example.data.RecordAudioSource.MIC -> 2
            com.example.data.RecordAudioSource.BOTH -> 3
        }
        val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            backend.startShellRecording(path, recScalePercent, recFps, recBitrateMbps, audioMode)
        }
        return if (res == "OK") {
            usingShellEngine = true
            shellEnginePath = path
            _isRecording.value = true
            "Recording started (scrcpy style)"
        } else {
            _isRecording.value = false
            "Scrcpy-style recording failed: ${res.removePrefix("ERROR:")}"
        }
    }

    private suspend fun stopScrcpyEngine(): String {
        val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { backend.stopShellRecording() }
        usingShellEngine = false
        _isRecording.value = false
        val path = shellEnginePath
        shellEnginePath = null
        return if (res.startsWith("OK:")) {
            val saved = res.removePrefix("OK:")
            publish(listOf(saved))
            "Recording saved: ${friendly(saved)}"
        } else {
            "Recording stopped: ${res.removePrefix("ERROR:")}" + if (path != null) "" else ""
        }
    }

    private suspend fun startRecording(folderPath: String): String {
        if (recorderMode == com.example.data.RecorderMode.SCRCPY) return startScrcpyEngine(folderPath)
        val ctx = appContext ?: return startShellRecording(folderPath)
        val pkg = ctx.packageName
        backend.runShell(
            "appops set $pkg PROJECT_MEDIA allow; pm grant $pkg android.permission.RECORD_AUDIO; " +
                "appops set $pkg RECORD_AUDIO allow"
        )
        ScreenRecorderService.publishMessage("")
        val launched = runCatching {
            ctx.startActivity(
                android.content.Intent(ctx, RecordPermissionActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION)
            )
        }.isSuccess
        if (launched) {
            var waited = 0
            while (waited < 6_000 && !ScreenRecorderService.state.value.recording) {
                kotlinx.coroutines.delay(200L)
                waited += 200
                val err = ScreenRecorderService.state.value.message
                if (!err.isNullOrBlank() && err.startsWith("Recording failed")) return err
            }
            if (ScreenRecorderService.state.value.recording) {
                usingProjection = true
                _isRecording.value = true
                return "Recording started"
            }
        }
        // Fallback: shell screenrecord (no sound)
        return startShellRecording(folderPath)
    }

    private suspend fun startShellRecording(folderPath: String): String {
        val folder = resolveFolder(folderPath, video = true)
        val base = "$folder/AnyArena_Rec_${System.currentTimeMillis()}"
        currentBase = base
        // The script records numbered parts back to back (screenrecord stops by itself after 3 minutes) until the
        // stop flag appears, and reports failures into a log file we can show to the user.
        val script = """
            mkdir -p ${shellQuote(folder)} || exit 1
            rm -f $STOP_FLAG $ERR_LOG
            (
              n=1
              while [ ! -f $STOP_FLAG ]; do
                screenrecord --bit-rate 16000000 --time-limit $SEGMENT_SECONDS ${shellQuote(base)}_p${'$'}n.mp4 >> $ERR_LOG 2>&1
                [ ${'$'}? -ne 0 ] && [ ! -f $STOP_FLAG ] && break
                n=${'$'}((n+1))
              done
            ) >/dev/null 2>&1 &
            echo started
        """.trimIndent()
        val launch = backend.runShell(script)
        if (!launch.isSuccess) {
            _isRecording.value = false
            return "Could not start recording: ${launch.output.lines().lastOrNull { it.isNotBlank() } ?: "shell error"}"
        }
        kotlinx.coroutines.delay(1_200L)
        if (!isScreenrecordRunning()) {
            _isRecording.value = false
            val err = backend.runShell("tail -n 3 $ERR_LOG 2>/dev/null").output.trim()
            return "Recording failed to start" + if (err.isNotBlank()) ": ${err.lines().last()}" else ""
        }
        _isRecording.value = true
        return "Recording started (saving to ${friendly(folder)})"
    }

    private suspend fun stopRecording(): String {
        if (usingShellEngine) return stopScrcpyEngine()
        if (usingProjection || ScreenRecorderService.state.value.recording) {
            val ctx = appContext
            if (ctx != null) {
                runCatching {
                    ctx.startService(
                        android.content.Intent(ctx, ScreenRecorderService::class.java).setAction(ScreenRecorderService.ACTION_STOP)
                    )
                }
                var waited = 0
                while (waited < 8_000 && ScreenRecorderService.state.value.recording) {
                    kotlinx.coroutines.delay(200L)
                    waited += 200
                }
            }
            usingProjection = false
            _isRecording.value = false
            return ScreenRecorderService.state.value.message ?: "Recording stopped"
        }
        backend.runShell("touch $STOP_FLAG; pkill -INT -x screenrecord || killall -2 screenrecord")
        // screenrecord needs a moment after SIGINT to finalise the mp4 (moov atom).
        var waited = 0
        while (waited < 6_000 && isScreenrecordRunning()) {
            kotlinx.coroutines.delay(250L)
            waited += 250
        }
        if (isScreenrecordRunning()) {
            backend.runShell("pkill -KILL -x screenrecord")
        }
        return finishRecording()
    }

    private suspend fun finishRecording(): String {
        _isRecording.value = false
        val base = currentBase
        currentBase = null
        backend.runShell("rm -f $STOP_FLAG")
        if (base == null) return "Recording stopped"
        val folder = base.substringBeforeLast('/')
        val prefix = base.substringAfterLast('/')
        val listing = backend.runShell("ls ${shellQuote(folder)} | grep -F ${shellQuote(prefix)}")
        val files = listing.output.lines().map { it.trim() }.filter { it.endsWith(".mp4") }.map { "$folder/$it" }
        if (files.isEmpty()) return "Recording stopped but no file was written"
        publish(files)
        return if (files.size == 1) {
            "Recording saved: ${friendly(files[0])}"
        } else {
            "Recording saved in ${files.size} parts: ${friendly(folder)}"
        }
    }
}

/**
 * Process-wide singleton dependency graph so MainActivity, ArenaService, OverlayController,
 * RestoreDisplayTileService, and SafetyBootReceiver share the exact same backend, preferences,
 * floating windows, and safety net.
 */
class ArenaRuntimeGraph private constructor(context: Context) {
    private val appContext = context.applicationContext
    val database: ArenaDatabase = ArenaDatabase.getInstance(appContext)
    val preferences: ArenaPreferences = ArenaPreferences(appContext)
    val backend: ShizukuPrivilegedBackend = ShizukuPrivilegedBackend(appContext)
    val bootstrap: PermissionBootstrapAndProbes = PermissionBootstrapAndProbes(appContext, backend)
    val sampler: HardwareMetricsSampler = HardwareMetricsSampler(appContext, backend)
    val safetyNet: SafetyNetAndSessionEngine = SafetyNetAndSessionEngine(appContext, preferences, database, backend)
    val windows: FloatingWindowController = FloatingWindowController(appContext, backend, database, bootstrap)
    val capture: CaptureController = CaptureController(backend, appContext)
    val overlayController: com.example.ui.overlay.InGameOverlayWindowController =
        com.example.ui.overlay.InGameOverlayWindowController(
            context = appContext,
            database = database,
            preferences = preferences,
            bootstrap = bootstrap,
            sampler = sampler,
            safetyNet = safetyNet,
            windows = windows,
            capture = capture,
            backend = backend
        )

    val alwaysOnController: com.example.ui.overlay.AlwaysOnSidebarController =
        com.example.ui.overlay.AlwaysOnSidebarController(
            context = appContext,
            preferences = preferences,
            database = database,
            safetyNet = safetyNet,
            windows = windows,
            capture = capture,
            backend = backend
        )

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var autoDetectGames = true

    init {
        InstalledPackages.register(appContext)
        // Display size / density / rotation changes (wm size, font scale, fold, rotation): keep everything in place.
        val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        displayManager.registerDisplayListener(object : android.hardware.display.DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId != android.view.Display.DEFAULT_DISPLAY) return
                windows.reclampAllWindows()
                overlayController.onDisplayChanged()
                alwaysOnController.onDisplayChanged()
            }
        }, android.os.Handler(android.os.Looper.getMainLooper()))
        bgScope.launch {
            preferences.settingsFlow.collect { cfg ->
                safetyNet.nativeWidth = cfg.nativeWidth
                safetyNet.nativeHeight = cfg.nativeHeight
                safetyNet.nativeDensity = cfg.nativeDensity
                com.example.ui.theme.ArenaUiScale.factor = cfg.uiScale.factor
                safetyNet.applyGameMode = cfg.applyGameModeOnLaunch
                safetyNet.lockRotationToGame = cfg.lockRotationToGameOrientation
                autoDetectGames = cfg.autoDetectLibraryGames
                capture.recorderMode = cfg.recorderMode
                capture.recFps = cfg.recFps
                capture.recBitrateMbps = cfg.recBitrateMbps
                capture.recScalePercent = cfg.recResolutionPercent
                capture.recAudio = cfg.recAudioSource
            }
        }
    }

    @Volatile
    private var cachedLibraryGamesMap: Map<String, String> = emptyMap()

    @Volatile
    private var cachedProfilesMap: Map<String, com.example.data.ProfileEntity> = emptyMap()

    init {
        bgScope.launch {
            database.dao().observeVisibleGames().collect { games ->
                cachedLibraryGamesMap = games.associate { it.packageName to it.title }
            }
        }
        bgScope.launch {
            database.dao().observeAllProfiles().collect { profiles ->
                cachedProfilesMap = profiles.associateBy { it.packageName }
            }
        }
        // Eco-friendly background game launch watcher:
        // When AnyArena is in the background and no game is active, checks every 3.5s (only while screen is ON)
        // whether a listed library game was launched from the launcher. If so, uses Shizuku to re-grant any
        // missing permission in the background and immediately activates the game session and In-Game Sidebar!
        bgScope.launch {
            while (isActive) {
                if (autoDetectGames &&
                    safetyNet.activeSessionPackage.value == null &&
                    !safetyNet.isAnyArenaInForeground.value &&
                    cachedLibraryGamesMap.isNotEmpty()
                ) {
                    safetyNet.checkAndAutoStartLibraryGameFromBackground(
                        libraryGamesMap = cachedLibraryGamesMap,
                        profilesMap = cachedProfilesMap,
                        bootstrap = bootstrap
                    )
                }
                delay(3_500L)
            }
        }

        backend.onBinderReadyCallback = {
            bgScope.launch {
                val snap = preferences.getSnapshotImmediate()
                if (snap.hasActiveOverride && safetyNet.activeSessionPackage.value == null) {
                    safetyNet.restoreAllNow("Recovered lingering snapshot on Shizuku binder connect")
                }
                bootstrap.probeDeviceCapabilities()
            }
        }
        backend.onBinderLostCallback = {
            bgScope.launch {
                bootstrap.checkAllPermissionsNow()
                bootstrap.probeDeviceCapabilities()
            }
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: ArenaRuntimeGraph? = null

        fun get(context: Context): ArenaRuntimeGraph {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ArenaRuntimeGraph(context).also { INSTANCE = it }
            }
        }
    }
}

/**
 * Foreground Service (specialUse) alive only while a game session is active (Part 1.1, 1.5 & Addendum 6.1).
 * Owns the in-game TYPE_APPLICATION_OVERLAY lifecycle via OverlayController, runs the session watcher,
 * and stops itself immediately when no game session is active to save CPU, RAM, and battery.
 */
class ArenaService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watcherJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val graph = ArenaRuntimeGraph.get(applicationContext)
        if (intent?.action == ACTION_RESTORE_NOW) {
            serviceScope.launch {
                graph.overlayController.hideAndDestroyOverlays()
                if (graph.preferences.settingsFlow.let { true }) {
                    graph.windows.closeAllWindows()
                }
                graph.safetyNet.restoreAllNow("Notification Restore Action")
                stopSelf()
            }
            return START_NOT_STICKY
        }

        val gameTitle = intent?.getStringExtra(EXTRA_GAME_TITLE) ?: getString(R.string.app_name)
        startForegroundWithNotification(gameTitle)
        graph.overlayController.ensureObservingSession()
        startWatcherLoop()
        return START_STICKY
    }

    private fun startWatcherLoop() {
        if (watcherJob?.isActive == true) return
        val graph = ArenaRuntimeGraph.get(applicationContext)
        watcherJob = serviceScope.launch {
            while (isActive) {
                // Eco-friendly: if no game session is active in background, stop tracking and stop service immediately
                if (graph.safetyNet.activeSessionPackage.value == null) {
                    graph.sampler.stopFpsCounter()
                    graph.sampler.fpsTargetPackage = null
                    stopSelf()
                    break
                }
                val openWinPkgs = graph.windows.openWindows.value.map { it.packageName }.toSet()
                graph.safetyNet.checkForegroundAndEnforceGracePeriod(openWinPkgs)
                val needsLiveMetrics = graph.safetyNet.isInGameOverlayVisible.value &&
                    (graph.overlayController.hudVisible.value || graph.overlayController.isPanelOpen.value)
                if (needsLiveMetrics) {
                    graph.sampler.fpsTargetPackage = graph.safetyNet.activeSessionPackage.value
                    graph.sampler.latencyEndpoint = graph.overlayController.currentLatencyEndpoint()
                    graph.sampler.sampleOnce(probeLatency = true)
                    val intervalSec = graph.overlayController.currentHudSampleIntervalSec().coerceIn(1, 2)
                    delay(intervalSec * 1000L)
                } else {
                    delay(2_000L)
                }
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val graph = ArenaRuntimeGraph.get(applicationContext)
        serviceScope.launch {
            graph.overlayController.hideAndDestroyOverlays()
            graph.safetyNet.restoreAllNow("Task removed safety restore")
        }
    }

    override fun onDestroy() {
        watcherJob?.cancel()
        ArenaRuntimeGraph.get(applicationContext).overlayController.hideAndDestroyOverlays()
        super.onDestroy()
    }

    private fun startForegroundWithNotification(gameTitle: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "anyarena_session_channel"
        val channel = NotificationChannel(
            channelId,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val restoreIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ArenaService::class.java).apply { action = ACTION_RESTORE_NOW },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_stat_arena)
            .setContentTitle("${getString(R.string.notif_active_title)} • $gameTitle")
            .setContentText(getString(R.string.notif_active_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(
                R.drawable.ic_qs_restore,
                getString(R.string.qs_restore_display),
                restoreIntent
            )
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIF_ID,
                    notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIF_ID, notification)
            }
        }
    }

    companion object {
        private const val NOTIF_ID = 9001
        private const val ACTION_RESTORE_NOW = "com.example.action.RESTORE_NOW"
        private const val EXTRA_GAME_TITLE = "extra_game_title"

        fun startOrUpdate(context: Context, gameTitle: String) {
            runCatching {
                val intent = Intent(context, ArenaService::class.java).apply {
                    putExtra(EXTRA_GAME_TITLE, gameTitle)
                }
                context.startForegroundService(intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, ArenaService::class.java))
            }
        }
    }
}
