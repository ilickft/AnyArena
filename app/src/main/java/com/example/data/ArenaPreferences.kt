package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ArenaAccentSource
import com.example.ui.theme.ArenaBlurLevel
import com.example.ui.theme.ArenaCornerStep
import com.example.ui.theme.ArenaMotionSpeed
import com.example.ui.theme.ArenaThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.arenaDataStore by preferencesDataStore(name = "anyarena_prefs")

enum class LibraryViewMode { CAROUSEL, GRID, LIST }
enum class LibrarySortOrder { RECENT, PLAYTIME, AZ, MANUAL }

/** Whether AnyArena draws its own header/handles on floating windows. AUTO hides them when Android desktop mode already provides a window header. */
enum class OwnHeaderMode { AUTO, OFF, ON }

/** Overall AnyArena UI scale (power users, unlocked by tapping the logo in About 7 times). */
enum class UiScaleMode(val factor: Float, val label: String) {
    SMALL(0.85f, "Small"),
    NORMAL(1f, "Normal"),
    LARGE(1.15f, "Large"),
    VERY_LARGE(1.3f, "Very large")
}

/** NORMAL = MediaProjection recorder; SCRCPY = adb-style recorder that never interrupts other recordings / screen shares. */
enum class RecorderMode { NORMAL, SCRCPY }

/** Audio captured into screen recordings. */
enum class RecordAudioSource { OFF, SYSTEM, MIC, BOTH }

enum class FloatingWindowMode(val title: String, val subtitle: String) {
    TASKBAR_FREEFORM(
        title = "Taskbar Style (Native Freeform)",
        subtitle = "Launches apps as native Android Freeform windows (farmerbb/Taskbar style) with an optional slim top control pill."
    ),
    VIRTUAL_DISPLAY(
        title = "Virtual Display (Overlay Container)",
        subtitle = "Projects the app onto an in-game Android VirtualDisplay surface inside a movable, resizable AnyArena overlay window."
    )
}

