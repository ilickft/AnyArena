package com.example.system

import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.ArenaDatabase
import com.example.data.ArenaPreferences
import com.example.data.ProfileEntity
import com.example.data.SessionEntity
import com.example.data.SystemRestoreSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class MemoryBoostReport(
    val beforeAvailMb: Long,
    val afterAvailMb: Long,
    val stoppedCount: Int
)

/**
 * SafetyNet & Session Engine (Part 1.5):
 * Records every system setting BEFORE changing it in DataStore (`SystemRestoreSnapshot`),
 * applies per-game or global profiles in <400ms, monitors foreground game with a 4s grace period,
 * and guarantees crash-safe display/setting restoration across all 8 restore triggers.
 */
class SafetyNetAndSessionEngine(
    private val context: Context,
    private val preferences: ArenaPreferences,
    private val database: ArenaDatabase,
    private val backend: PrivilegedBackend
) {
    private val mutex = Mutex()
    private val _activeSessionPackage = MutableStateFlow<String?>(null)
    val activeSessionPackage: StateFlow<String?> = _activeSessionPackage.asStateFlow()

    private val _activeSessionStartMs = MutableStateFlow(0L)
    val activeSessionStartMs: StateFlow<Long> = _activeSessionStartMs.asStateFlow()

    /**
     * Addendum 6.1: True ONLY while a game from the library is the foreground app (active session),
     * OR while a floating window opened from that game is on top.
     * False on the launcher, in AnyArena itself, and in any non-library app.
     */
    private val _isInGameOverlayVisible = MutableStateFlow(false)
    val isInGameOverlayVisible: StateFlow<Boolean> = _isInGameOverlayVisible.asStateFlow()

    /** True while the always-on sidebar (non-game apps) is showing; lets floating window chrome work outside games. */
    private val _isAlwaysOnVisible = MutableStateFlow(false)
    val isAlwaysOnVisible: StateFlow<Boolean> = _isAlwaysOnVisible.asStateFlow()

    fun setAlwaysOnVisible(visible: Boolean) {
        _isAlwaysOnVisible.value = visible
    }

    /** Foreground package without touching session state (used by the always-on sidebar). */
    suspend fun peekForegroundPackage(): String? {
        val pkg = detectForegroundPackage()
        if (pkg != null) _currentForegroundPackage.value = pkg
        return pkg
    }

    private val _currentForegroundPackage = MutableStateFlow<String?>(null)
    val currentForegroundPackage: StateFlow<String?> = _currentForegroundPackage.asStateFlow()

    private val _isAnyArenaInForeground = MutableStateFlow(false)
    val isAnyArenaInForeground: StateFlow<Boolean> = _isAnyArenaInForeground.asStateFlow()

    private val _lastStatusMessage = MutableStateFlow<String?>(null)
    val lastStatusMessage: StateFlow<String?> = _lastStatusMessage.asStateFlow()

    private var wifiLock: WifiManager.WifiLock? = null
    private var outsideGameSinceMs: Long = 0L

    /**
     * Called from MainActivity.onResume / onPause so in-game overlays (Sidebar handle, panel, Live Stats HUD)
     * are strictly hidden whenever AnyArena itself is on screen, and immediately visible when transitioning
     * into the active game session.
     */
    fun setAnyArenaInForeground(inForeground: Boolean) {
        _isAnyArenaInForeground.value = inForeground
        if (inForeground) {
            _isInGameOverlayVisible.value = false
        } else if (_activeSessionPackage.value != null) {
            _isInGameOverlayVisible.value = true
            outsideGameSinceMs = 0L
        }
    }

    /**
     * Ensures that if a previous build left a lingering `wm size` or `wm density` override when no session
     * is active, the device is immediately restored to Native resolution and density.
     */
    suspend fun resetStaleDisplayOverridesOnStartup() = mutex.withLock {
        val snap = preferences.getSnapshotImmediate()
        if (!snap.hasActiveOverride && backend.state.value == ShizukuConnectionState.READY_BOUND) {
            val wmOut = backend.runShell("wm size && wm density").output
            if (wmOut.contains("Override size:", ignoreCase = true) ||
                wmOut.contains("Override density:", ignoreCase = true)
            ) {
                backend.runShell("wm size reset; wm density reset")
            }
        }
    }

    /**
     * Snapshot current display & system settings into DataStore BEFORE applying any tweak,
     * then apply the profile (including reverting to Native / default when a setting is turned OFF).
     */
    suspend fun startSessionAndApplyProfile(
        packageName: String,
        gameTitle: String,
        profile: ProfileEntity
    ): Boolean = mutex.withLock {
        val existingSnap = preferences.getSnapshotImmediate()
        val snap = if (!existingSnap.hasActiveOverride) {
            val captured = captureOriginalSnapshot(packageName)
            preferences.saveSnapshot(captured)
            captured
        } else {
            existingSnap
        }

        val shizukuReady = backend.state.value == ShizukuConnectionState.READY_BOUND
        val commands = mutableListOf<String>()

        // 1. Resolution & Density (wm size / wm density) — "OFF" restores Native resolution & density
        if (shizukuReady) {
            if (profile.resolutionPreset != "OFF") {
                val sizePart = profile.resolutionPreset.substringBefore("@")
                val densityPart = profile.resolutionPreset.substringAfter("@", "")
                if (sizePart.contains("x")) {
                    commands.add("wm size $sizePart")
                }
                if (densityPart.isNotBlank()) {
                    commands.add("wm density $densityPart")
                }
            } else {
                // Native: only reset when an override really exists. A blind `wm size reset` reconfigures the
                // display (and delays the launch) even when nothing was changed.
                if (nativeWidth > 0 && nativeHeight > 0) {
                    commands.add("if ! wm size | grep -q '${nativeWidth}x$nativeHeight'; then ${nativeSizeCommand()}; fi")
                } else {
                    commands.add("if wm size | grep -q Override; then wm size reset; fi")
                }
                if (nativeDensity > 0) {
                    commands.add("if ! wm density | grep -q '$nativeDensity'; then ${nativeDensityCommand()}; fi")
                } else {
                    commands.add("if wm density | grep -q Override; then wm density reset; fi")
                }
            }
        }

        // 2. Android Game Mode & Downscale & FPS cap (Android 12+ / 13+)
        if (shizukuReady && applyGameMode && Build.VERSION.SDK_INT >= 31) {
            val modeNum = profile.gameMode.coerceIn(1, 3)
            val fpsPart = if (Build.VERSION.SDK_INT >= 33 && profile.fpsCap > 0) ",fps=${profile.fpsCap}" else ""
            val downscaleStr = String.format(java.util.Locale.US, "%.2f", profile.downscaleFactor)
            commands.add("device_config put game_overlay $packageName mode=$modeNum,downscaleFactor=$downscaleStr$fpsPart")
            commands.add("cmd game mode $modeNum $packageName")
        }

        // 3. Refresh-rate lock (0 = Auto / restore original)
        val cr = context.contentResolver
        if (profile.refreshRateLockHz > 0) {
            val hz = profile.refreshRateLockHz
            if (Settings.System.canWrite(context)) {
                runCatching {
                    Settings.System.putFloat(cr, "peak_refresh_rate", hz.toFloat())
                    Settings.System.putFloat(cr, "min_refresh_rate", hz.toFloat())
                }
            } else if (shizukuReady) {
                commands.add("settings put system peak_refresh_rate $hz.0")
                commands.add("settings put system min_refresh_rate $hz.0")
            }
        } else {
            if (snap.originalPeakRefreshRate.isNotBlank()) {
                if (Settings.System.canWrite(context)) {
                    runCatching { Settings.System.putString(cr, "peak_refresh_rate", snap.originalPeakRefreshRate) }
                } else if (shizukuReady) {
                    commands.add("settings put system peak_refresh_rate ${snap.originalPeakRefreshRate}")
                }
            }
            if (snap.originalMinRefreshRate.isNotBlank()) {
                if (Settings.System.canWrite(context)) {
                    runCatching { Settings.System.putString(cr, "min_refresh_rate", snap.originalMinRefreshRate) }
                } else if (shizukuReady) {
                    commands.add("settings put system min_refresh_rate ${snap.originalMinRefreshRate}")
                }
            }
        }

        // 4. Focus controls (DND, Heads-Up suppression, Rotation lock, Brightness lock)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (profile.dndEnabled) {
            if (nm.isNotificationPolicyAccessGranted) {
                runCatching { nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY) }
            } else if (shizukuReady) {
                commands.add("cmd notification set_dnd priority")
            }
        } else {
            if (nm.isNotificationPolicyAccessGranted) {
                val targetFilter = if (snap.originalInterruptionFilter != -1) {
                    snap.originalInterruptionFilter
                } else {
                    NotificationManager.INTERRUPTION_FILTER_ALL
                }
                runCatching { nm.setInterruptionFilter(targetFilter) }
            } else if (shizukuReady) {
                commands.add("cmd notification set_dnd off")
            }
        }

        if (shizukuReady) {
            if (profile.suppressHeadsUp) {
                commands.add("settings put global heads_up_notifications_enabled 0")
            } else {
                val origHeadsUp = if (snap.originalHeadsUpEnabled != -1) snap.originalHeadsUpEnabled else 1
                commands.add("settings put global heads_up_notifications_enabled $origHeadsUp")
            }
        }

        if (profile.rotationLockLandscape) {
            if (Settings.System.canWrite(context)) {
                runCatching { Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0) }
            } else if (shizukuReady) {
                commands.add("settings put system accelerometer_rotation 0")
            }
        } else {
            val origRot = if (snap.originalAccelerometerRotation != -1) snap.originalAccelerometerRotation else 1
            if (Settings.System.canWrite(context)) {
                runCatching { Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, origRot) }
            } else if (shizukuReady) {
                commands.add("settings put system accelerometer_rotation $origRot")
            }
        }

        if (profile.brightnessLock) {
            if (Settings.System.canWrite(context)) {
                runCatching {
                    Settings.System.putInt(
                        cr,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                    )
                }
            } else if (shizukuReady) {
                commands.add("settings put system screen_brightness_mode 0")
            }
        } else if (snap.originalAutoBrightnessMode != -1) {
            if (Settings.System.canWrite(context)) {
                runCatching {
                    Settings.System.putInt(
                        cr,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        snap.originalAutoBrightnessMode
                    )
                }
            } else if (shizukuReady) {
                commands.add("settings put system screen_brightness_mode ${snap.originalAutoBrightnessMode}")
            }
        }

        val resolutionChanged = commands.any { it.startsWith("wm size") || it.startsWith("wm density") }
        if (commands.isNotEmpty() && shizukuReady) {
            backend.runShell(commands.joinToString("; "))
        }
        if (shizukuReady && lockRotationToGame) {
            // Some ROMs (OxygenOS / ColorOS / Realme UI, sometimes MIUI) leave the display in the wrong rotation after
            // a resolution change or ignore the app's orientation request while auto-rotate is off.
            // Runs in the background so it never delays the game launch.
            orientationScope.launch {
                if (resolutionChanged) kotlinx.coroutines.delay(450L)
                enforceAppOrientation(packageName, profile)
            }
        }

        // 5. Wi-Fi Low-Latency Lock
        if (profile.wifiLowLatencyLock) {
            acquireWifiLowLatencyLock()
        } else {
            releaseWifiLowLatencyLock()
        }

        // 6. Optional RAM boost
        if (profile.freeMemoryOnLaunch) {
            freeMemoryWithWhitelist()
        }

        _activeSessionPackage.value = packageName
        if (_activeSessionStartMs.value == 0L) {
            _activeSessionStartMs.value = System.currentTimeMillis()
        }
        _currentForegroundPackage.value = packageName
        _isInGameOverlayVisible.value = !_isAnyArenaInForeground.value
        outsideGameSinceMs = 0L
        _lastStatusMessage.value = context.getString(R.string.overlay_game_mode_on)
        ArenaService.startOrUpdate(context, gameTitle)
        true
    }

    /**
     * Captures the current system and display state before any override is applied.
     */
    private suspend fun captureOriginalSnapshot(gamePkg: String): SystemRestoreSnapshot {
        var origSizeOverride = ""
        var origDensityOverride = ""
        if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
            val wmOut = backend.runShell("wm size && wm density").output
            wmOut.lineSequence().forEach { line ->
                if (line.contains("Override size:", ignoreCase = true)) {
                    origSizeOverride = line.substringAfter("Override size:").trim()
                }
                if (line.contains("Override density:", ignoreCase = true)) {
                    origDensityOverride = line.substringAfter("Override density:").trim()
                }
            }
        }

        val cr = context.contentResolver
        val autoBright = runCatching { Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE) }.getOrDefault(-1)
        val brightVal = runCatching { Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(-1)
        val accelRot = runCatching { Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION) }.getOrDefault(-1)
        val headsUp = runCatching { Settings.Global.getInt(cr, "heads_up_notifications_enabled") }.getOrDefault(-1)
        val peakRefresh = runCatching { Settings.System.getString(cr, "peak_refresh_rate") ?: "" }.getOrDefault("")
        val minRefresh = runCatching { Settings.System.getString(cr, "min_refresh_rate") ?: "" }.getOrDefault("")
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val dndFilter = nm.currentInterruptionFilter

        return SystemRestoreSnapshot(
            hasActiveOverride = true,
            activeGamePackage = gamePkg,
            activeSessionStartMs = System.currentTimeMillis(),
            originalWmSizeOverride = origSizeOverride,
            originalWmDensityOverride = origDensityOverride,
            originalAutoBrightnessMode = autoBright,
            originalBrightnessValue = brightVal,
            originalAccelerometerRotation = accelRot,
            originalHeadsUpEnabled = headsUp,
            originalInterruptionFilter = dndFilter,
            originalPeakRefreshRate = peakRefresh,
            originalMinRefreshRate = minRefresh
        )
    }

    @Volatile var applyGameMode: Boolean = true
    @Volatile var lockRotationToGame: Boolean = true

    /** Custom "native" display from Advanced settings (0 = let Android decide / reset). */
    @Volatile var nativeWidth: Int = 0
    @Volatile var nativeHeight: Int = 0
    @Volatile var nativeDensity: Int = 0

    private fun nativeSizeCommand(): String =
        if (nativeWidth > 0 && nativeHeight > 0) "wm size ${nativeWidth}x$nativeHeight" else "wm size reset"

    private fun nativeDensityCommand(): String =
        if (nativeDensity > 0) "wm density $nativeDensity" else "wm density reset"

    private val orientationScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    private enum class AppOrientation { LANDSCAPE, PORTRAIT, UNSPECIFIED }

    /** Orientation the game asks for in its manifest (launcher activity). */
    private fun manifestOrientation(packageName: String): AppOrientation {
        val pm = context.packageManager
        val component = pm.getLaunchIntentForPackage(packageName)?.component ?: return AppOrientation.UNSPECIFIED
        val requested = runCatching { pm.getActivityInfo(component, 0).screenOrientation }.getOrNull()
            ?: return AppOrientation.UNSPECIFIED
        return when (requested) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE -> AppOrientation.LANDSCAPE
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT,
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT -> AppOrientation.PORTRAIT
            else -> AppOrientation.UNSPECIFIED
        }
    }

    /**
     * With auto-rotate OFF the display follows the "user rotation". Lock it to the orientation the game wants
     * (landscape games to landscape, portrait games to portrait) so a landscape game can never render into a
     * portrait display (the glitchy top-strip frame) and a portrait game never gets stuck sideways.
     */
    private suspend fun enforceAppOrientation(packageName: String, profile: ProfileEntity) {
        val autoRotateOff = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 0
        }.getOrDefault(false)
        if (!autoRotateOff && !profile.rotationLockLandscape) return

        var wanted = manifestOrientation(packageName)
        if (wanted == AppOrientation.UNSPECIFIED && profile.rotationLockLandscape) wanted = AppOrientation.LANDSCAPE
        if (wanted == AppOrientation.UNSPECIFIED) return

        // Phones are naturally portrait (rotation 0); tablets are naturally landscape, so the numbers swap.
        val naturalLandscape = context.resources.configuration.smallestScreenWidthDp >= 600
        val landscapeRotation = if (naturalLandscape) 0 else 1
        val portraitRotation = if (naturalLandscape) 1 else 0
        val rotation = if (wanted == AppOrientation.LANDSCAPE) landscapeRotation else portraitRotation
        backend.runShell("settings put system accelerometer_rotation 0; wm user-rotation lock $rotation")
        kotlinx.coroutines.delay(900L)
        // Re-assert once: several ROMs reset the rotation when the game's first window appears.
        backend.runShell("wm user-rotation lock $rotation")
    }

    /**
     * Restores display resolution, density, DND, rotation, brightness, heads-up, and refresh rate
     * to the recorded snapshot, or resets to physical defaults if there was no prior override.
     */
    suspend fun restoreAllNow(reason: String = "Manual restore"): Boolean = mutex.withLock {
        val snap = preferences.getSnapshotImmediate()
        val shizukuReady = backend.state.value == ShizukuConnectionState.READY_BOUND
        val commands = mutableListOf<String>()

        if (shizukuReady) {
            if (snap.originalWmSizeOverride.isNotBlank()) {
                commands.add("wm size ${snap.originalWmSizeOverride}")
            } else {
                commands.add(nativeSizeCommand())
            }
            if (snap.originalWmDensityOverride.isNotBlank()) {
                commands.add("wm density ${snap.originalWmDensityOverride}")
            } else {
                commands.add(nativeDensityCommand())
            }
            if (snap.originalHeadsUpEnabled != -1) {
                commands.add("settings put global heads_up_notifications_enabled ${snap.originalHeadsUpEnabled}")
            } else {
                commands.add("settings put global heads_up_notifications_enabled 1")
            }
        }

        val cr = context.contentResolver
        if (snap.originalAutoBrightnessMode != -1) {
            if (Settings.System.canWrite(context)) {
                runCatching { Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, snap.originalAutoBrightnessMode) }
            } else if (shizukuReady) {
                commands.add("settings put system screen_brightness_mode ${snap.originalAutoBrightnessMode}")
            }
        }
        if (snap.originalBrightnessValue != -1) {
            if (Settings.System.canWrite(context)) {
                runCatching { Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, snap.originalBrightnessValue) }
            } else if (shizukuReady) {
                commands.add("settings put system screen_brightness ${snap.originalBrightnessValue}")
            }
        }
        if (snap.originalAccelerometerRotation != -1) {
            if (Settings.System.canWrite(context)) {
                runCatching { Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, snap.originalAccelerometerRotation) }
            } else if (shizukuReady) {
                commands.add("settings put system accelerometer_rotation ${snap.originalAccelerometerRotation}")
            }
            if (shizukuReady) {
                // Undo the user-rotation lock applied for the game.
                commands.add(if (snap.originalAccelerometerRotation == 1) "wm user-rotation free" else "wm user-rotation lock 0")
            }
        }
        if (snap.originalPeakRefreshRate.isNotBlank()) {
            if (Settings.System.canWrite(context)) {
                runCatching { Settings.System.putString(cr, "peak_refresh_rate", snap.originalPeakRefreshRate) }
            } else if (shizukuReady) {
                commands.add("settings put system peak_refresh_rate ${snap.originalPeakRefreshRate}")
            }
        }
        if (snap.originalMinRefreshRate.isNotBlank()) {
            if (Settings.System.canWrite(context)) {
                runCatching { Settings.System.putString(cr, "min_refresh_rate", snap.originalMinRefreshRate) }
            } else if (shizukuReady) {
                commands.add("settings put system min_refresh_rate ${snap.originalMinRefreshRate}")
            }
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (snap.originalInterruptionFilter != -1 && nm.isNotificationPolicyAccessGranted) {
            runCatching { nm.setInterruptionFilter(snap.originalInterruptionFilter) }
        } else if (shizukuReady) {
            commands.add("cmd notification set_dnd off")
        }

        if (commands.isNotEmpty() && shizukuReady) {
            backend.runShell(commands.joinToString("; "))
        }

        releaseWifiLowLatencyLock()

        // Log completed session if one was active
        if (snap.hasActiveOverride && snap.activeGamePackage.isNotBlank() && snap.activeSessionStartMs > 0L) {
            val endMs = System.currentTimeMillis()
            val durationMins = ((endMs - snap.activeSessionStartMs) / 60_000L).toInt().coerceAtLeast(1)
            val game = database.dao().getGame(snap.activeGamePackage)
            if (game != null) {
                database.dao().upsertGame(
                    game.copy(
                        lastPlayedMs = endMs,
                        totalPlaytimeMinutes = game.totalPlaytimeMinutes + durationMins,
                        todayPlaytimeMinutes = game.todayPlaytimeMinutes + durationMins
                    )
                )
            }
            database.dao().insertSession(
                SessionEntity(
                    packageName = snap.activeGamePackage,
                    gameTitle = game?.title ?: snap.activeGamePackage,
                    startTimeMs = snap.activeSessionStartMs,
                    endTimeMs = endMs,
                    durationMinutes = durationMins,
                    appliedProfileSummary = reason
                )
            )
        }

        preferences.clearSnapshotActiveFlag()
        _activeSessionPackage.value = null
        _activeSessionStartMs.value = 0L
        _isInGameOverlayVisible.value = false
        outsideGameSinceMs = 0L
        _lastStatusMessage.value = context.getString(R.string.overlay_display_restored)
        ArenaService.stop(context)
        true
    }

    /**
     * Polls foreground package every 1s during an active session (Part 1.5 & Addendum 6.1):
     * - The handle exists ONLY while a game from the library is the foreground app (active session),
     *   and also while a floating window opened from that game is on top.
     * - Hides the handle on the launcher, in AnyArena itself, and in any non-library app.
     * - Removes it and restores display settings when the session ends after the 4s grace period.
     */
    @Volatile
    private var lastClosedWindowGraceUntilMs: Long = 0L

    @Volatile
    private var recentlyClosedWindowPackages: Set<String> = emptySet()

    fun notifyFloatingWindowClosed(packageName: String) {
        recentlyClosedWindowPackages = recentlyClosedWindowPackages + packageName
        lastClosedWindowGraceUntilMs = System.currentTimeMillis() + 6_000L
        outsideGameSinceMs = 0L
        if (_activeSessionPackage.value != null && !_isAnyArenaInForeground.value) {
            _isInGameOverlayVisible.value = true
        }
    }

    /**
     * Polls foreground package during an active session (Part 1.5 & Addendum 6.1):
     * - The handle exists ONLY while a game from the library is the foreground app (active session),
     *   and also while a floating window opened from that game is on top.
     * - Keeps the sidebar handle visible immediately after closing a floating window while focus returns to the game.
     * - Hides the handle on the launcher, in AnyArena itself, and in any non-library app.
     * - Removes it and restores display settings when the session ends after the 4s grace period.
     */
    suspend fun checkForegroundAndEnforceGracePeriod(openWindowPackages: Set<String> = emptySet()) {
        val activePkg = _activeSessionPackage.value
        if (activePkg == null) {
            _isInGameOverlayVisible.value = false
            return
        }

        // If AnyArena itself is currently in the foreground (e.g., launching a game or inspecting settings),
        // strictly hide all in-game overlays (sidebar handle, panel, Live Stats HUD).
        if (_isAnyArenaInForeground.value) {
            _isInGameOverlayVisible.value = false
            outsideGameSinceMs = 0L
            return
        }

        val now = System.currentTimeMillis()
        val inPostWindowCloseGrace = now < lastClosedWindowGraceUntilMs
        if (!inPostWindowCloseGrace && recentlyClosedWindowPackages.isNotEmpty()) {
            recentlyClosedWindowPackages = emptySet()
        }

        val currentFg = detectForegroundPackage(openWindowPackages)
        if (currentFg == null) {
            // If UsageStats has no new event and AnyArena is not in the foreground, the launched game is active
            _isInGameOverlayVisible.value = true
            outsideGameSinceMs = 0L
            return
        }
        _currentForegroundPackage.value = currentFg

        if (currentFg == context.packageName) {
            _isInGameOverlayVisible.value = false
            return
        }

        val isGameOrHelperWindowOnTop =
            currentFg == activePkg ||
                currentFg in openWindowPackages ||
                (inPostWindowCloseGrace && currentFg in recentlyClosedWindowPackages) ||
                currentFg == "com.android.systemui"

        if (isGameOrHelperWindowOnTop) {
            _isInGameOverlayVisible.value = true
            outsideGameSinceMs = 0L
        } else if (inPostWindowCloseGrace) {
            // Wait for focus to finish returning from the closed freeform window back to the game
            _isInGameOverlayVisible.value = true
            outsideGameSinceMs = 0L
        } else {
            // Hide immediately when on the launcher or in a non-session app (Addendum 6.1)
            _isInGameOverlayVisible.value = false
            if (outsideGameSinceMs == 0L) {
                outsideGameSinceMs = now
            } else if (now - outsideGameSinceMs >= 4_000L) {
                restoreAllNow("Session ended (4s grace period)")
            }
        }
    }

    /**
     * Ultra-lightweight eco-friendly background check when AnyArena is in the background and no game session
     * is currently active:
     * - If screen is off, returns immediately (zero work).
     * - Checks if any library game (`visibleGames`) has come to the foreground (e.g. launched from home screen).
     * - If a library game is detected in the foreground:
     *   1. Uses Shizuku to silently re-grant any missing permission (e.g. SYSTEM_ALERT_WINDOW / GET_USAGE_STATS) in the background.
     *   2. Starts the game session, applies the effective profile (Global by default), and attaches the In-Game Sidebar!
     */
    suspend fun checkAndAutoStartLibraryGameFromBackground(
        libraryGamesMap: Map<String, String>,
        profilesMap: Map<String, ProfileEntity>,
        bootstrap: PermissionBootstrapAndProbes
    ): Boolean {
        if (_activeSessionPackage.value != null || _isAnyArenaInForeground.value || libraryGamesMap.isEmpty()) {
            return false
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        if (pm != null && !pm.isInteractive) {
            return false
        }

        // If Usage Access or Overlay permission was revoked while in background and Shizuku is active, restore silently
        backend.refreshState()
        if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
            val missingOverlayOrUsage = !Settings.canDrawOverlays(context) ||
                bootstrap.getMissingPermissions().any { it.id != PermissionItemId.SHIZUKU }
            if (missingOverlayOrUsage) {
                bootstrap.runAutoGrantWithShizuku(onlyMissing = true)
            }
        }

        val currentFg = detectForegroundPackage() ?: return false
        _currentForegroundPackage.value = currentFg
        val gameTitle = libraryGamesMap[currentFg] ?: return false

        // A listed library game was launched externally! Ensure permissions via Shizuku and start session + sidebar
        if (backend.state.value == ShizukuConnectionState.READY_BOUND && !Settings.canDrawOverlays(context)) {
            bootstrap.runAutoGrantWithShizuku(onlyMissing = true)
        }

        val global = profilesMap["__GLOBAL__"] ?: ProfileEntity(
            packageName = "__GLOBAL__",
            useGlobalDefaults = false,
            resolutionPreset = "OFF",
            hudEnabled = false
        )
        val specific = profilesMap[currentFg]
        val effectiveProfile = if (specific == null || specific.useGlobalDefaults) {
            global.copy(packageName = currentFg, useGlobalDefaults = true)
        } else {
            specific
        }

        startSessionAndApplyProfile(currentFg, gameTitle, effectiveProfile)
        return true
    }

    fun readCurrentBrightness0to255(): Int {
        return runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(160).coerceIn(10, 255)
    }

    suspend fun setSystemBrightness(value0to255: Int, lockManual: Boolean) {
        val clamped = value0to255.coerceIn(10, 255)
        val cr = context.contentResolver
        if (Settings.System.canWrite(context)) {
            runCatching {
                if (lockManual) {
                    Settings.System.putInt(
                        cr,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                    )
                }
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, clamped)
            }
        } else if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
            val modeCmd = if (lockManual) "settings put system screen_brightness_mode 0; " else ""
            backend.runShell("${modeCmd}settings put system screen_brightness $clamped")
        }
    }

    private val usageStatsManager by lazy {
        context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    }

    private suspend fun detectForegroundPackage(openWindowPackages: Set<String> = emptySet()): String? {
        val activeGame = _activeSessionPackage.value
        // Fast path: in-process UsageStats query (<0.5ms, zero shell process spawn)
        val usagePkg = runCatching {
            val end = System.currentTimeMillis()
            // Query 120s window so that if a freeform window was opened and then closed without a new RESUMED event
            // for the underlying game, we still see the underlying game's RESUMED event and filter out closed freeform windows
            val windowMs = if (activeGame != null) 180_000L else 20_000L
            val events = usageStatsManager.queryEvents(end - windowMs, end)
            val event = UsageEvents.Event()
            var lastPkg: String? = null
            var lastNonClosedWinPkg: String? = null
            val activeResumedPkgs = mutableSetOf<String>()

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        val pkg = event.packageName
                        if (!pkg.isNullOrBlank() && pkg != TaskbarFreeformTrampolineActivity::class.java.packageName) {
                            lastPkg = pkg
                            activeResumedPkgs.add(pkg)
                            if (pkg !in recentlyClosedWindowPackages) {
                                lastNonClosedWinPkg = pkg
                            }
                        }
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.ACTIVITY_STOPPED -> {
                        val pkg = event.packageName
                        if (pkg != null && pkg in recentlyClosedWindowPackages) {
                            activeResumedPkgs.remove(pkg)
                        }
                    }
                }
            }

            when {
                lastPkg != null && lastPkg !in recentlyClosedWindowPackages -> lastPkg
                activeGame != null && activeGame in activeResumedPkgs -> activeGame
                lastNonClosedWinPkg != null -> lastNonClosedWinPkg
                else -> _currentForegroundPackage.value?.takeIf { it !in recentlyClosedWindowPackages } ?: activeGame
            }
        }.getOrNull()

        if (!usagePkg.isNullOrBlank()) {
            return usagePkg
        }

        // Fallback to Shizuku dumpsys only when UsageStats returned nothing (e.g., usage access not granted)
        if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
            val res = backend.runShell("dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | head -n 1")
            if (res.isSuccess && res.output.isNotBlank()) {
                val match = Regex("""([a-zA-Z0-9_.]+)/[a-zA-Z0-9_.$]+""").find(res.output)
                val pkg = match?.groupValues?.getOrNull(1)
                if (!pkg.isNullOrBlank()) return pkg
            }
        }
        return null
    }

    suspend fun freeMemoryWithWhitelist(extraProtectedCsv: String = ""): MemoryBoostReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val beforeInfo = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val beforeMb = beforeInfo.availMem / (1024 * 1024)

        val protectedSet = (
            "com.android.systemui,moe.shizuku.privileged.api,${context.packageName},$extraProtectedCsv"
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            ).toSet()

        var stopped = 0
        val games = database.dao().getGame(_activeSessionPackage.value ?: "")
        val activeGamePkg = games?.packageName

        if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
            val allGames = database.dao().getProfile("__GLOBAL__")
            // Kill background cached processes safely via am kill-all
            backend.runShell("am kill-all")
            stopped++
        }
        runCatching {
            val running = am.runningAppProcesses ?: emptyList()
            for (proc in running) {
                val pkg = proc.processName.substringBefore(":")
                if (pkg !in protectedSet && pkg != activeGamePkg) {
                    am.killBackgroundProcesses(pkg)
                    stopped++
                }
            }
        }

        val afterInfo = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val afterMb = afterInfo.availMem / (1024 * 1024)
        return MemoryBoostReport(
            beforeAvailMb = beforeMb,
            afterAvailMb = afterMb.coerceAtLeast(beforeMb),
            stoppedCount = stopped
        )
    }

    private fun acquireWifiLowLatencyLock() {
        runCatching {
            if (wifiLock == null) {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "AnyArena:LowLatencyLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        }
    }

    private fun releaseWifiLowLatencyLock() {
        runCatching {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        }
    }
}

/**
 * Quick Settings Tile: "Restore display" (Part 1.5 & 3.3).
 * Restores wm size, density, and system settings in one tap from the status bar shade.
 */
class RestoreDisplayTileService : TileService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            label = getString(R.string.qs_restore_display)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = getString(R.string.qs_restore_subtitle)
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        serviceScope.launch {
            val app = ArenaRuntimeGraph.get(applicationContext)
            app.safetyNet.restoreAllNow("Quick Settings Tile")
        }
    }
}

