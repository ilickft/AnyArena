package com.example.system

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import androidx.annotation.Keep
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/**
 * Shizuku UserService implementation running in the privileged shell process (UID 2000).
 * Notice: ProcessBuilder is executed INSIDE the Shizuku UserService remote process,
 * NOT via the deprecated Shizuku.newProcess API.
 */
@Keep
class PrivilegedUserService @Keep constructor() : IPrivilegedService.Stub() {

    @Keep
    constructor(context: Context) : this()

    init {
        startLifecycleGuards()
    }

    override fun getUid(): Int = Process.myUid()

    private val shellRecorder = ShellScreenRecorder()

    override fun startShellRecording(path: String, scalePercent: Int, fps: Int, bitrateMbps: Int, audioMode: Int): String =
        shellRecorder.start(path, scalePercent, fps, bitrateMbps, audioMode)

    override fun stopShellRecording(): String = shellRecorder.stop()

    override fun isShellRecording(): Boolean = shellRecorder.isActive()

    private var inputService: Any? = null
    private var injectMethod: java.lang.reflect.Method? = null
    private var setDisplayIdMethod: java.lang.reflect.Method? = null

    /**
     * Injects a single-pointer touch event into [displayId] as the shell user (which holds INJECT_EVENTS).
     * Uses the IInputManager binder directly because InputManager.getInstance() needs an app context here.
     */
    override fun injectMotion(
        displayId: Int,
        action: Int,
        x: Float,
        y: Float,
        downTime: Long,
        eventTime: Long
    ): Boolean = runCatching {
        if (injectMethod == null) {
            val serviceManager = Class.forName("android.os.ServiceManager")
            val binder = serviceManager.getMethod("getService", String::class.java).invoke(null, "input") as IBinder
            val stub = Class.forName("android.hardware.input.IInputManager\$Stub")
            val svc = stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            inputService = svc
            injectMethod = svc!!.javaClass.getMethod(
                "injectInputEvent",
                android.view.InputEvent::class.java,
                Int::class.javaPrimitiveType
            )
            setDisplayIdMethod = android.view.MotionEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
        }
        val event = android.view.MotionEvent.obtain(downTime, eventTime, action, x, y, 1f, 1f, 0, 1f, 1f, 0, 0)
        event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        setDisplayIdMethod!!.invoke(event, displayId)
        val ok = injectMethod!!.invoke(inputService, event, 0) as? Boolean ?: false // 0 = INJECT_INPUT_EVENT_MODE_ASYNC
        event.recycle()
        ok
    }.getOrDefault(false)

    /**
     * Shizuku does not reliably stop non-daemon user services when the app process is killed (aggressive OEM
     * task killers), so every app launch used to leave another ~100 MB JVM behind. Two guards fix that:
     * 1. Reaper: on start, kill every OLDER `<app>:arena_privileged` process left over from previous launches.
     * 2. Watchdog: exit this service when the app's main process has been gone for ~30 s.
     */
    private fun startLifecycleGuards() {
        Thread({
            runCatching { Thread.sleep(1500L) }
            runCatching { reapOlderSiblings() }
            var misses = 0
            while (true) {
                runCatching { Thread.sleep(10_000L) }
                if (isMainProcessAlive()) misses = 0 else misses++
                if (misses >= 3) {
                    runCatching { if (shellRecorder.isActive()) shellRecorder.stop() }
                    exitProcess(0)
                }
            }
        }, "arena-service-guard").apply { isDaemon = true }.start()
    }

    private fun readCmdline(pid: String): String? =
        runCatching { File("/proc/$pid/cmdline").readText().substringBefore('\u0000') }.getOrNull()

    private fun startTime(pid: String): Long = runCatching {
        val stat = File("/proc/$pid/stat").readText()
        stat.substring(stat.lastIndexOf(')') + 2).split(' ')[19].toLong()
    }.getOrDefault(Long.MAX_VALUE)

    private fun processIds(): List<String> =
        File("/proc").list()?.filter { it.isNotEmpty() && it[0].isDigit() } ?: emptyList()

