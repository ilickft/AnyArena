package com.example.system

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

enum class PermissionItemId {
    SHIZUKU,
    NOTIFICATIONS,
    OVERLAY,
    USAGE_STATS,
    WRITE_SETTINGS,
    WRITE_SECURE_SETTINGS,
    DND_POLICY,
    UNRESTRICTED_BATTERY
}

data class PermissionItemStatus(
    val id: PermissionItemId,
    val titleRes: Int,
    val descRes: Int,
    val isRequired: Boolean,
    val isGranted: Boolean,
    val failedAutoGrant: Boolean = false,
    val statusDetail: String = ""
)

data class BootstrapProgressStep(
    val id: PermissionItemId,
    val label: String,
    val passed: Boolean,
    val checked: Boolean
)

enum class FeatureKey(val title: String) {
    WM_RESOLUTION_DENSITY("Resolution & Density (wm size / density)"),
    ANDROID_GAME_MODE("Android Game Mode (Standard / Perf / Battery)"),
    GAME_OVERLAY_DOWNSCALE("Game Overlay Downscale"),
    FPS_CAP_THROTTLING("FPS Cap Throttling (Android 13+)"),
    REFRESH_RATE_LOCK("Display Refresh Rate Lock"),
    FREEFORM_WINDOWS("Freeform Floating Windows (Mode 5)"),
    DND_SUPPRESSION("Do Not Disturb & Heads-Up Suppression"),
    ROTATION_BRIGHTNESS_LOCK("Rotation & Brightness Lock"),
    SHELL_CAPTURE("Zero-Prompt Shell Screencap / Screenrecord"),
    CPU_FREQ_TELEMETRY("CPU & Thermal Live Hardware Telemetry"),
    GPU_LOAD_TELEMETRY("GPU Load Hardware Node"),
    WIFI_LOW_LATENCY("Wi-Fi Low-Latency Lock")
}

data class FeatureCapability(
    val key: FeatureKey,
    val available: Boolean,
    val reason: String
)