/**
 * Boot & App-Update Receiver (Part 1.2 & 1.5):
 * On BOOT_COMPLETED or MY_PACKAGE_REPLACED, restores any lingering display snapshot
 * and re-applies battery exemptions if Shizuku is running, or posts one notification
 * "Start Shizuku to finish AnyArena setup".
 */
class SafetyBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val pendingResult = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    val graph = ArenaRuntimeGraph.get(context.applicationContext)
                    val snap = graph.preferences.getSnapshotImmediate()
                    if (snap.hasActiveOverride) {
                        graph.safetyNet.restoreAllNow("Device boot / app update safety net")
                    }
                    graph.backend.refreshState()
                    if (graph.backend.state.value == ShizukuConnectionState.READY_BOUND) {
                        graph.bootstrap.runAutoGrantWithShizuku()
                    } else if (action == Intent.ACTION_BOOT_COMPLETED) {
                        postShizukuBootNotification(context)
                    }
                    if (runCatching { graph.preferences.settingsFlow.first().alwaysOnSidebarEnabled }.getOrDefault(false)) {
                        AlwaysOnService.start(context.applicationContext)
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    private fun postShizukuBootNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "arena_boot_channel"
        val channel = NotificationChannel(
            channelId,
            context.getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        nm.createNotificationChannel(channel)
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_arena)
            .setContentTitle(context.getString(R.string.notif_boot_shizuku_title))
            .setContentText(context.getString(R.string.notif_boot_shizuku_text))
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .build()
        nm.notify(9002, notif)
    }
}
