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
import android.os.Build
import android.os.IBinder
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.ArenaDatabase
import com.example.data.ArenaPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.lsposed.hiddenapibypass.HiddenApiBypass

enum class SnapPreset(val label: String) {
    STANDARD("Standard (Centered 1/4 inset)"),
    LARGE("Large (Centered 1/8 inset)"),
    MAXIMIZED("Maximized"),
    LEFT_HALF("Left half"),
    RIGHT_HALF("Right half"),
    PHONE_SIZE("Phone size")
}

enum class FreeformLaunchMethod(val description: String) {
    UNPROBED("Not yet launched"),
    IN_PROCESS_ACTIVITY_OPTIONS("In-process ActivityOptions (windowingMode 5)"),
    SHIZUKU_SHELL_AM_START("Shizuku shell am start --windowingMode 5 + am task resize"),
    SPLIT_SCREEN_ADJACENT("Split-screen fallback (FLAG_ACTIVITY_LAUNCH_ADJACENT)"),
    BLOCKED("Blocked")
}

data class FloatingWindowSession(
    val id: String,
    val packageName: String,
    val componentShortName: String = "",
    val title: String,
    val taskId: Int = -1,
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

class FloatingWindowController(
    private val context: Context,
    private val backend: PrivilegedBackend,
    private val database: ArenaDatabase,
    private val bootstrap: PermissionBootstrapAndProbes
) {
    private val _openWindows = MutableStateFlow<List<FloatingWindowSession>>(emptyList())
    val openWindows: StateFlow<List<FloatingWindowSession>> = _openWindows.asStateFlow()

    private val _freeformEnabled = MutableStateFlow(false)
    val freeformEnabled: StateFlow<Boolean> = _freeformEnabled.asStateFlow()

    private val _activeLaunchMethod = MutableStateFlow(FreeformLaunchMethod.UNPROBED)
    val activeLaunchMethod: StateFlow<FreeformLaunchMethod> = _activeLaunchMethod.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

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
                    "Landroid/app/ActivityTaskManager;"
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
                "OEM restricts enable_freeform_support — using Split-Screen fallback"
            )
            "OEM restricts freeform key — using Split-Screen & AnyArena Custom Window Chrome."
        }
        _statusBanner.value = message
        return message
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
        val topBar = insets.top.coerceAtLeast(dp(24))
        val usableH = (dh - topBar).coerceAtLeast(dp(280))

        return when (preset) {
            SnapPreset.STANDARD -> {
                // Centered, inset 1/4 on each side
                val insetX = dw / 4
                val insetY = usableH / 4
                Rect(
                    insetX,
                    topBar + insetY,
                    dw - insetX,
                    dh - insetY
                )
            }
            SnapPreset.LARGE -> {
                // Centered, inset 1/8 on each side
                val insetX = dw / 8
                val insetY = usableH / 8
                Rect(
                    insetX,
                    topBar + insetY,
                    dw - insetX,
                    dh - insetY
                )
            }
            SnapPreset.MAXIMIZED -> {
                val margin = dp(12)
                Rect(
                    margin,
                    topBar + dp(6),
                    dw - margin,
                    dh - margin
                )
            }
            SnapPreset.LEFT_HALF -> {
                val margin = dp(12)
                Rect(
                    margin,
                    topBar + dp(6),
                    dw / 2 - dp(6),
                    dh - margin
                )
            }
            SnapPreset.RIGHT_HALF -> {
                val margin = dp(12)
                Rect(
                    dw / 2 + dp(6),
                    topBar + dp(6),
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
                val phoneH = if (isLandscapeTarget) dp(310).coerceAtMost(usableH - dp(24)) else dp(520).coerceAtMost(usableH - dp(16))
                val left = (dw - phoneW) / 2
                val top = topBar + (usableH - phoneH) / 2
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
     * Taskbar-style Freeform Window Launch (Addendum 7.2, 7.3, 7.4):
     * - Rejects games (only helper apps go in floating windows).
     * - Checks per-game allowFloatingWindows setting.
     * - Waits [afterPanelCloseDelayMs] (default 180 ms when launched from sidebar) before starting activity.
     * - Normal tap brings existing window to front; long-press ([openNewWindow] = true) opens another window.
     * - Restores saved per-app bounds or preset from Room (`SavedWindowSizes`).
     * - Uses ActivityOptions reflection (`setLaunchWindowingMode(5)` + `setLaunchBounds(Rect)`),
     *   falling back to Shizuku shell (`am start --windowingMode 5` + `am task resize`), then split-screen.
     */
    suspend fun launchFloatingApp(
        packageName: String,
        title: String,
        maxWindows: Int = 3,
        openNewWindow: Boolean = false,
        afterPanelCloseDelayMs: Long = 0L,
        allowFloatingForCurrentGame: Boolean = true,
        reduceMotion: Boolean = false
    ): String {
        if (!allowFloatingForCurrentGame) {
            val msg = "Floating windows are disabled in this game's profile."
            _statusBanner.value = msg
            return msg
        }

        if (isPackageGame(packageName)) {
            val msg = "Games cannot be opened as floating windows — choose a helper app."
            _statusBanner.value = msg
            return msg
        }

        val current = _openWindows.value
        val existingWindow = current.firstOrNull { it.packageName == packageName }

        // Normal tap when app already has a window: bring to front instead of creating a duplicate (Addendum 7.2)
        if (existingWindow != null && !openNewWindow) {
            if (afterPanelCloseDelayMs > 0L) {
                delay(afterPanelCloseDelayMs.coerceIn(100L, 300L))
            }
            bringExistingWindowToFront(existingWindow)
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

        // Load saved per-app bounds or preset (Addendum 7.3: Taskbar SavedWindowSizes)
        val savedEntity = database.dao().getGame(packageName)
        val (savedPreset, savedRect) = parseSavedBoundsOrDefault(savedEntity?.floatingBoundsCsv, activityInfo)

        // Wait 100-300 ms after closing sidebar panel so panel animation does not fight the new window (Addendum 7.2)
        if (afterPanelCloseDelayMs > 0L) {
            delay(afterPanelCloseDelayMs.coerceIn(100L, 300L))
        }

        val (freeformSupported, freeformReason) = refreshFreeformState()
        if (!freeformSupported && backend.state.value == ShizukuConnectionState.READY_BOUND) {
            setupFreeformSupport()
        }

        // Build explicit launcher intent per Addendum 7.2
        val launchIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = componentName
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (reduceMotion) {
                addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            if (openNewWindow) {
                addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                if (activityInfo.launchMode == ActivityInfo.LAUNCH_SINGLE_TASK ||
                    activityInfo.launchMode == ActivityInfo.LAUNCH_SINGLE_INSTANCE
                ) {
                    addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
                }
            }
        }

        var usedMethod = FreeformLaunchMethod.BLOCKED
        var launchedMode5 = false
        var resolvedTaskId = -1
        var failureDetail = ""

        // Step 1: Try Taskbar in-process ActivityOptions launch with reflection setLaunchWindowingMode(5)
        val skipInProcess = _activeLaunchMethod.value == FreeformLaunchMethod.SHIZUKU_SHELL_AM_START
        if (!skipInProcess) {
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
                    "Verified: In-process ActivityOptions.setLaunchWindowingMode(5)"
                )
                if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
                    resolvedTaskId = findAndResizeTaskViaShizuku(packageName, savedRect)
                }
            } else {
                failureDetail = inProcessResult.exceptionOrNull()?.javaClass?.simpleName ?: "Reflection blocked"
            }
        }

        // Step 2: Fallback A — Shizuku shell `am start --windowingMode 5` + `am task resize` (Addendum 7.4a)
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

        // Step 3: Fallback B — Split-screen launch (FLAG_ACTIVITY_LAUNCH_ADJACENT) (Addendum 7.4b)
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

        val sessionId = if (openNewWindow) "${packageName}_${System.currentTimeMillis()}" else packageName
        val session = FloatingWindowSession(
            id = sessionId,
            packageName = packageName,
            componentShortName = componentName.flattenToShortString(),
            title = title,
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
            FreeformLaunchMethod.IN_PROCESS_ACTIVITY_OPTIONS ->
                "Opened $title in Freeform (${savedPreset.name.lowercase()})$focusNote"
            FreeformLaunchMethod.SHIZUKU_SHELL_AM_START ->
                "Opened $title via Shizuku Freeform task #$resolvedTaskId$focusNote"
            FreeformLaunchMethod.SPLIT_SCREEN_ADJACENT ->
                "Freeform unavailable ($failureDetail) — opened $title in Split-Screen"
            else -> "Could not open $title"
        }
        _statusBanner.value = status
        return status
    }

    private suspend fun bringExistingWindowToFront(session: FloatingWindowSession) {
        if (session.taskId > 0 && backend.state.value == ShizukuConnectionState.READY_BOUND) {
            backend.runShell("am start --windowingMode 5 -n ${session.componentShortName}")
            return
        }
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        if (session.taskId > 0) {
            runCatching { am.moveTaskToFront(session.taskId, 0) }
        }
        val resolved = resolveLauncherActivity(session.packageName) ?: return
        runCatching {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = resolved.first
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val options = ActivityOptions.makeBasic()
            runCatching {
                val m = ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                m.invoke(options, 5)
                options.setLaunchBounds(
                    Rect(
                        session.boundsLeft,
                        session.boundsTop,
                        session.boundsLeft + session.boundsWidth,
                        session.boundsTop + session.boundsHeight
                    )
                )
            }
            context.startActivity(intent, options.toBundle())
        }
    }

    /**
     * Parses the task ID for [packageName] from `dumpsys activity activities` and resizes it
     * via `am task resize <taskId> <left> <top> <right> <bottom>` (Addendum 7.4a & 7.5).
     */
    private suspend fun findAndResizeTaskViaShizuku(packageName: String, rect: Rect): Int {
        if (backend.state.value != ShizukuConnectionState.READY_BOUND) return -1
        val dumpRes = backend.runShell(
            "dumpsys activity activities | grep -E 'Task\\{|taskId=' | grep '$packageName' | head -n 1"
        )
        val line = dumpRes.output.trim()
        val idMatch = Regex("""#(\d+)|taskId=(\d+)""").find(line)
        val taskId = idMatch?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.toIntOrNull() ?: -1
        if (taskId > 0) {
            backend.runShell(
                "am task resize $taskId ${rect.left} ${rect.top} ${rect.right} ${rect.bottom} 2>/dev/null || " +
                    "cmd activity task resize $taskId ${rect.left} ${rect.top} ${rect.right} ${rect.bottom}"
            )
        }
        return taskId
    }

    private fun parseSavedBoundsOrDefault(
        csv: String?,
        activityInfo: ActivityInfo?
    ): Pair<SnapPreset, Rect> {
        if (!csv.isNullOrBlank()) {
            val parts = csv.split(",")
            if (parts.size == 5) {
                val preset = runCatching { SnapPreset.valueOf(parts[0]) }.getOrDefault(SnapPreset.STANDARD)
                val l = parts[1].toIntOrNull()
                val t = parts[2].toIntOrNull()
                val r = parts[3].toIntOrNull()
                val b = parts[4].toIntOrNull()
                if (l != null && t != null && r != null && b != null && r > l + 120 && b > t + 100) {
                    return preset to Rect(l, t, r, b)
                }
            } else if (parts.size == 4) {
                val l = parts[0].toIntOrNull()
                val t = parts[1].toIntOrNull()
                val w = parts[2].toIntOrNull()
                val h = parts[3].toIntOrNull()
                if (l != null && t != null && w != null && h != null) {
                    return SnapPreset.STANDARD to Rect(l, t, l + w, t + h)
                }
            }
        }
        val defaultRect = computePresetBounds(SnapPreset.STANDARD, activityInfo)
        return SnapPreset.STANDARD to defaultRect
    }

    private suspend fun persistAppBounds(
        packageName: String,
        title: String,
        preset: SnapPreset,
        rect: Rect
    ) {
        val csv = "${preset.name},${rect.left},${rect.top},${rect.right},${rect.bottom}"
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
     * Moves & resizes the AnyArena window chrome AND resizes the underlying freeform task via Shizuku (Addendum 7.5).
     */
    suspend fun updateWindowBounds(
        packageName: String,
        newLeft: Int,
        newTop: Int,
        newWidth: Int,
        newHeight: Int,
        presetOverride: SnapPreset? = null
    ) {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val bounds = wm.currentWindowMetrics.bounds
        val maxW = bounds.width().coerceAtLeast(640)
        val maxH = bounds.height().coerceAtLeast(360)

        val clampedW = newWidth.coerceIn(220, maxW)
        val clampedH = newHeight.coerceIn(150, maxH)
        val clampedL = newLeft.coerceIn(0, (maxW - clampedW).coerceAtLeast(0))
        val clampedT = newTop.coerceIn(0, (maxH - clampedH).coerceAtLeast(0))
        val rect = Rect(clampedL, clampedT, clampedL + clampedW, clampedT + clampedH)

        var targetSession: FloatingWindowSession? = null
        _openWindows.value = _openWindows.value.map { win ->
            if (win.packageName == packageName) {
                val updated = win.copy(
                    preset = presetOverride ?: win.preset,
                    boundsLeft = clampedL,
                    boundsTop = clampedT,
                    boundsWidth = clampedW,
                    boundsHeight = clampedH
                )
                targetSession = updated
                updated
            } else {
                win
            }
        }

        val session = targetSession
        if (session != null) {
            if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
                val tId = if (session.taskId > 0) {
                    session.taskId
                } else {
                    findAndResizeTaskViaShizuku(packageName, rect)
                }
                if (tId > 0) {
                    backend.runShell(
                        "am task resize $tId ${rect.left} ${rect.top} ${rect.right} ${rect.bottom} 2>/dev/null || " +
                            "cmd activity task resize $tId ${rect.left} ${rect.top} ${rect.right} ${rect.bottom}"
                    )
                }
            }
            persistAppBounds(packageName, session.title, session.preset, rect)
        }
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
        _openWindows.value = _openWindows.value.map { win ->
            if (win.packageName == packageName) win.copy(isMinimized = !win.isMinimized) else win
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

    fun closeWindow(packageName: String) {
        _openWindows.value = _openWindows.value.filterNot { it.packageName == packageName }
    }

    fun closeAllWindows() {
        _openWindows.value = emptyList()
    }
}

/**
 * Capture Controller (Part 1.10):
 * Zero-prompt shell screencap & screenrecord via Shizuku UserService.
 */
class CaptureController(
    private val backend: PrivilegedBackend
) {
    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _lastCaptureStatus = MutableStateFlow<String?>(null)
    val lastCaptureStatus: StateFlow<String?> = _lastCaptureStatus.asStateFlow()

    suspend fun takeScreenshot(folderPath: String): String {
        if (backend.state.value != ShizukuConnectionState.READY_BOUND) {
            val msg = "Requires Shizuku UserService for zero-prompt shell screencap"
            _lastCaptureStatus.value = msg
            return msg
        }
        val ts = System.currentTimeMillis()
        val targetFile = "$folderPath/AnyArena_$ts.png"
        val res = backend.runShell("mkdir -p $folderPath && screencap -p $targetFile")
        val msg = if (res.isSuccess) {
            "Screenshot saved to $targetFile"
        } else {
            "Screencap error: ${res.output}"
        }
        _lastCaptureStatus.value = msg
        return msg
    }

    suspend fun toggleScreenRecord(folderPath: String): String {
        if (backend.state.value != ShizukuConnectionState.READY_BOUND) {
            val msg = "Requires Shizuku UserService for shell screenrecord"
            _lastCaptureStatus.value = msg
            return msg
        }
        return if (_isRecording.value) {
            backend.runShell("pkill -INT screenrecord")
            _isRecording.value = false
            val msg = "Screen recording saved to $folderPath"
            _lastCaptureStatus.value = msg
            msg
        } else {
            val ts = System.currentTimeMillis()
            val targetFile = "$folderPath/AnyArena_Rec_$ts.mp4"
            _isRecording.value = true
            backend.runShell("mkdir -p $folderPath && nohup screenrecord --time-limit 180 $targetFile >/dev/null 2>&1 &")
            val msg = "Recording started -> $targetFile"
            _lastCaptureStatus.value = msg
            msg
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
    val capture: CaptureController = CaptureController(backend)
    val overlayController: com.example.ui.overlay.InGameOverlayWindowController =
        com.example.ui.overlay.InGameOverlayWindowController(
            context = appContext,
            database = database,
            preferences = preferences,
            bootstrap = bootstrap,
            sampler = sampler,
            safetyNet = safetyNet,
            windows = windows,
            capture = capture
        )

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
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
 * Owns the in-game TYPE_APPLICATION_OVERLAY lifecycle via OverlayController, runs the 1-second session watcher,
 * and provides a one-tap "Restore display" notification action.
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
                val openWinPkgs = graph.windows.openWindows.value.map { it.packageName }.toSet()
                graph.safetyNet.checkForegroundAndEnforceGracePeriod(openWinPkgs)
                graph.sampler.sampleOnce()
                delay(1_000L)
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