data class ArenaAppSettings(
    val themeMode: ArenaThemeMode = ArenaThemeMode.DARK,
    val accentSource: ArenaAccentSource = ArenaAccentSource.AMBIENT_COVER,
    val customSeedIndex: Int = 0,
    val blurLevel: ArenaBlurLevel = ArenaBlurLevel.MEDIUM,
    val tintStrength: Float = 0.82f,
    val cornerStep: ArenaCornerStep = ArenaCornerStep.BALANCED,
    val motionSpeed: ArenaMotionSpeed = ArenaMotionSpeed.NORMAL,
    val launchAnimationEnabled: Boolean = true,
    val soundEffectsEnabled: Boolean = true,
    val viewMode: LibraryViewMode = LibraryViewMode.CAROUSEL,
    val sortOrder: LibrarySortOrder = LibrarySortOrder.RECENT,
    val gaugeBarStyle: Boolean = false,
    val sidebarRightSide: Boolean = true,
    val sidebarHandleHeightDp: Int = 96,
    val sidebarHandleYFraction: Float = 0.35f,
    val sidebarOpacity: Float = 0.78f,
    val hudCompactLine: Boolean = true,
    val hudOpacity: Float = 0.88f,
    val hudSampleIntervalSec: Int = 1,
    val floatingWindowMode: FloatingWindowMode = FloatingWindowMode.TASKBAR_FREEFORM,
    val defaultWindowPresetName: String = "PORTRAIT_PANEL",
    val showTaskbarControlPill: Boolean = true,
    val ownHeaderMode: OwnHeaderMode = OwnHeaderMode.AUTO,
    // Screen recording (configured in the launcher)
    val recorderMode: RecorderMode = RecorderMode.NORMAL,
    /** Block the system back-swipe over the sidebar handle / panel (off by default). */
    val edgeGestureGuard: Boolean = false,
    val uiScale: UiScaleMode = UiScaleMode.NORMAL,
    val uiScaleUnlocked: Boolean = false,
    /** Blur whatever is behind every AnyArena window (launcher, settings, always-on toolbox). Android 12+. */
    val blurEverywhere: Boolean = false,
    /** Profile scope for apps without an explicit choice: false = per-app profile, true = global profile. */
    val defaultProfileGlobal: Boolean = false,
    // Behaviours that used to be always on
    val applyGameModeOnLaunch: Boolean = true,
    val lockRotationToGameOrientation: Boolean = true,
    val autoDetectLibraryGames: Boolean = true,
    val recFps: Int = 60,
    val recBitrateMbps: Int = 16,
    val recResolutionPercent: Int = 100,
    val recAudioSource: RecordAudioSource = RecordAudioSource.SYSTEM,
    // Advanced: custom "native" display (0 = detect automatically)
    val nativeWidth: Int = 0,
    val nativeHeight: Int = 0,
    val nativeDensity: Int = 0,
    /** Last floating-window apps (most recent first, max 4). */
    val recentWindowAppsCsv: String? = null,
    val rememberWindowPosition: Boolean = false,
    val rememberWindowSize: Boolean = false,
    /** Ordered ids of the tools / widgets shown in the sidebar Tools tab; null = defaults. */
    val toolLayoutCsv: String? = null,
    /** Bit set = that launcher stat is hidden (see HomeStat). Hidden stats are not polled. */
    val homeStatsHiddenMask: Int = 0,
    /** Xiaomi-style "Always show": toolbox handle over every non-game app and the home screen. */
    val alwaysOnSidebarEnabled: Boolean = false,
    /** Show the dedicated video toolbox while a streaming app is on screen. */
    val alwaysOnVideoToolbox: Boolean = true,
    /** Comma separated package list of streaming apps; null = built-in defaults (only those installed). */
    val videoAppsCsv: String? = null,
    val taskbarFreeformHackEnabled: Boolean = true,
    val maxFloatingWindows: Int = 3,
    val closeWindowsOnSessionEnd: Boolean = false,
    val captureFolderUri: String = "/sdcard/Pictures/AnyArena",
    val captureWatermark: String = "Captured with AnyArena",
    val captureWatermarkEnabled: Boolean = false,
    val protectedPackagesCsv: String = "com.android.systemui,moe.shizuku.privileged.api",
    val latencyEndpoint: String = "1.1.1.1",
    val permissionOnboardingCompleted: Boolean = false
)

/**
 * Crash-safe Snapshot of original device state BEFORE any profile override is applied.
 * Persisted to DataStore so process death, reboot, task clear, or lost Shizuku binder
 * can always restore the exact prior state.
 */
data class SystemRestoreSnapshot(
    val hasActiveOverride: Boolean = false,
    val activeGamePackage: String = "",
    val activeSessionStartMs: Long = 0L,
    val originalWmSizeOverride: String = "", // Empty if device had "Physical size" with no override
    val originalWmDensityOverride: String = "", // Empty if device had "Physical density" with no override
    val originalAutoBrightnessMode: Int = -1,
    val originalBrightnessValue: Int = -1,
    val originalAccelerometerRotation: Int = -1,
    val originalHeadsUpEnabled: Int = -1,
    val originalInterruptionFilter: Int = -1,
    val originalPeakRefreshRate: String = "",
    val originalMinRefreshRate: String = ""
)