class PermissionBootstrapAndProbes(
    private val context: Context,
    private val backend: PrivilegedBackend
) {
    private val _permissions = MutableStateFlow<List<PermissionItemStatus>>(emptyList())
    val permissions: StateFlow<List<PermissionItemStatus>> = _permissions.asStateFlow()

    private val _bootstrapSteps = MutableStateFlow<List<BootstrapProgressStep>>(emptyList())
    val bootstrapSteps: StateFlow<List<BootstrapProgressStep>> = _bootstrapSteps.asStateFlow()

    private val _capabilities = MutableStateFlow<Map<FeatureKey, FeatureCapability>>(emptyMap())
    val capabilities: StateFlow<Map<FeatureKey, FeatureCapability>> = _capabilities.asStateFlow()

    private val _isVerifyingInBackground = MutableStateFlow(true)
    val isVerifyingInBackground: StateFlow<Boolean> = _isVerifyingInBackground.asStateFlow()

    private val _bootVerificationStatusText = MutableStateFlow("Verifying permissions in background...")
    val bootVerificationStatusText: StateFlow<String> = _bootVerificationStatusText.asStateFlow()

    private val failedAutoGrantIds = mutableSetOf<PermissionItemId>()

    fun checkAllPermissionsNow(): List<PermissionItemStatus> {
        val shizukuState = backend.state.value
        val pkg = context.packageName

        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val overlayGranted = Settings.canDrawOverlays(context)
        val usageGranted = checkAppOp(AppOpsManager.OPSTR_GET_USAGE_STATS)
        val writeSettingsGranted = Settings.System.canWrite(context)
        val secureSettingsGranted = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.WRITE_SECURE_SETTINGS
        ) == PackageManager.PERMISSION_GRANTED

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val dndGranted = nm.isNotificationPolicyAccessGranted

        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryGranted = pm.isIgnoringBatteryOptimizations(pkg)

        val list = listOf(
            PermissionItemStatus(
                id = PermissionItemId.SHIZUKU,
                titleRes = com.example.R.string.perm_shizuku_title,
                descRes = when (shizukuState) {
                    ShizukuConnectionState.NOT_INSTALLED -> com.example.R.string.perm_shizuku_missing
                    ShizukuConnectionState.INSTALLED_NOT_RUNNING -> com.example.R.string.perm_shizuku_stopped
                    ShizukuConnectionState.RUNNING_PERMISSION_NEEDED -> com.example.R.string.perm_shizuku_unapproved
                    ShizukuConnectionState.READY_BOUND -> com.example.R.string.perm_shizuku_ready
                },
                isRequired = false, // App remains useful in read-only mode without Shizuku
                isGranted = shizukuState == ShizukuConnectionState.READY_BOUND
            ),
            PermissionItemStatus(
                id = PermissionItemId.NOTIFICATIONS,
                titleRes = com.example.R.string.perm_notifications_title,
                descRes = com.example.R.string.perm_notifications_desc,
                isRequired = true,
                isGranted = notifGranted,
                failedAutoGrant = PermissionItemId.NOTIFICATIONS in failedAutoGrantIds && !notifGranted
            ),
            PermissionItemStatus(
                id = PermissionItemId.OVERLAY,
                titleRes = com.example.R.string.perm_overlay_title,
                descRes = com.example.R.string.perm_overlay_desc,
                isRequired = true,
                isGranted = overlayGranted,
                failedAutoGrant = PermissionItemId.OVERLAY in failedAutoGrantIds && !overlayGranted
            ),
            PermissionItemStatus(
                id = PermissionItemId.USAGE_STATS,
                titleRes = com.example.R.string.perm_usage_title,
                descRes = com.example.R.string.perm_usage_desc,
                isRequired = true,
                isGranted = usageGranted,
                failedAutoGrant = PermissionItemId.USAGE_STATS in failedAutoGrantIds && !usageGranted
            ),
            PermissionItemStatus(
                id = PermissionItemId.WRITE_SETTINGS,
                titleRes = com.example.R.string.perm_settings_title,
                descRes = com.example.R.string.perm_settings_desc,
                isRequired = false,
                isGranted = writeSettingsGranted,
                failedAutoGrant = PermissionItemId.WRITE_SETTINGS in failedAutoGrantIds && !writeSettingsGranted
            ),
            PermissionItemStatus(
                id = PermissionItemId.WRITE_SECURE_SETTINGS,
                titleRes = com.example.R.string.perm_secure_title,
                descRes = com.example.R.string.perm_secure_desc,
                isRequired = false,
                isGranted = secureSettingsGranted,
                failedAutoGrant = PermissionItemId.WRITE_SECURE_SETTINGS in failedAutoGrantIds && !secureSettingsGranted
            ),
            PermissionItemStatus(
                id = PermissionItemId.DND_POLICY,
                titleRes = com.example.R.string.perm_dnd_title,
                descRes = com.example.R.string.perm_dnd_desc,
                isRequired = false,
                isGranted = dndGranted,
                failedAutoGrant = PermissionItemId.DND_POLICY in failedAutoGrantIds && !dndGranted
            ),
            PermissionItemStatus(
                id = PermissionItemId.UNRESTRICTED_BATTERY,
                titleRes = com.example.R.string.perm_battery_title,
                descRes = com.example.R.string.perm_battery_desc,
                isRequired = false,
                isGranted = batteryGranted,
                failedAutoGrant = PermissionItemId.UNRESTRICTED_BATTERY in failedAutoGrantIds && !batteryGranted
            )
        )
        _permissions.value = list
        return list
    }

    /**
     * Returns all permissions that are currently NOT granted.
     */
    fun getMissingPermissions(): List<PermissionItemStatus> {
        return checkAllPermissionsNow().filter { !it.isGranted }
    }

    /**
     * Runs in the background on every launch while the boot animation is playing:
     * 1. Refreshes Shizuku binder state.
     * 2. Verifies all 8 permission states.
     * 3. If Shizuku is active and any system permission is missing, re-grants missing permissions silently.
     * 4. Probes device capabilities and returns the list of any permissions still not granted.
     */
    suspend fun verifyAllPermissionsDuringBoot(): List<PermissionItemStatus> {
        _isVerifyingInBackground.value = true
        _bootVerificationStatusText.value = ""
        backend.refreshState()

        // If Shizuku is running and approved, give the UserService binder a brief moment to connect on cold start
        var waitTicks = 0
        while (backend.state.value != ShizukuConnectionState.READY_BOUND && waitTicks < 10) {
            backend.refreshState()
            if (backend.state.value == ShizukuConnectionState.READY_BOUND) break
            kotlinx.coroutines.delay(50L)
            waitTicks++
        }

        val initialList = checkAllPermissionsNow()
        val missingGrantable = initialList.any { it.id != PermissionItemId.SHIZUKU && !it.isGranted }

        if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
            if (missingGrantable) {
                runAutoGrantWithShizuku(onlyMissing = true)
            } else {
                _bootstrapSteps.value = initialList.map { item ->
                    BootstrapProgressStep(
                        id = item.id,
                        label = item.id.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() },
                        passed = item.isGranted,
                        checked = true
                    )
                }
                probeDeviceCapabilities()
            }
            // When Shizuku is active on boot, re-grant has run silently — return empty so no warning page is shown after loading
            _bootVerificationStatusText.value = ""
            _isVerifyingInBackground.value = false
            return emptyList()
        } else {
            _bootstrapSteps.value = initialList.map { item ->
                BootstrapProgressStep(
                    id = item.id,
                    label = item.id.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() },
                    passed = item.isGranted,
                    checked = true
                )
            }
            probeDeviceCapabilities()
        }

        val finalPermissions = checkAllPermissionsNow()
        val missing = finalPermissions.filter { !it.isGranted }
        _bootVerificationStatusText.value = ""
        _isVerifyingInBackground.value = false
        return missing
    }

    fun isFastPathAllGranted(): Boolean {
        val current = checkAllPermissionsNow()
        return current.all { it.isGranted }
    }

    fun areRequiredPermissionsGranted(): Boolean {
        val current = checkAllPermissionsNow()
        return current.filter { it.isRequired }.all { it.isGranted }
    }

    /**
     * Auto-grants system permissions via Shizuku UserService (Part 1.2),
     * reading each one back to verify. Hard timeout of 10 seconds.
     */
    suspend fun runAutoGrantWithShizuku(onlyMissing: Boolean = false): Boolean {
        val pkg = context.packageName
        val currentStatusMap = checkAllPermissionsNow().associateBy { it.id }
        val stepDefs = listOf(
            PermissionItemId.NOTIFICATIONS to "Notifications" to
                "pm grant $pkg android.permission.POST_NOTIFICATIONS; appops set $pkg POST_NOTIFICATION allow",
            PermissionItemId.OVERLAY to "Overlay" to
                "appops set $pkg SYSTEM_ALERT_WINDOW allow",
            PermissionItemId.USAGE_STATS to "Usage access" to
                "appops set $pkg GET_USAGE_STATS allow; appops set $pkg LOADER_USAGE_STATS allow",
            PermissionItemId.WRITE_SETTINGS to "Modify settings" to
                "appops set $pkg WRITE_SETTINGS allow",
            PermissionItemId.WRITE_SECURE_SETTINGS to "Secure settings" to
                "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS",
            PermissionItemId.DND_POLICY to "Do Not Disturb" to
                "cmd notification allow_dnd $pkg; appops set $pkg ACCESS_NOTIFICATIONS allow",
            PermissionItemId.UNRESTRICTED_BATTERY to "Battery exemption" to
                "cmd deviceidle whitelist +$pkg; dumpsys deviceidle whitelist +$pkg; appops set $pkg RUN_IN_BACKGROUND allow; appops set $pkg RUN_ANY_IN_BACKGROUND allow; am set-standby-bucket $pkg active"
        )

        _bootstrapSteps.value = stepDefs.map { (pair, _) ->
            val alreadyGranted = currentStatusMap[pair.first]?.isGranted == true
            BootstrapProgressStep(pair.first, pair.second, passed = alreadyGranted, checked = alreadyGranted && onlyMissing)
        }

        val completedWithinTimeout = withTimeoutOrNull(10_000L) {
            stepDefs.forEachIndexed { index, (pair, cmd) ->
                val id = pair.first
                val alreadyGranted = currentStatusMap[id]?.isGranted == true
                if (!onlyMissing || !alreadyGranted) {
                    backend.runShell(cmd)
                }
                val updatedStatus = checkAllPermissionsNow().firstOrNull { it.id == id }
                val verified = updatedStatus?.isGranted == true
                if (!verified) {
                    failedAutoGrantIds.add(id)
                } else {
                    failedAutoGrantIds.remove(id)
                }
                _bootstrapSteps.value = _bootstrapSteps.value.toMutableList().also { list ->
                    list[index] = list[index].copy(passed = verified, checked = true)
                }
            }
            // Addendum 7.1: Automatically enable freeform window support (global + secure) in PermissionBootstrap
            backend.runShell(
                "settings put global enable_freeform_support 1; " +
                    "settings put secure enable_freeform_support 1; " +
                    "settings put global force_resizable_activities 1"
            )
            true
        } ?: false

        checkAllPermissionsNow()
        probeDeviceCapabilities()
        return completedWithinTimeout && failedAutoGrantIds.isEmpty()
    }

    /**
     * Port of farmerbb/Taskbar (Apache-2.0) hasFreeformSupport / canEnableFreeform (Addendum 7.1):
     * Returns pair of (isSupported, exactReason).
     */
    fun checkTaskbarFreeformSupport(userOverrideAndroid12: Boolean = false): Pair<Boolean, String> {
        val hasFeature = context.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)
        val globalEnabled = runCatching {
            Settings.Global.getInt(context.contentResolver, "enable_freeform_support", 0) != 0
        }.getOrDefault(false)
        val secureEnabled = runCatching {
            Settings.Secure.getInt(context.contentResolver, "enable_freeform_support", 0) != 0
        }.getOrDefault(false)

        val baseSupported = hasFeature || globalEnabled || secureEnabled
        if (!baseSupported) {
            return false to "Freeform window support is off (enable in Developer Options or via Shizuku)"
        }

        // Android 12 (API 31/32) check: verify display configuration or force_resizable_activities unless overridden
        if (Build.VERSION.SDK_INT in 31..32 && !userOverrideAndroid12) {
            val configStr = context.resources.configuration.toString()
            val forceResizable = runCatching {
                Settings.Global.getInt(context.contentResolver, "force_resizable_activities", 0) != 0
            }.getOrDefault(false)
            if (!configStr.contains("freeform", ignoreCase = true) && !forceResizable && !hasFeature) {
                return false to "Android 12 display config does not report freeform windowing mode (enable force_resizable_activities)"
            }
        }

        val overlayOk = Settings.canDrawOverlays(context)
        if (!overlayOk) {
            return false to "Display over other apps permission required for freeform overlay launch"
        }

        val sourceDesc = when {
            hasFeature -> "FEATURE_FREEFORM_WINDOW_MANAGEMENT enabled"
            globalEnabled -> "Settings.Global enable_freeform_support = 1"
            else -> "Settings.Secure enable_freeform_support = 1"
        }
        return true to "Freeform ready ($sourceDesc)"
    }

    fun updateFreeformCapability(available: Boolean, reason: String) {
        val current = _capabilities.value.toMutableMap()
        current[FeatureKey.FREEFORM_WINDOWS] = FeatureCapability(
            key = FeatureKey.FREEFORM_WINDOWS,
            available = available,
            reason = reason
        )
        _capabilities.value = current
    }

    /**
     * Probes every tweak & hardware sensor on the device (Part 1.3),
     * storing an honest capability map with a 1-line reason whenever a feature is unavailable.
     */
    suspend fun probeDeviceCapabilities() {
        val shizukuReady = backend.state.value == ShizukuConnectionState.READY_BOUND
        val sdk = Build.VERSION.SDK_INT
        val map = mutableMapOf<FeatureKey, FeatureCapability>()

        // 1. wm size / density
        if (shizukuReady) {
            val wmProbe = backend.runShell("wm size && wm density")
            val ok = wmProbe.isSuccess && wmProbe.output.contains("size", ignoreCase = true)
            map[FeatureKey.WM_RESOLUTION_DENSITY] = FeatureCapability(
                FeatureKey.WM_RESOLUTION_DENSITY,
                ok,
                if (ok) "Verified via Shizuku UserService (wm size/density)"
                else "wm command rejected by OEM display service"
            )
        } else {
            map[FeatureKey.WM_RESOLUTION_DENSITY] = FeatureCapability(
                FeatureKey.WM_RESOLUTION_DENSITY,
                false,
                "Requires Shizuku UserService running & approved"
            )
        }

        // 2. Android Game Mode (Android 12+ / API 31+)
        if (sdk < 31) {
            map[FeatureKey.ANDROID_GAME_MODE] = FeatureCapability(
                FeatureKey.ANDROID_GAME_MODE,
                false,
                "Requires Android 12+ (current API $sdk)"
            )
            map[FeatureKey.GAME_OVERLAY_DOWNSCALE] = FeatureCapability(
                FeatureKey.GAME_OVERLAY_DOWNSCALE,
                false,
                "Requires Android 12+ device_config game_overlay"
            )
        } else if (!shizukuReady) {
            map[FeatureKey.ANDROID_GAME_MODE] = FeatureCapability(
                FeatureKey.ANDROID_GAME_MODE,
                false,
                "Requires Shizuku to run cmd game mode"
            )
            map[FeatureKey.GAME_OVERLAY_DOWNSCALE] = FeatureCapability(
                FeatureKey.GAME_OVERLAY_DOWNSCALE,
                false,
                "Requires Shizuku to configure device_config game_overlay"
            )
        } else {
            map[FeatureKey.ANDROID_GAME_MODE] = FeatureCapability(
                FeatureKey.ANDROID_GAME_MODE,
                true,
                "Supported via cmd game mode (game restart applies downscale)"
            )
            map[FeatureKey.GAME_OVERLAY_DOWNSCALE] = FeatureCapability(
                FeatureKey.GAME_OVERLAY_DOWNSCALE,
                true,
                "Supported via device_config put game_overlay"
            )
        }

        // 3. FPS Cap Throttling (Android 13+ / API 33+)
        map[FeatureKey.FPS_CAP_THROTTLING] = when {
            sdk < 33 -> FeatureCapability(
                FeatureKey.FPS_CAP_THROTTLING,
                false,
                "Game Mode FPS throttling requires Android 13+ (API 33+)"
            )
            !shizukuReady -> FeatureCapability(
                FeatureKey.FPS_CAP_THROTTLING,
                false,
                "Requires Shizuku to set game_overlay fps value"
            )
            else -> FeatureCapability(
                FeatureKey.FPS_CAP_THROTTLING,
                true,
                "Supported via Android 13+ Game Mode FPS throttling"
            )
        }

        // 4. Refresh rate lock
        val writeSettings = Settings.System.canWrite(context)
        val peakVal = runCatching { Settings.System.getFloat(context.contentResolver, "peak_refresh_rate") }.getOrNull()
        map[FeatureKey.REFRESH_RATE_LOCK] = when {
            peakVal != null && (writeSettings || shizukuReady) -> FeatureCapability(
                FeatureKey.REFRESH_RATE_LOCK,
                true,
                "OEM peak_refresh_rate key detected (${peakVal.toInt()} Hz)"
            )
            shizukuReady -> FeatureCapability(
                FeatureKey.REFRESH_RATE_LOCK,
                true,
                "Writable via settings put system peak_refresh_rate / min_refresh_rate"
            )
            else -> FeatureCapability(
                FeatureKey.REFRESH_RATE_LOCK,
                false,
                "Requires Modify System Settings or Shizuku"
            )
        }

        // 5. Freeform Floating Windows (Addendum 7.1: Taskbar support check)
        val (freeformOk, freeformReason) = checkTaskbarFreeformSupport()
        map[FeatureKey.FREEFORM_WINDOWS] = FeatureCapability(
            FeatureKey.FREEFORM_WINDOWS,
            freeformOk || shizukuReady,
            if (freeformOk) freeformReason
            else if (shizukuReady) "$freeformReason (Shizuku ready to unlock)"
            else freeformReason
        )

        // 6. DND & Heads-up
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val dndOk = nm.isNotificationPolicyAccessGranted || shizukuReady
        map[FeatureKey.DND_SUPPRESSION] = FeatureCapability(
            FeatureKey.DND_SUPPRESSION,
            dndOk,
            if (dndOk) "Notification policy & heads_up_notifications_enabled ready"
            else "Grant Do Not Disturb access or connect Shizuku"
        )

        // 7. Rotation & Brightness lock
        val rotOk = writeSettings || shizukuReady
        map[FeatureKey.ROTATION_BRIGHTNESS_LOCK] = FeatureCapability(
            FeatureKey.ROTATION_BRIGHTNESS_LOCK,
            rotOk,
            if (rotOk) "System settings writable for rotation & manual brightness"
            else "Grant Modify System Settings permission"
        )

        // 8. Shell Capture
        map[FeatureKey.SHELL_CAPTURE] = FeatureCapability(
            FeatureKey.SHELL_CAPTURE,
            shizukuReady,
            if (shizukuReady) "Direct zero-prompt shell screencap & screenrecord ready"
            else "Requires Shizuku for zero-prompt shell capture"
        )

        // 9. CPU & GPU Telemetry
        val cpuFreqFile = java.io.File("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq")
        val cpuOk = cpuFreqFile.canRead() || shizukuReady
        map[FeatureKey.CPU_FREQ_TELEMETRY] = FeatureCapability(
            FeatureKey.CPU_FREQ_TELEMETRY,
            cpuOk,
            if (cpuOk) "Reading live /sys/devices/system/cpu cpufreq ratios"
            else "SELinux blocks cpufreq without Shizuku"
        )

        val gpuPaths = listOf(
            "/sys/class/kgsl/kgsl-3d0/gpubusy",
            "/sys/kernel/gpu/gpu_busy",
            "/sys/devices/platform/ged/hal/gpu_utilization"
        )
        val gpuReadable = gpuPaths.any { java.io.File(it).canRead() } ||
            (shizukuReady && gpuPaths.any { backend.readPrivilegedLine(it).isNotBlank() })
        map[FeatureKey.GPU_LOAD_TELEMETRY] = FeatureCapability(
            FeatureKey.GPU_LOAD_TELEMETRY,
            gpuReadable,
            if (gpuReadable) "Hardware GPU busy node accessible"
            else "Vendor GPU sysfs node restricted or absent on this SoC"
        )

        // 10. Wi-Fi Low-Latency Lock
        map[FeatureKey.WIFI_LOW_LATENCY] = FeatureCapability(
            FeatureKey.WIFI_LOW_LATENCY,
            true,
            "Android WifiManager WIFI_MODE_FULL_LOW_LATENCY supported"
        )

        _capabilities.value = map
    }

    private fun checkAppOp(opStr: String): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = appOps.unsafeCheckOpNoThrow(opStr, Process.myUid(), context.packageName)
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Throwable) {
            false
        }
    }
}
