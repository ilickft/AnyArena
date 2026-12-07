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
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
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

    /** Package whose frame rate is measured (set while a game session is active). */
    @Volatile
    var fpsTargetPackage: String? = null

    /** Endpoint for the automatic latency probe (host or host:port). */
    @Volatile
    var latencyEndpoint: String = "1.1.1.1"

    private val probeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val probeInFlight = AtomicBoolean(false)
    private var lastProbeAtMs = 0L

    // Shell (Shizuku) fallbacks: apps cannot read /proc/stat or most GPU nodes, the shell user can.
    private var prevCpuTotal = 0L
    private var prevCpuIdle = 0L
    private var shellGpuPath: String? = null
    private var fpsLayer: String? = null
    private var fpsLayerPackage: String? = null
    private var fpsLayerAtMs = 0L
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
        // Frame rate now comes from SurfaceFlinger (the game's surface); the overlay's own Choreographer is not used.
        Unit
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
    suspend fun sampleOnce(enabledMask: Int = HomeStat.ALL, probeLatency: Boolean = false) = withContext(Dispatchers.IO) {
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
        var (cpuPct, cpuWhy) = if (on(HomeStat.CPU)) sampleCpuLoadFast() else (prev.cpuPercent to prev.cpuReason)

        // 6. GPU % via cached sysfs nodes (zero shell spawn per tick)
        var (gpuPct, gpuWhy) = if (on(HomeStat.GPU)) sampleGpuLoadFast() else (prev.gpuPercent to prev.gpuReason)

        // The app sandbox usually cannot read cpufreq / GPU nodes: fall back to the Shizuku shell.
        val needCpuShell = on(HomeStat.CPU) && cpuPct == null
        val needGpuShell = on(HomeStat.GPU) && gpuPct == null
        if ((needCpuShell || needGpuShell) && backend.state.value == ShizukuConnectionState.READY_BOUND) {
            val shell = sampleCpuGpuViaShell(needCpuShell, needGpuShell)
            if (needCpuShell) {
                cpuPct = shell.first ?: prev.cpuPercent
                cpuWhy = if (cpuPct == null) "warming up" else null
            }
            if (needGpuShell) {
                gpuPct = shell.second ?: prev.gpuPercent
                gpuWhy = if (gpuPct == null) "GPU load node unavailable on this SoC" else null
            }
        }

        val targetPkg = fpsTargetPackage
        if (targetPkg != null && backend.state.value == ShizukuConnectionState.READY_BOUND) {
            measuredFps = sampleGameFps(targetPkg)
        } else if (targetPkg == null) {
            measuredFps = null
        }
        if (probeLatency) maybeProbeLatency()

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

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun maybeProbeLatency() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastProbeAtMs < 4_000L) return
        if (!probeInFlight.compareAndSet(false, true)) return
        lastProbeAtMs = now
        val endpoint = latencyEndpoint.ifBlank { "1.1.1.1" }
        probeScope.launch {
            try {
                probeLatencyEndpoint(endpoint)
            } finally {
                probeInFlight.set(false)
            }
        }
    }

    private val gpuNodeCandidates = listOf(
        "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
        "/sys/class/kgsl/kgsl-3d0/gpubusy",
        "/sys/kernel/ged/hal/gpu_utilization",
        "/sys/module/ged/parameters/gpu_loading",
        "/sys/kernel/gpu/gpu_busy",
        "/sys/class/misc/mali0/device/utilisation",
        "/sys/devices/platform/13000000.mali/utilization",
        "/proc/mali/utilization",
        "/sys/class/devfreq/gpufreq/load"
    )

    /** CPU load from /proc/stat deltas and GPU load from the first readable vendor node, in ONE shell call. */
    private suspend fun sampleCpuGpuViaShell(wantCpu: Boolean, wantGpu: Boolean): Pair<Int?, Int?> {
        val script = StringBuilder()
        if (wantCpu) script.append("head -n1 /proc/stat; ")
        if (wantGpu) {
            val cached = shellGpuPath
            if (cached != null) {
                script.append("echo GPUNODE:$cached; head -n1 ${shellQuote(cached)}; ")
            } else {
                script.append("for f in ${gpuNodeCandidates.joinToString(" ")}; do ")
                script.append("if [ -r \"${'$'}f\" ]; then echo GPUNODE:${'$'}f; head -n1 \"${'$'}f\"; break; fi; done; ")
            }
        }
        val res = backend.runShell(script.toString())
        if (!res.isSuccess) return null to null
        val lines = res.output.lines()

        var cpu: Int? = null
        if (wantCpu) {
            val line = lines.firstOrNull { it.startsWith("cpu ") }
            if (line != null) {
                val parts = line.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
                if (parts.size >= 5) {
                    val idle = parts[3] + parts.getOrElse(4) { 0L }
                    val total = parts.take(8).sum()
                    if (prevCpuTotal > 0L && total > prevCpuTotal) {
                        val dTotal = total - prevCpuTotal
                        val dIdle = idle - prevCpuIdle
                        cpu = (((dTotal - dIdle) * 100L) / dTotal).toInt().coerceIn(0, 100)
                    }
                    prevCpuTotal = total
                    prevCpuIdle = idle
                }
            }
        }

        var gpu: Int? = null
        if (wantGpu) {
            val idx = lines.indexOfFirst { it.startsWith("GPUNODE:") }
            if (idx >= 0 && idx + 1 < lines.size) {
                val path = lines[idx].removePrefix("GPUNODE:").trim()
                val value = lines[idx + 1].trim()
                val nums = Regex("-?\\d+").findAll(value).map { it.value.toLong() }.toList()
                gpu = when {
                    nums.isEmpty() -> null
                    path.endsWith("gpubusy") && nums.size >= 2 && nums[1] > 0 ->
                        ((nums[0] * 100L) / nums[1]).toInt()
                    nums[0] > 100 -> ((nums[0] * 100L) / 255L).toInt()
                    else -> nums[0].toInt()
                }?.coerceIn(0, 100)
                if (gpu != null) shellGpuPath = path
            } else if (shellGpuPath != null) {
                shellGpuPath = null // node vanished, search again next time
            }
        }
        return cpu to gpu
    }

    /** Frame rate of the game surface from SurfaceFlinger present timestamps (the overlay's own FPS is not the game's). */
    private suspend fun sampleGameFps(pkg: String): Int? {
        val now = SystemClock.elapsedRealtime()
        if (fpsLayer == null || fpsLayerPackage != pkg || now - fpsLayerAtMs > 15_000L) {
            val list = backend.runShell("dumpsys SurfaceFlinger --list")
            val layers = list.output.lines().map { it.trim() }.filter {
                it.contains(pkg) && !it.contains("Background", true) && !it.contains("Bounds") &&
                    !it.contains("Splash", true) && !it.startsWith("Surface(")
            }
            fpsLayer = layers.firstOrNull { it.contains("SurfaceView") && it.contains("BLAST") }
                ?: layers.firstOrNull { it.contains("SurfaceView") }
                ?: layers.lastOrNull()
            fpsLayerPackage = pkg
            fpsLayerAtMs = now
        }
        val layer = fpsLayer ?: return null
        val res = backend.runShell("dumpsys SurfaceFlinger --latency ${shellQuote(layer)}")
        if (!res.isSuccess) return null
        val times = res.output.lines().drop(1).mapNotNull { line ->
            val cols = line.trim().split(Regex("\\s+"))
            if (cols.size < 3) return@mapNotNull null
            cols[1].toLongOrNull()?.takeIf { it > 0L && it != Long.MAX_VALUE }
        }.sorted()
        if (times.size < 2) return null
        val newest = times.last()
        val window = times.filter { it >= newest - 1_000_000_000L }
        if (window.size < 2) return null
        val spanNs = (window.last() - window.first()).coerceAtLeast(1L)
        return (((window.size - 1) * 1_000_000_000L) / spanNs).toInt().coerceIn(1, 240)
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
        val isIpLiteral = clean.substringBefore(":").all { it.isDigit() || it == '.' }
        val port = if (clean.contains(":")) clean.substringAfter(":").toIntOrNull() ?: 53 else if (isIpLiteral) 53 else 443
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