class ArenaPreferences(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_SOURCE = stringPreferencesKey("accent_source")
        val CUSTOM_SEED_INDEX = intPreferencesKey("custom_seed_index")
        val BLUR_LEVEL = stringPreferencesKey("blur_level")
        val TINT_STRENGTH = floatPreferencesKey("tint_strength")
        val CORNER_STEP = stringPreferencesKey("corner_step")
        val MOTION_SPEED = stringPreferencesKey("motion_speed")
        val LAUNCH_ANIM = booleanPreferencesKey("launch_anim")
        val SOUND_FX = booleanPreferencesKey("sound_fx")
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val SORT_ORDER = stringPreferencesKey("sort_order")
        val GAUGE_BAR_STYLE = booleanPreferencesKey("gauge_bar_style")
        val SIDEBAR_RIGHT = booleanPreferencesKey("sidebar_right")
        val SIDEBAR_HEIGHT = intPreferencesKey("sidebar_height")
        val SIDEBAR_Y_FRAC = floatPreferencesKey("sidebar_y_frac")
        val SIDEBAR_OPACITY = floatPreferencesKey("sidebar_opacity")
        val HUD_COMPACT = booleanPreferencesKey("hud_compact")
        val HUD_OPACITY = floatPreferencesKey("hud_opacity")
        val HUD_INTERVAL = intPreferencesKey("hud_interval")
        val FLOATING_WINDOW_MODE = stringPreferencesKey("floating_window_mode")
        val DEFAULT_WINDOW_PRESET = stringPreferencesKey("default_window_preset_v2")
        val SHOW_TASKBAR_PILL = booleanPreferencesKey("show_taskbar_pill")
        val OWN_HEADER_MODE = stringPreferencesKey("own_header_mode")
        val REC_MODE = stringPreferencesKey("rec_mode")
        val EDGE_GESTURE_GUARD = booleanPreferencesKey("edge_gesture_guard")
        val UI_SCALE = stringPreferencesKey("ui_scale")
        val UI_SCALE_UNLOCKED = booleanPreferencesKey("ui_scale_unlocked")
        val BLUR_EVERYWHERE = booleanPreferencesKey("blur_everywhere")
        val DEFAULT_PROFILE_GLOBAL = booleanPreferencesKey("default_profile_global")
        val APPLY_GAME_MODE = booleanPreferencesKey("apply_game_mode")
        val LOCK_ROTATION_TO_GAME = booleanPreferencesKey("lock_rotation_to_game")
        val AUTO_DETECT_GAMES = booleanPreferencesKey("auto_detect_games")
        val REC_FPS = intPreferencesKey("rec_fps")
        val REC_BITRATE = intPreferencesKey("rec_bitrate_mbps")
        val REC_SCALE = intPreferencesKey("rec_scale_percent")
        val REC_AUDIO = stringPreferencesKey("rec_audio_source")
        val NATIVE_W = intPreferencesKey("native_width")
        val NATIVE_H = intPreferencesKey("native_height")
        val NATIVE_DPI = intPreferencesKey("native_density")
        val RECENT_WINDOW_APPS = stringPreferencesKey("recent_window_apps")
        val REMEMBER_WINDOW_POS = booleanPreferencesKey("remember_window_pos")
        val REMEMBER_WINDOW_SIZE = booleanPreferencesKey("remember_window_size")
        val TOOL_LAYOUT = stringPreferencesKey("tool_layout_csv")
        val HOME_STATS_HIDDEN = intPreferencesKey("home_stats_hidden_mask")
        val ALWAYS_ON_SIDEBAR = booleanPreferencesKey("always_on_sidebar")
        val ALWAYS_ON_VIDEO_TOOLBOX = booleanPreferencesKey("always_on_video_toolbox")
        val VIDEO_APPS = stringPreferencesKey("video_apps_csv")
        val TASKBAR_FREEFORM_HACK = booleanPreferencesKey("taskbar_freeform_hack")
        val MAX_WINDOWS = intPreferencesKey("max_windows")
        val CLOSE_WIN_ON_END = booleanPreferencesKey("close_win_on_end")
        val CAPTURE_FOLDER = stringPreferencesKey("capture_folder")
        val CAPTURE_WATERMARK = stringPreferencesKey("capture_watermark")
        val CAPTURE_WATERMARK_ON = booleanPreferencesKey("capture_watermark_on")
        val PROTECTED_PKGS = stringPreferencesKey("protected_pkgs")
        val LATENCY_ENDPOINT = stringPreferencesKey("latency_endpoint")
        val PERM_ONBOARD_DONE = booleanPreferencesKey("perm_onboard_done")

        // SafetyNet snapshot keys
        val SNAP_ACTIVE = booleanPreferencesKey("snap_active")
        val SNAP_GAME_PKG = stringPreferencesKey("snap_game_pkg")
        val SNAP_START_MS = longPreferencesKey("snap_start_ms")
        val SNAP_WM_SIZE = stringPreferencesKey("snap_wm_size")
        val SNAP_WM_DENSITY = stringPreferencesKey("snap_wm_density")
        val SNAP_AUTO_BRIGHT = intPreferencesKey("snap_auto_bright")
        val SNAP_BRIGHT_VAL = intPreferencesKey("snap_bright_val")
        val SNAP_ACCEL_ROT = intPreferencesKey("snap_accel_rot")
        val SNAP_HEADS_UP = intPreferencesKey("snap_heads_up")
        val SNAP_DND_FILTER = intPreferencesKey("snap_dnd_filter")
        val SNAP_PEAK_REFRESH = stringPreferencesKey("snap_peak_refresh")
        val SNAP_MIN_REFRESH = stringPreferencesKey("snap_min_refresh")
    }

    val settingsFlow: Flow<ArenaAppSettings> = context.arenaDataStore.data.map { prefs ->
        ArenaAppSettings(
            themeMode = runCatching { ArenaThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: "DARK") }.getOrDefault(ArenaThemeMode.DARK),
            accentSource = runCatching { ArenaAccentSource.valueOf(prefs[Keys.ACCENT_SOURCE] ?: "AMBIENT_COVER") }.getOrDefault(ArenaAccentSource.AMBIENT_COVER),
            customSeedIndex = prefs[Keys.CUSTOM_SEED_INDEX] ?: 0,
            blurLevel = runCatching { ArenaBlurLevel.valueOf(prefs[Keys.BLUR_LEVEL] ?: "MEDIUM") }.getOrDefault(ArenaBlurLevel.MEDIUM),
            tintStrength = prefs[Keys.TINT_STRENGTH] ?: 0.82f,
            cornerStep = runCatching { ArenaCornerStep.valueOf(prefs[Keys.CORNER_STEP] ?: "BALANCED") }.getOrDefault(ArenaCornerStep.BALANCED),
            motionSpeed = runCatching { ArenaMotionSpeed.valueOf(prefs[Keys.MOTION_SPEED] ?: "NORMAL") }.getOrDefault(ArenaMotionSpeed.NORMAL),
            launchAnimationEnabled = prefs[Keys.LAUNCH_ANIM] ?: true,
            soundEffectsEnabled = prefs[Keys.SOUND_FX] ?: true,
            viewMode = runCatching { LibraryViewMode.valueOf(prefs[Keys.VIEW_MODE] ?: "CAROUSEL") }.getOrDefault(LibraryViewMode.CAROUSEL),
            sortOrder = runCatching { LibrarySortOrder.valueOf(prefs[Keys.SORT_ORDER] ?: "RECENT") }.getOrDefault(LibrarySortOrder.RECENT),
            gaugeBarStyle = prefs[Keys.GAUGE_BAR_STYLE] ?: false,
            sidebarRightSide = prefs[Keys.SIDEBAR_RIGHT] ?: true,
            sidebarHandleHeightDp = prefs[Keys.SIDEBAR_HEIGHT] ?: 96,
            sidebarHandleYFraction = prefs[Keys.SIDEBAR_Y_FRAC] ?: 0.35f,
            sidebarOpacity = prefs[Keys.SIDEBAR_OPACITY] ?: 0.78f,
            hudCompactLine = prefs[Keys.HUD_COMPACT] ?: true,
            hudOpacity = prefs[Keys.HUD_OPACITY] ?: 0.88f,
            hudSampleIntervalSec = prefs[Keys.HUD_INTERVAL] ?: 1,
            floatingWindowMode = runCatching {
                FloatingWindowMode.valueOf(prefs[Keys.FLOATING_WINDOW_MODE] ?: "TASKBAR_FREEFORM")
            }.getOrDefault(FloatingWindowMode.TASKBAR_FREEFORM),
            defaultWindowPresetName = prefs[Keys.DEFAULT_WINDOW_PRESET] ?: "PORTRAIT_PANEL",
            showTaskbarControlPill = prefs[Keys.SHOW_TASKBAR_PILL] ?: true,
            alwaysOnSidebarEnabled = prefs[Keys.ALWAYS_ON_SIDEBAR] ?: false,
            alwaysOnVideoToolbox = prefs[Keys.ALWAYS_ON_VIDEO_TOOLBOX] ?: true,
            videoAppsCsv = prefs[Keys.VIDEO_APPS],
            homeStatsHiddenMask = prefs[Keys.HOME_STATS_HIDDEN] ?: 0,
            toolLayoutCsv = prefs[Keys.TOOL_LAYOUT],
            recentWindowAppsCsv = prefs[Keys.RECENT_WINDOW_APPS],
            rememberWindowPosition = prefs[Keys.REMEMBER_WINDOW_POS] ?: false,
            rememberWindowSize = prefs[Keys.REMEMBER_WINDOW_SIZE] ?: false,
            recorderMode = runCatching { RecorderMode.valueOf(prefs[Keys.REC_MODE] ?: "NORMAL") }.getOrDefault(RecorderMode.NORMAL),
            edgeGestureGuard = prefs[Keys.EDGE_GESTURE_GUARD] ?: false,
            uiScale = runCatching { UiScaleMode.valueOf(prefs[Keys.UI_SCALE] ?: "NORMAL") }.getOrDefault(UiScaleMode.NORMAL),
            uiScaleUnlocked = prefs[Keys.UI_SCALE_UNLOCKED] ?: false,
            blurEverywhere = prefs[Keys.BLUR_EVERYWHERE] ?: false,
            defaultProfileGlobal = prefs[Keys.DEFAULT_PROFILE_GLOBAL] ?: false,
            applyGameModeOnLaunch = prefs[Keys.APPLY_GAME_MODE] ?: true,
            lockRotationToGameOrientation = prefs[Keys.LOCK_ROTATION_TO_GAME] ?: true,
            autoDetectLibraryGames = prefs[Keys.AUTO_DETECT_GAMES] ?: true,
            recFps = prefs[Keys.REC_FPS] ?: 60,
            recBitrateMbps = prefs[Keys.REC_BITRATE] ?: 16,
            recResolutionPercent = prefs[Keys.REC_SCALE] ?: 100,
            recAudioSource = runCatching { RecordAudioSource.valueOf(prefs[Keys.REC_AUDIO] ?: "SYSTEM") }.getOrDefault(RecordAudioSource.SYSTEM),
            nativeWidth = prefs[Keys.NATIVE_W] ?: 0,
            nativeHeight = prefs[Keys.NATIVE_H] ?: 0,
            nativeDensity = prefs[Keys.NATIVE_DPI] ?: 0,
            ownHeaderMode = runCatching { OwnHeaderMode.valueOf(prefs[Keys.OWN_HEADER_MODE] ?: "AUTO") }.getOrDefault(OwnHeaderMode.AUTO),
            taskbarFreeformHackEnabled = prefs[Keys.TASKBAR_FREEFORM_HACK] ?: true,
            maxFloatingWindows = prefs[Keys.MAX_WINDOWS] ?: 3,
            closeWindowsOnSessionEnd = prefs[Keys.CLOSE_WIN_ON_END] ?: false,
            captureFolderUri = prefs[Keys.CAPTURE_FOLDER] ?: "/sdcard/Pictures/AnyArena",
            captureWatermark = prefs[Keys.CAPTURE_WATERMARK] ?: "Captured with AnyArena",
            captureWatermarkEnabled = prefs[Keys.CAPTURE_WATERMARK_ON] ?: false,
            protectedPackagesCsv = prefs[Keys.PROTECTED_PKGS] ?: "com.android.systemui,moe.shizuku.privileged.api",
            latencyEndpoint = prefs[Keys.LATENCY_ENDPOINT] ?: "1.1.1.1",
            permissionOnboardingCompleted = prefs[Keys.PERM_ONBOARD_DONE] ?: false
        )
    }

    val snapshotFlow: Flow<SystemRestoreSnapshot> = context.arenaDataStore.data.map { prefs ->
        mapSnapshot(prefs)
    }

    suspend fun getSnapshotImmediate(): SystemRestoreSnapshot {
        return mapSnapshot(context.arenaDataStore.data.first())
    }

    private fun mapSnapshot(prefs: Preferences): SystemRestoreSnapshot {
        return SystemRestoreSnapshot(
            hasActiveOverride = prefs[Keys.SNAP_ACTIVE] ?: false,
            activeGamePackage = prefs[Keys.SNAP_GAME_PKG] ?: "",
            activeSessionStartMs = prefs[Keys.SNAP_START_MS] ?: 0L,
            originalWmSizeOverride = prefs[Keys.SNAP_WM_SIZE] ?: "",
            originalWmDensityOverride = prefs[Keys.SNAP_WM_DENSITY] ?: "",
            originalAutoBrightnessMode = prefs[Keys.SNAP_AUTO_BRIGHT] ?: -1,
            originalBrightnessValue = prefs[Keys.SNAP_BRIGHT_VAL] ?: -1,
            originalAccelerometerRotation = prefs[Keys.SNAP_ACCEL_ROT] ?: -1,
            originalHeadsUpEnabled = prefs[Keys.SNAP_HEADS_UP] ?: -1,
            originalInterruptionFilter = prefs[Keys.SNAP_DND_FILTER] ?: -1,
            originalPeakRefreshRate = prefs[Keys.SNAP_PEAK_REFRESH] ?: "",
            originalMinRefreshRate = prefs[Keys.SNAP_MIN_REFRESH] ?: ""
        )
    }

    suspend fun saveSnapshot(snapshot: SystemRestoreSnapshot) {
        context.arenaDataStore.edit { prefs ->
            prefs[Keys.SNAP_ACTIVE] = snapshot.hasActiveOverride
            prefs[Keys.SNAP_GAME_PKG] = snapshot.activeGamePackage
            prefs[Keys.SNAP_START_MS] = snapshot.activeSessionStartMs
            prefs[Keys.SNAP_WM_SIZE] = snapshot.originalWmSizeOverride
            prefs[Keys.SNAP_WM_DENSITY] = snapshot.originalWmDensityOverride
            prefs[Keys.SNAP_AUTO_BRIGHT] = snapshot.originalAutoBrightnessMode
            prefs[Keys.SNAP_BRIGHT_VAL] = snapshot.originalBrightnessValue
            prefs[Keys.SNAP_ACCEL_ROT] = snapshot.originalAccelerometerRotation
            prefs[Keys.SNAP_HEADS_UP] = snapshot.originalHeadsUpEnabled
            prefs[Keys.SNAP_DND_FILTER] = snapshot.originalInterruptionFilter
            prefs[Keys.SNAP_PEAK_REFRESH] = snapshot.originalPeakRefreshRate
            prefs[Keys.SNAP_MIN_REFRESH] = snapshot.originalMinRefreshRate
        }
    }

    suspend fun clearSnapshotActiveFlag() {
        context.arenaDataStore.edit { prefs ->
            prefs[Keys.SNAP_ACTIVE] = false
            prefs[Keys.SNAP_GAME_PKG] = ""
        }
    }

    suspend fun updateSettings(transform: (ArenaAppSettings) -> ArenaAppSettings) {
        val current = settingsFlow.first()
        val updated = transform(current)
        context.arenaDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = updated.themeMode.name
            prefs[Keys.ACCENT_SOURCE] = updated.accentSource.name
            prefs[Keys.CUSTOM_SEED_INDEX] = updated.customSeedIndex
            prefs[Keys.BLUR_LEVEL] = updated.blurLevel.name
            prefs[Keys.TINT_STRENGTH] = updated.tintStrength
            prefs[Keys.CORNER_STEP] = updated.cornerStep.name
            prefs[Keys.MOTION_SPEED] = updated.motionSpeed.name
            prefs[Keys.LAUNCH_ANIM] = updated.launchAnimationEnabled
            prefs[Keys.SOUND_FX] = updated.soundEffectsEnabled
            prefs[Keys.VIEW_MODE] = updated.viewMode.name
            prefs[Keys.SORT_ORDER] = updated.sortOrder.name
            prefs[Keys.GAUGE_BAR_STYLE] = updated.gaugeBarStyle
            prefs[Keys.SIDEBAR_RIGHT] = updated.sidebarRightSide
            prefs[Keys.SIDEBAR_HEIGHT] = updated.sidebarHandleHeightDp
            prefs[Keys.SIDEBAR_Y_FRAC] = updated.sidebarHandleYFraction
            prefs[Keys.SIDEBAR_OPACITY] = updated.sidebarOpacity
            prefs[Keys.HUD_COMPACT] = updated.hudCompactLine
            prefs[Keys.HUD_OPACITY] = updated.hudOpacity
            prefs[Keys.HUD_INTERVAL] = updated.hudSampleIntervalSec
            prefs[Keys.FLOATING_WINDOW_MODE] = updated.floatingWindowMode.name
            prefs[Keys.DEFAULT_WINDOW_PRESET] = updated.defaultWindowPresetName
            prefs[Keys.SHOW_TASKBAR_PILL] = updated.showTaskbarControlPill
            prefs[Keys.OWN_HEADER_MODE] = updated.ownHeaderMode.name
            prefs[Keys.REC_MODE] = updated.recorderMode.name
            prefs[Keys.EDGE_GESTURE_GUARD] = updated.edgeGestureGuard
            prefs[Keys.UI_SCALE] = updated.uiScale.name
            prefs[Keys.UI_SCALE_UNLOCKED] = updated.uiScaleUnlocked
            prefs[Keys.BLUR_EVERYWHERE] = updated.blurEverywhere
            prefs[Keys.DEFAULT_PROFILE_GLOBAL] = updated.defaultProfileGlobal
            prefs[Keys.APPLY_GAME_MODE] = updated.applyGameModeOnLaunch
            prefs[Keys.LOCK_ROTATION_TO_GAME] = updated.lockRotationToGameOrientation
            prefs[Keys.AUTO_DETECT_GAMES] = updated.autoDetectLibraryGames
            prefs[Keys.REC_FPS] = updated.recFps
            prefs[Keys.REC_BITRATE] = updated.recBitrateMbps
            prefs[Keys.REC_SCALE] = updated.recResolutionPercent
            prefs[Keys.REC_AUDIO] = updated.recAudioSource.name
            prefs[Keys.NATIVE_W] = updated.nativeWidth
            prefs[Keys.NATIVE_H] = updated.nativeHeight
            prefs[Keys.NATIVE_DPI] = updated.nativeDensity
            val recentCsv = updated.recentWindowAppsCsv
            if (recentCsv == null) prefs.remove(Keys.RECENT_WINDOW_APPS) else prefs[Keys.RECENT_WINDOW_APPS] = recentCsv
            prefs[Keys.REMEMBER_WINDOW_POS] = updated.rememberWindowPosition
            prefs[Keys.REMEMBER_WINDOW_SIZE] = updated.rememberWindowSize
            val toolCsv = updated.toolLayoutCsv
            if (toolCsv == null) prefs.remove(Keys.TOOL_LAYOUT) else prefs[Keys.TOOL_LAYOUT] = toolCsv
            prefs[Keys.HOME_STATS_HIDDEN] = updated.homeStatsHiddenMask
            prefs[Keys.ALWAYS_ON_SIDEBAR] = updated.alwaysOnSidebarEnabled
            prefs[Keys.ALWAYS_ON_VIDEO_TOOLBOX] = updated.alwaysOnVideoToolbox
            val videoCsv = updated.videoAppsCsv
            if (videoCsv == null) prefs.remove(Keys.VIDEO_APPS) else prefs[Keys.VIDEO_APPS] = videoCsv
            prefs[Keys.TASKBAR_FREEFORM_HACK] = updated.taskbarFreeformHackEnabled
            prefs[Keys.MAX_WINDOWS] = updated.maxFloatingWindows
            prefs[Keys.CLOSE_WIN_ON_END] = updated.closeWindowsOnSessionEnd
            prefs[Keys.CAPTURE_FOLDER] = updated.captureFolderUri
            prefs[Keys.CAPTURE_WATERMARK] = updated.captureWatermark
            prefs[Keys.CAPTURE_WATERMARK_ON] = updated.captureWatermarkEnabled
            prefs[Keys.PROTECTED_PKGS] = updated.protectedPackagesCsv
            prefs[Keys.LATENCY_ENDPOINT] = updated.latencyEndpoint
            prefs[Keys.PERM_ONBOARD_DONE] = updated.permissionOnboardingCompleted
        }
    }
}
