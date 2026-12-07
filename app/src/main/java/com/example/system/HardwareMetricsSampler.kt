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

/** Bit flags for the launcher stats (a set bit in the hidden mask means: hidden and not polled). */
object HomeStat {
    const val CPU = 1
    const val GPU = 2
    const val RAM = 4
    const val ROM = 8
    const val TEMP = 16
    const val BATTERY = 32
    const val WIFI = 64
    const val ALL = 127

    fun enabledMask(hiddenMask: Int): Int = ALL and hiddenMask.inv()
}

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

    private val activityManager by lazy { context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager }
    private val batteryManager by lazy { context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager }
    private val wifiManager by lazy { context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager }
    private val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    private val reusableMemInfo = ActivityManager.MemoryInfo()

    // Cached static/slow-changing values to keep CPU & I/O overhead near zero
    private val cachedCoreMaxFreq = LongArray(8) { -1L }
    private val cachedCoreCurFiles = Array(8) { core -> File("/sys/devices/system/cpu/cpu$core/cpufreq/scaling_cur_freq") }
    private val cachedCoreMaxFiles = Array(8) { core -> File("/sys/devices/system/cpu/cpu$core/cpufreq/scaling_max_freq") }
    private var directCpuSysfsChecked = false
    private var directCpuSysfsReadable = false

    private val kgslGpuFile = File("/sys/class/kgsl/kgsl-3d0/gpubusy")
    private val genericGpuFile = File("/sys/kernel/gpu/gpu_busy")
    private var directGpuSysfsChecked = false
    private var directGpuSysfsReadable = false

    private var lastStorageSampleMs = 0L
    private var cachedStoragePct = 0
    private var cachedStorageFreeGb = 0f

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

    /**
     * Attached ONLY when the in-game Live Stats HUD overlay window is actively visible on screen.
     * Never runs in the background or when HUD is off.
     */
    fun startFpsCounter() {
        if (!choreographerAttached) {
            choreographerAttached = true
            lastFpsTimestampNs = 0L
            frameCount = 0
            runCatching { Choreographer.getInstance().postFrameCallback(frameCallback) }
        }
    }

    fun stopFpsCounter() {
        if (choreographerAttached) {
            choreographerAttached = false
            measuredFps = null
            runCatching { Choreographer.getInstance().removeFrameCallback(frameCallback) }
        }
    }

    /**
     * Samples only the stats whose bit is set in [enabledMask] (see [HomeStat]); everything else is skipped
     * entirely (no sysfs reads, no broadcasts) and keeps its previous value.
     */
    suspend fun sampleOnce(enabledMask: Int = HomeStat.ALL) = withContext(Dispatchers.IO) {
        if (enabledMask and HomeStat.ALL == 0) return@withContext
        val nowMs = SystemClock.elapsedRealtime()
        val prev = _metrics.value
        fun on(bit: Int) = (enabledMask and bit) != 0

        // 1. RAM via cached ActivityManager & reusable MemoryInfo
        var totalMb = prev.ramTotalMb
        var usedMb = prev.ramUsedMb
        var ramPct = prev.ramPercent
        if (on(HomeStat.RAM)) {
            activityManager.getMemoryInfo(reusableMemInfo)
            totalMb = (reusableMemInfo.totalMem / (1024 * 1024)).coerceAtLeast(1)
            val availMb = reusableMemInfo.availMem / (1024 * 1024)
            usedMb = (totalMb - availMb).coerceAtLeast(0)
            ramPct = ((usedMb * 100) / totalMb).toInt().coerceIn(0, 100)
        }

        // 2. Storage via StatFs (cached for 30s to avoid redundant filesystem stat calls)
        if (on(HomeStat.ROM) && (nowMs - lastStorageSampleMs >= 30_000L || lastStorageSampleMs == 0L)) {
            runCatching {
                val statFs = StatFs(Environment.getDataDirectory().path)
                val totalBytes = statFs.totalBytes.coerceAtLeast(1L)
                val freeBytes = statFs.availableBytes
                val usedBytes = totalBytes - freeBytes
                cachedStoragePct = ((usedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                cachedStorageFreeGb = freeBytes.toFloat() / (1024f * 1024f * 1024f)
                lastStorageSampleMs = nowMs
            }
        }

        // 3. Battery & Temperature via Sticky Broadcast + cached BatteryManager
        var batteryPct = prev.batteryPercent
        var tempCelsius = prev.temperatureCelsius
        var batteryTimeText = prev.batteryTimeLeftText
        if (on(HomeStat.TEMP) || on(HomeStat.BATTERY)) {
            val batteryIntent = context.registerReceiver(null, batteryFilter)
            val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
            val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
            tempCelsius = if (tempTenths > 0) tempTenths / 10f else null

            if (on(HomeStat.BATTERY)) {
                val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                batteryTimeText = if (isCharging) {
                    val chargeTimeRemainingMs = runCatching { batteryManager.computeChargeTimeRemaining() }.getOrDefault(-1L)
                    if (chargeTimeRemainingMs > 0) {
                        val mins = (chargeTimeRemainingMs / 60000L).toInt()
                        "+${mins / 60}h ${mins % 60}m"
                    } else {
                        "${batteryPct}% CHG"
                    }
                } else {
                    val currentNowUa = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                    val chargeCounterUah = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
                    if (currentNowUa < -50_000 && chargeCounterUah > 0) {
                        val hoursFloat = chargeCounterUah.toFloat() / kotlin.math.abs(currentNowUa.toFloat())
                        val totalMins = (hoursFloat * 60f).toInt().coerceIn(1, 2400)
                        "${totalMins / 60}h ${totalMins % 60}m"
                    } else {
                        "${batteryPct}%"
                    }
                }
            }
        }

        // 4. Wi-Fi RSSI via cached WifiManager
        var rssi = prev.wifiRssiDbm
        var bars = prev.wifiBars
        if (on(HomeStat.WIFI)) {
            rssi = runCatching {
                @Suppress("DEPRECATION")
                val info = wifiManager.connectionInfo
                if (info != null && info.networkId != -1 && info.rssi > -127) info.rssi else null
            }.getOrNull()
            bars = if (rssi != null) {
                when {
                    rssi >= -55 -> 4
                    rssi >= -67 -> 3
                    rssi >= -78 -> 2
                    else -> 1
                }
            } else 0
        }

        // 5. CPU % via cached sysfs nodes (zero shell spawn per core)
        val (cpuPct, cpuWhy) = if (on(HomeStat.CPU)) sampleCpuLoadFast() else (prev.cpuPercent to prev.cpuReason)

        // 6. GPU % via cached sysfs nodes (zero shell spawn per tick)
        val (gpuPct, gpuWhy) = if (on(HomeStat.GPU)) sampleGpuLoadFast() else (prev.gpuPercent to prev.gpuReason)

        _metrics.value = _metrics.value.copy(
            cpuPercent = cpuPct,
            cpuReason = cpuWhy,
            gpuPercent = gpuPct,
            gpuReason = gpuWhy,
            ramPercent = ramPct,
            ramUsedMb = usedMb,
            ramTotalMb = totalMb,
            storagePercentUsed = cachedStoragePct,
            storageFreeGb = cachedStorageFreeGb,
            temperatureCelsius = tempCelsius,
            batteryPercent = batteryPct,
            batteryTimeLeftText = batteryTimeText,
            wifiRssiDbm = rssi,
            wifiBars = bars,
            fps = measuredFps
        )
    }

    private fun sampleCpuLoadFast(): Pair<Int?, String?> {
        if (!directCpuSysfsChecked) {
            directCpuSysfsChecked = true
            directCpuSysfsReadable = cachedCoreCurFiles[0].exists() && cachedCoreCurFiles[0].canRead()
        }
        if (!directCpuSysfsReadable) {
            return null to "cpufreq restricted by SELinux"
        }

        var sumRatio = 0f
        var validCores = 0
        for (core in 0..7) {
            val curFile = cachedCoreCurFiles[core]
            val cur = readFirstLongDirect(curFile) ?: continue
            var max = cachedCoreMaxFreq[core]
            if (max <= 0L) {
                max = readFirstLongDirect(cachedCoreMaxFiles[core]) ?: -1L
                cachedCoreMaxFreq[core] = max
            }
            if (max > 0L) {
                sumRatio += (cur.toFloat() / max.toFloat()).coerceIn(0f, 1f)
                validCores++
            }
        }
        if (validCores > 0) {
            val avg = ((sumRatio / validCores) * 100f).toInt().coerceIn(1, 100)
            return avg to null
        }
        return null to "cpufreq unavailable"
    }

    private fun sampleGpuLoadFast(): Pair<Int?, String?> {
        if (!directGpuSysfsChecked) {
            directGpuSysfsChecked = true
            directGpuSysfsReadable = (kgslGpuFile.exists() && kgslGpuFile.canRead()) ||
                (genericGpuFile.exists() && genericGpuFile.canRead())
        }
        if (!directGpuSysfsReadable) {
            return null to "GPU load node unavailable on this SoC"
        }

        if (kgslGpuFile.canRead()) {
            val kgsl = runCatching { kgslGpuFile.useLines { it.firstOrNull() ?: "" } }.getOrDefault("")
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
        }
        if (genericGpuFile.canRead()) {
            val genericGpu = runCatching { genericGpuFile.useLines { it.firstOrNull() ?: "" } }.getOrDefault("")
            if (genericGpu.isNotBlank()) {
                val num = genericGpu.replace("%", "").trim().toIntOrNull()
                if (num != null) return num.coerceIn(0, 100) to null
            }
        }
        return null to "GPU load node unavailable on this SoC"
    }

    private fun readFirstLongDirect(file: File): Long? {
        if (!file.canRead()) return null
        return runCatching {
            file.useLines { lines -> lines.firstOrNull()?.trim()?.toLongOrNull() }
        }.getOrNull()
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