    private fun reapOlderSiblings() {
        val self = Process.myPid().toString()
        val serviceName = "${BuildConfig.APPLICATION_ID}:arena_privileged"
        val ourStart = startTime(self)
        processIds().forEach { pid ->
            if (pid == self) return@forEach
            if (readCmdline(pid) == serviceName && startTime(pid) < ourStart) {
                runCatching { Process.killProcess(pid.toInt()) }
            }
        }
    }

    private fun isMainProcessAlive(): Boolean {
        val target = BuildConfig.APPLICATION_ID
        var readable = false
        for (pid in processIds()) {
            val cmd = readCmdline(pid) ?: continue
            readable = true
            if (cmd == target) return true
        }
        // If /proc could not be read at all we cannot tell, so never self-destruct on that.
        return !readable
    }

    override fun executeCommand(command: String): String {
        var process: java.lang.Process? = null
        return try {
            val started = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            process = started
            val output = StringBuilder()
            BufferedReader(InputStreamReader(started.inputStream)).use { reader ->
                var line: String? = reader.readLine()
                while (line != null) {
                    output.append(line).append('\n')
                    line = reader.readLine()
                }
            }
            val exitCode = started.waitFor()
            "EXIT:$exitCode\n${output.toString().trim()}"
        } catch (t: Throwable) {
            "EXIT:-1\nERROR:${t.message}"
        } finally {
            // Never leave a child process or its pipes behind.
            runCatching { process?.destroy() }
        }
    }

    override fun readFileLine(path: String): String {
        return try {
            val file = File(path)
            if (file.exists() && file.canRead()) {
                file.useLines { it.firstOrNull() ?: "" }
            } else {
                ""
            }
        } catch (t: Throwable) {
            ""
        }
    }

    override fun destroy() {
        exitProcess(0)
    }
}

enum class ShizukuConnectionState {
    NOT_INSTALLED,
    INSTALLED_NOT_RUNNING,
    RUNNING_PERMISSION_NEEDED,
    READY_BOUND
}

data class ShellCommandResult(
    val exitCode: Int,
    val output: String
) {
    val isSuccess: Boolean get() = exitCode == 0
}

interface PrivilegedBackend {
    val state: StateFlow<ShizukuConnectionState>
    fun refreshState()
    fun requestPermission(requestCode: Int = 1001)
    suspend fun runShell(command: String): ShellCommandResult
    suspend fun readPrivilegedLine(path: String): String

    /** Touch injection into a (virtual) display through the privileged service. Blocking binder call: use off the UI thread. */
    fun injectMotion(displayId: Int, action: Int, x: Float, y: Float, downTime: Long, eventTime: Long): Boolean

    /** scrcpy-style recorder running inside the privileged (shell) process. Returns "OK" / "OK:path" / "ERROR:...". */
    fun startShellRecording(path: String, scalePercent: Int, fps: Int, bitrateMbps: Int, audioMode: Int): String
    fun stopShellRecording(): String
    fun isShellRecording(): Boolean
}

class ShizukuPrivilegedBackend(private val context: Context) : PrivilegedBackend {

    private val _state = MutableStateFlow(ShizukuConnectionState.NOT_INSTALLED)
    override val state: StateFlow<ShizukuConnectionState> = _state.asStateFlow()

    @Volatile
    private var userService: IPrivilegedService? = null

    var onBinderReadyCallback: (() -> Unit)? = null
    var onBinderLostCallback: (() -> Unit)? = null

