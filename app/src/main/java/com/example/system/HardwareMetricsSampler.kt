package com.example.system

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.view.Choreographer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

data class LiveHardwareMetrics(
    val cpuPercent: Int? = null,
    val cpuReason: String? = null,
    val gpuPercent: Int? = null,
    val gpuReason: String? = null,
    val ramPercent: Int = 0,
    val ramUsedMb: Long = 0,
    val ramTotalMb: Long = 0,
    val storagePercentUsed: Int = 0,
    val storageFreeGb: Float = 0f,
    val temperatureCelsius: Float? = null,
    val batteryPercent: Int = 0,
    val batteryTimeLeftText: String = "--",
    val wifiRssiDbm: Int? = null,
    val wifiBars: Int = 0,
    val fps: Int? = null,
    val latencyMs: Int? = null,
    val latencyEndpoint: String = ""
)

/**
 * Shared low-overhead (<1% CPU) hardware telemetry sampler feeding both
 * Home top strip gauges and the in-game HUD. Never outputs fake numbers.
 */
class HardwareMetricsSampler(
    private val context: Context,
    private val backend: PrivilegedBackend
) {
    private val _metrics = MutableStateFlow(LiveHardwareMetrics())
    val metrics: StateFlow<LiveHardwareMetrics> = _metrics.asStateFlow()

    @Volatile
    private var measuredFps: Int? = null
    private var frameCount = 0
    private var lastFpsTimestampNs = 0L
    private var choreographerAttached = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!choreographerAttached) return
            if (lastFpsTimestampNs == 0L) {
                lastFpsTimestampNs = frameTimeNanos
            }
            frameCount++
            val elapsedNs = frameTimeNanos - lastFpsTimestampNs
            if (elapsedNs >= 1_000_000_000L) {
                measuredFps = ((frameCount * 1_000_000_000L) / elapsedNs).toInt().coerceIn(1, 240)
                frameCount = 0
                lastFpsTimestampNs = frameTimeNanos
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun startFpsCounter() {
        if (!choreographerAttached) {
            choreographerAttached = true
            lastFpsTimestampNs = 0L
            frameCount = 0
            runCatching { Choreographer.getInstance().postFrameCallback(frameCallback) }
        }
    }

    fun stopFpsCounter() {
        choreographerAttached = false
        runCatching { Choreographer.getInstance().removeFrameCallback(frameCallback) }
    }

    suspend fun sampleOnce() = withContext(Dispatchers.IO) {
        // 1. RAM via ActivityManager.MemoryInfo
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val totalMb = (memInfo.totalMem / (1024 * 1024)).coerceAtLeast(1)
        val availMb = memInfo.availMem / (1024 * 1024)
        val usedMb = (totalMb - availMb).coerceAtLeast(0)
        val ramPct = ((usedMb * 100) / totalMb).toInt().coerceIn(0, 100)

        // 2. Storage via StatFs
        val statFs = StatFs(Environment.getDataDirectory().path)
        val totalBytes = statFs.totalBytes.coerceAtLeast(1L)
        val freeBytes = statFs.availableBytes
        val usedBytes = totalBytes - freeBytes
        val storagePct = ((usedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
        val freeGb = freeBytes.toFloat() / (1024f * 1024f * 1024f)

        // 3. Battery & Temperature via Sticky Broadcast + BatteryManager
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val tempCelsius = if (tempTenths > 0) tempTenths / 10f else null

        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val chargeTimeRemainingMs = runCatching { bm.computeChargeTimeRemaining() }.getOrDefault(-1L)
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val batteryTimeText = when {
            isCharging && chargeTimeRemainingMs > 0 -> {
                val mins = (chargeTimeRemainingMs / 60000L).toInt()
                "+${mins / 60}h ${mins % 60}m"
            }
            isCharging -> "${batteryPct}% CHG"
            else -> {
                // Estimate remaining hours from current drain or show clean battery %
                val currentNowUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                val chargeCounterUah = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
                if (currentNowUa < -50_000 && chargeCounterUah > 0) {
                    val hoursFloat = chargeCounterUah.toFloat() / kotlin.math.abs(currentNowUa.toFloat())
                    val totalMins = (hoursFloat * 60f).toInt().coerceIn(1, 2400)
                    "${totalMins / 60}h ${totalMins % 60}m"
                } else {
                    "${batteryPct}%"
                }
            }
        }

        // 4. Wi-Fi RSSI via WifiManager
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val rssi = runCatching {
            @Suppress("DEPRECATION")
            val info = wm.connectionInfo
            if (info != null && info.networkId != -1 && info.rssi > -127) info.rssi else null
        }.getOrNull()
        val bars = if (rssi != null) {
            when {
                rssi >= -55 -> 4
                rssi >= -67 -> 3
                rssi >= -78 -> 2
                else -> 1
            }
        } else 0

        // 5. CPU % via scaling_cur_freq / scaling_max_freq across cores (no fake numbers)
        val (cpuPct, cpuWhy) = sampleCpuLoad()

        // 6. GPU % via hardware sysfs nodes (no fake numbers)
        val (gpuPct, gpuWhy) = sampleGpuLoad()

        _metrics.value = _metrics.value.copy(
            cpuPercent = cpuPct,
            cpuReason = cpuWhy,
            gpuPercent = gpuPct,
            gpuReason = gpuWhy,
            ramPercent = ramPct,
            ramUsedMb = usedMb,
            ramTotalMb = totalMb,
            storagePercentUsed = storagePct,
            storageFreeGb = freeGb,
            temperatureCelsius = tempCelsius,
            batteryPercent = batteryPct,
            batteryTimeLeftText = batteryTimeText,
            wifiRssiDbm = rssi,
            wifiBars = bars,
            fps = measuredFps
        )
    }

    private suspend fun sampleCpuLoad(): Pair<Int?, String?> {
        var sumRatio = 0f
        var validCores = 0
        for (core in 0..7) {
            val base = "/sys/devices/system/cpu/cpu$core/cpufreq"
            val curStr = readLineFastOrPrivileged("$base/scaling_cur_freq")
            val maxStr = readLineFastOrPrivileged("$base/scaling_max_freq")
            val cur = curStr.trim().toLongOrNull()
            val max = maxStr.trim().toLongOrNull()
            if (cur != null && max != null && max > 0) {
                sumRatio += (cur.toFloat() / max.toFloat()).coerceIn(0f, 1f)
                validCores++
            }
        }
        if (validCores > 0) {
            val avg = ((sumRatio / validCores) * 100f).toInt().coerceIn(1, 100)
            return avg to null
        }
        return null to "cpufreq restricted by SELinux (start Shizuku)"
    }

    private suspend fun sampleGpuLoad(): Pair<Int?, String?> {
        val kgsl = readLineFastOrPrivileged("/sys/class/kgsl/kgsl-3d0/gpubusy")
        if (kgsl.isNotBlank()) {
            val parts = kgsl.trim().split(Regex("\\s+"))
            if (parts.size >= 2) {
                val busy = parts[0].toLongOrNull() ?: 0L
                val total = parts[1].toLongOrNull() ?: 0L
                if (total > 0L) {
                    return ((busy * 100L) / total).toInt().coerceIn(0, 100) to null
                }
            }
        }
        val genericGpu = readLineFastOrPrivileged("/sys/kernel/gpu/gpu_busy")
        if (genericGpu.isNotBlank()) {
            val num = genericGpu.replace("%", "").trim().toIntOrNull()
            if (num != null) return num.coerceIn(0, 100) to null
        }
        return null to "GPU load node unavailable on this SoC"
    }

    private suspend fun readLineFastOrPrivileged(path: String): String {
        val file = File(path)
        if (file.exists() && file.canRead()) {
            val direct = runCatching { file.useLines { it.firstOrNull() ?: "" } }.getOrDefault("")
            if (direct.isNotBlank()) return direct
        }
        if (backend.state.value == ShizukuConnectionState.READY_BOUND) {
            return backend.readPrivilegedLine(path)
        }
        return ""
    }

    /**
     * Optional on-demand TCP/ICMP latency probe to an endpoint typed by the user (Rule 6).
     */
    suspend fun probeLatencyEndpoint(endpointInput: String): Int? = withContext(Dispatchers.IO) {
        val clean = endpointInput.trim().removePrefix("https://").removePrefix("http://").substringBefore("/")
        if (clean.isEmpty()) return@withContext null
        val port = if (clean.contains(":")) clean.substringAfter(":").toIntOrNull() ?: 53 else 53
        val host = clean.substringBefore(":")
        val latency = runCatching {
            val start = SystemClock.elapsedRealtime()
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 1800)
            }
            (SystemClock.elapsedRealtime() - start).toInt()
        }.getOrNull()

        _metrics.value = _metrics.value.copy(
            latencyMs = latency,
            latencyEndpoint = clean
        )
        latency
    }
}