    private val userServiceArgs = Shizuku.UserServiceArgs(
        ComponentName(context.packageName, PrivilegedUserService::class.java.name)
    )
        .daemon(false)
        .tag("arena_privileged")
        .processNameSuffix("arena_privileged")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)

    /**
     * Every Shizuku user service is a whole extra JVM process (~100 MB). Binding again while a bind is still
     * pending used to spawn duplicates (dozens of `arena_privileged` processes), so binds are single-flight.
     */
    private val bindInFlight = AtomicBoolean(false)

    @Volatile
    private var lastBindAttemptMs = 0L

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            bindInFlight.set(false)
            if (binder != null && binder.pingBinder()) {
                userService = IPrivilegedService.Stub.asInterface(binder)
                _state.value = ShizukuConnectionState.READY_BOUND
                onBinderReadyCallback?.invoke()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            userService = null
            bindInFlight.set(false)
            refreshState()
            onBinderLostCallback?.invoke()
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshState()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        userService = null
        bindInFlight.set(false)
        refreshState()
        onBinderLostCallback?.invoke()
    }

    private val requestPermissionResultListener =
        Shizuku.OnRequestPermissionResultListener { _, grantResult ->
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                bindUserService()
            } else {
                refreshState()
            }
        }

    init {
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(requestPermissionResultListener)
        }
        refreshState()
    }

    override fun refreshState() {
        val shizukuInstalled = isShizukuPackageInstalled()
        try {
            if (!Shizuku.pingBinder()) {
                _state.value = if (shizukuInstalled) {
                    ShizukuConnectionState.INSTALLED_NOT_RUNNING
                } else {
                    ShizukuConnectionState.NOT_INSTALLED
                }
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                if (userService == null) {
                    bindUserService()
                }
                _state.value = ShizukuConnectionState.READY_BOUND
            } else {
                _state.value = ShizukuConnectionState.RUNNING_PERMISSION_NEEDED
            }
        } catch (t: Throwable) {
            _state.value = if (shizukuInstalled) {
                ShizukuConnectionState.INSTALLED_NOT_RUNNING
            } else {
                ShizukuConnectionState.NOT_INSTALLED
            }
        }
    }

    private fun isShizukuPackageInstalled(): Boolean {
        return try {
            context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun bindUserService() {
        if (userService != null) return
        val now = SystemClock.elapsedRealtime()
        if (!bindInFlight.compareAndSet(false, true)) {
            // A bind is already pending. Only retry if it looks stuck.
            if (now - lastBindAttemptMs < BIND_RETRY_MS) return
        }
        lastBindAttemptMs = now
        try {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
        } catch (t: Throwable) {
            bindInFlight.set(false)
            _state.value = ShizukuConnectionState.RUNNING_PERMISSION_NEEDED
        }
    }

    private companion object {
        const val BIND_RETRY_MS = 8_000L
    }

    override fun requestPermission(requestCode: Int) {
        try {
            if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(requestCode)
            } else {
                refreshState()
            }
        } catch (_: Throwable) {
            refreshState()
        }
    }

    override suspend fun runShell(command: String): ShellCommandResult = withContext(Dispatchers.IO) {
        var svc = userService
        if (svc == null) {
            runCatching {
                if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                    withContext(Dispatchers.Main) { bindUserService() }
                    var attempts = 0
                    while (userService == null && attempts < 28) {
                        kotlinx.coroutines.delay(50L)
                        attempts++
                    }
                    svc = userService
                }
            }
        }
        if (svc == null) {
            return@withContext ShellCommandResult(-1, "Shizuku UserService not bound")
        }
        try {
            val raw = svc!!.executeCommand(command)
            val firstNewline = raw.indexOf('\n')
            if (raw.startsWith("EXIT:") && firstNewline > 5) {
                val code = raw.substring(5, firstNewline).toIntOrNull() ?: -1
                val body = raw.substring(firstNewline + 1)
                ShellCommandResult(code, body)
            } else {
                ShellCommandResult(0, raw)
            }
        } catch (t: Throwable) {
            ShellCommandResult(-1, t.message ?: "IPC failure")
        }
    }

    override fun startShellRecording(path: String, scalePercent: Int, fps: Int, bitrateMbps: Int, audioMode: Int): String =
        runCatching {
            userService?.startShellRecording(path, scalePercent, fps, bitrateMbps, audioMode) ?: "ERROR:Privileged service not connected"
        }.getOrElse { "ERROR:${it.message}" }

    override fun stopShellRecording(): String =
        runCatching { userService?.stopShellRecording() ?: "ERROR:Privileged service not connected" }.getOrElse { "ERROR:${it.message}" }

    override fun isShellRecording(): Boolean =
        runCatching { userService?.isShellRecording() ?: false }.getOrDefault(false)

    override fun injectMotion(displayId: Int, action: Int, x: Float, y: Float, downTime: Long, eventTime: Long): Boolean =
        runCatching {
            userService?.injectMotion(displayId, action, x, y, downTime, eventTime) ?: false
        }.getOrDefault(false)

    override suspend fun readPrivilegedLine(path: String): String = withContext(Dispatchers.IO) {
        val svc = userService ?: return@withContext ""
        runCatching { svc.readFileLine(path) }.getOrDefault("")
    }
}
