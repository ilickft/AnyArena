package com.example.system

import android.annotation.SuppressLint
import android.app.Application
import android.app.Instrumentation
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.graphics.Rect
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Fake "com.android.shell" application context, as used by scrcpy's server, so framework code that expects an
 * ActivityThread / application context works inside a plain shell-user process.
 */
@SuppressLint("PrivateApi", "BlockedPrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi")
internal class FakeShellContext(base: Context) : ContextWrapper(base) {
    override fun getPackageName(): String = "com.android.shell"
    override fun getOpPackageName(): String = "com.android.shell"
    override fun getApplicationContext(): Context = this
    override fun createPackageContext(packageName: String?, flags: Int): Context = this
    override fun getAttributionSource(): AttributionSource =
        AttributionSource.Builder(Process.SHELL_UID).setPackageName("com.android.shell").build()

    override fun getDeviceId(): Int = 0
}

/** Port of the relevant part of scrcpy's Workarounds: gives a shell process a usable ActivityThread. */
@SuppressLint("PrivateApi", "BlockedPrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi")
internal object ShellWorkarounds {
    private var fakeContext: Context? = null

    @Synchronized
    fun context(): Context {
        fakeContext?.let { return it }
        val atClass = Class.forName("android.app.ActivityThread")
        var activityThread = runCatching { atClass.getMethod("currentActivityThread").invoke(null) }.getOrNull()
        if (activityThread == null) {
            val ctor = atClass.getDeclaredConstructor().apply { isAccessible = true }
            activityThread = ctor.newInstance()
            atClass.getDeclaredField("sCurrentActivityThread").apply { isAccessible = true }.set(null, activityThread)
            atClass.getDeclaredField("mSystemThread").apply { isAccessible = true }.setBoolean(activityThread, true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val ccClass = Class.forName("android.app.ConfigurationController")
                val internal = Class.forName("android.app.ActivityThreadInternal")
                val cc = ccClass.getDeclaredConstructor(internal).apply { isAccessible = true }.newInstance(activityThread)
                atClass.getDeclaredField("mConfigurationController").apply { isAccessible = true }.set(activityThread, cc)
            }
        }
        val system = atClass.getDeclaredMethod("getSystemContext").invoke(activityThread) as Context
        val fake = FakeShellContext(system)
        runCatching {
            val bindClass = Class.forName("android.app.ActivityThread\$AppBindData")
            val bind = bindClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            val info = ApplicationInfo().apply { packageName = "com.android.shell" }
            bindClass.getDeclaredField("appInfo").apply { isAccessible = true }.set(bind, info)
            atClass.getDeclaredField("mBoundApplication").apply { isAccessible = true }.set(activityThread, bind)
        }
        runCatching {
            val app = Instrumentation.newApplication(Application::class.java, fake)
            atClass.getDeclaredField("mInitialApplication").apply { isAccessible = true }.set(activityThread, app)
        }
        fakeContext = fake
        return fake
    }
}

/**
 * Screen recorder in the style of scrcpy / adb: runs as the shell user, mirrors the display with a hidden
 * DisplayManager virtual display (or SurfaceControl) instead of MediaProjection, so it never interrupts other
 * recordings or screen shares. Video H.264, optional AAC audio (system playback or microphone), MP4 output.
 *
 * audioMode: 0 = none, 1 = system, 2 = microphone, 3 = both.
 */
@SuppressLint("PrivateApi", "BlockedPrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "MissingPermission")
class ShellScreenRecorder {
    private companion object {
        const val SAMPLE_RATE = 48000
    }

    private val active = AtomicBoolean(false)
    private val baseUs = AtomicLong(-1L)
    private val muxLock = Any()
    private val pending = ArrayList<Triple<Boolean, ByteArray, MediaCodec.BufferInfo>>()

    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var sinkDisplayToken: IBinder? = null
    private var muxerStarted = false
    private var videoTrack = -1
    private var audioTrack = -1
    private var wantAudio = false
    private var videoThread: Thread? = null
    private var audioThread: Thread? = null
    private var audioDrainThread: Thread? = null
    private var outputPath = ""

    fun isActive(): Boolean = active.get()

    @Synchronized
    fun start(path: String, scalePercent: Int, fps: Int, bitrateMbps: Int, audioMode: Int): String {
        if (active.get()) return "ERROR:Already recording"
        return try {
            val ctx = ShellWorkarounds.context()
            val (dispW, dispH) = displaySize()
            val percent = scalePercent.coerceIn(25, 100)
            val width = ((dispW * percent / 100) / 2) * 2
            val height = ((dispH * percent / 100) / 2) * 2
            File(path).parentFile?.mkdirs()
            outputPath = path
            muxer = MediaMuxer(path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val vFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateMbps.coerceIn(1, 100) * 1_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps.coerceIn(15, 120))
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 1_000_000L / fps.coerceIn(15, 120) * 2)
            }
            val venc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            venc.configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = venc.createInputSurface()
            venc.start()
            videoEncoder = venc

            createMirror(width, height, dispW, dispH, inputSurface!!)

            var sys: AudioRecord? = null
            var mic: AudioRecord? = null
            wantAudio = false
            if (audioMode != 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching {
                    if (audioMode == 1 || audioMode == 3) sys = createSystemAudioRecord(ctx)
                    if (audioMode == 2 || audioMode == 3) mic = createDirectAudioRecord(ctx, android.media.MediaRecorder.AudioSource.MIC)
                }
                wantAudio = sys != null || mic != null
            }
            if (wantAudio) {
                val aFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 2).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
                }
                val aenc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                aenc.configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                aenc.start()
                audioEncoder = aenc
            }

            active.set(true)
            videoThread = Thread({ drain(venc, true) }, "shell-rec-video").also { it.start() }
            if (wantAudio) {
                val aenc = audioEncoder!!
                audioThread = Thread({ audioLoop(aenc, sys, mic) }, "shell-rec-audio").also { it.start() }
                audioDrainThread = Thread({ drain(aenc, false) }, "shell-rec-audio-out").also { it.start() }
            }
            "OK"
        } catch (t: Throwable) {
            releaseAll()
            "ERROR:${t.javaClass.simpleName}: ${t.message}"
        }
    }

    @Synchronized
    fun stop(): String {
        if (!active.compareAndSet(true, false)) return "ERROR:Not recording"
        runCatching { videoEncoder?.signalEndOfInputStream() }
        runCatching { videoThread?.join(4_000L) }
        runCatching { audioThread?.join(2_000L) }
        runCatching { audioDrainThread?.join(2_000L) }
        synchronized(muxLock) {
            runCatching { if (muxerStarted) muxer?.stop() }
        }
        val path = outputPath
        releaseAll()
        val ok = File(path).let { it.exists() && it.length() > 1024 }
        return if (ok) "OK:$path" else "ERROR:Nothing was written"
    }

    // --- display / mirror ---------------------------------------------------------------------

    private fun displaySize(): Pair<Int, Int> {
        runCatching {
            val dmg = Class.forName("android.hardware.display.DisplayManagerGlobal").getMethod("getInstance").invoke(null)
            val info = dmg.javaClass.getMethod("getDisplayInfo", Int::class.javaPrimitiveType).invoke(dmg, 0)
            val w = info.javaClass.getField("logicalWidth").getInt(info)
            val h = info.javaClass.getField("logicalHeight").getInt(info)
            if (w > 0 && h > 0) return w to h
        }
        val out = Runtime.getRuntime().exec(arrayOf("sh", "-c", "wm size")).inputStream.bufferedReader().readText()
        val m = Regex("(\\d+)x(\\d+)").findAll(out).lastOrNull() ?: error("Cannot read display size")
        return m.groupValues[1].toInt() to m.groupValues[2].toInt()
    }

    private fun createMirror(width: Int, height: Int, dispW: Int, dispH: Int, surface: Surface) {
        try {
            val method = android.hardware.display.DisplayManager::class.java.getMethod(
                "createVirtualDisplay", String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Surface::class.java
            )
            virtualDisplay = method.invoke(null, "anyarena-rec", width, height, 0, surface) as VirtualDisplay
        } catch (first: Throwable) {
            // Fallback used by older ROMs: SurfaceControl display
            val sc = Class.forName("android.view.SurfaceControl")
            val token = sc.getMethod("createDisplay", String::class.java, Boolean::class.javaPrimitiveType)
                .invoke(null, "anyarena-rec", false) as IBinder
            sinkDisplayToken = token
            sc.getMethod("openTransaction").invoke(null)
            try {
                sc.getMethod("setDisplaySurface", IBinder::class.java, Surface::class.java).invoke(null, token, surface)
                sc.getMethod("setDisplayProjection", IBinder::class.java, Int::class.javaPrimitiveType, Rect::class.java, Rect::class.java)
                    .invoke(null, token, 0, Rect(0, 0, dispW, dispH), Rect(0, 0, width, height))
                sc.getMethod("setDisplayLayerStack", IBinder::class.java, Int::class.javaPrimitiveType).invoke(null, token, 0)
            } finally {
                sc.getMethod("closeTransaction").invoke(null)
            }
        }
    }

    // --- audio --------------------------------------------------------------------------------

    private fun pcmFormat(): AudioFormat = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(SAMPLE_RATE)
        .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
        .build()

    private fun createDirectAudioRecord(ctx: Context, source: Int): AudioRecord {
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val builder = AudioRecord.Builder()
        builder.setContext(ctx)
        builder.setAudioSource(source)
        builder.setAudioFormat(pcmFormat())
        if (min > 0) builder.setBufferSizeInBytes(8 * min)
        return builder.build()
    }

    /** System audio: AudioPolicy loop-back mix (Android 13+, keeps playing on the device), else REMOTE_SUBMIX. */
    private fun createSystemAudioRecord(ctx: Context): AudioRecord? {
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching { return createPlaybackCapture(ctx) }
        }
        return runCatching { createDirectAudioRecord(ctx, 8 /* REMOTE_SUBMIX */) }.getOrNull()
    }

    private fun createPlaybackCapture(ctx: Context): AudioRecord {
        val ruleClass = Class.forName("android.media.audiopolicy.AudioMixingRule")
        val ruleBuilderClass = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder")
        val ruleBuilder = ruleBuilderClass.getConstructor().newInstance()
        ruleBuilderClass.getMethod("setTargetMixRole", Int::class.javaPrimitiveType)
            .invoke(ruleBuilder, ruleClass.getField("MIX_ROLE_PLAYERS").getInt(null))
        val usages = intArrayOf(
            AudioAttributes.USAGE_ALARM, AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY,
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, AudioAttributes.USAGE_ASSISTANCE_SONIFICATION,
            AudioAttributes.USAGE_ASSISTANT, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_MEDIA,
            AudioAttributes.USAGE_NOTIFICATION, AudioAttributes.USAGE_NOTIFICATION_EVENT,
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE, AudioAttributes.USAGE_UNKNOWN,
            AudioAttributes.USAGE_VOICE_COMMUNICATION, AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING
        )
        val matchUsage = ruleClass.getField("RULE_MATCH_ATTRIBUTE_USAGE").getInt(null)
        val addRule = ruleBuilderClass.getMethod("addMixRule", Int::class.javaPrimitiveType, Any::class.java)
        usages.forEach { addRule.invoke(ruleBuilder, matchUsage, AudioAttributes.Builder().setUsage(it).build()) }
        ruleBuilderClass.getMethod("voiceCommunicationCaptureAllowed", Boolean::class.javaPrimitiveType).invoke(ruleBuilder, true)
        val rule = ruleBuilderClass.getMethod("build").invoke(ruleBuilder)

        val mixClass = Class.forName("android.media.audiopolicy.AudioMix")
        val mixBuilderClass = Class.forName("android.media.audiopolicy.AudioMix\$Builder")
        val mixBuilder = mixBuilderClass.getConstructor(ruleClass).newInstance(rule)
        mixBuilderClass.getMethod("setFormat", AudioFormat::class.java).invoke(mixBuilder, pcmFormat())
        // LOOP_BACK_RENDER: keep playing on the device while capturing
        mixBuilderClass.getMethod("setRouteFlags", Int::class.javaPrimitiveType)
            .invoke(mixBuilder, mixClass.getField("ROUTE_FLAG_LOOP_BACK_RENDER").getInt(null))
        val mix = mixBuilderClass.getMethod("build").invoke(mixBuilder)

        val policyClass = Class.forName("android.media.audiopolicy.AudioPolicy")
        val policyBuilderClass = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder")
        val policyBuilder = policyBuilderClass.getConstructor(Context::class.java).newInstance(ctx)
        policyBuilderClass.getMethod("addMix", mixClass).invoke(policyBuilder, mix)
        val policy = policyBuilderClass.getMethod("build").invoke(policyBuilder)
        val register = AudioManager::class.java.getDeclaredMethod("registerAudioPolicyStatic", policyClass)
            .apply { isAccessible = true }
        val result = register.invoke(null, policy) as Int
        if (result != 0) error("registerAudioPolicy returned $result")
        return policyClass.getMethod("createAudioRecordSink", mixClass).invoke(policy, mix) as AudioRecord
    }

    private fun audioLoop(enc: MediaCodec, sys: AudioRecord?, mic: AudioRecord?) {
        val chunk = 4096
        val sysBuf = ShortArray(chunk)
        val micBuf = ShortArray(chunk)
        var totalFrames = 0L
        try {
            sys?.startRecording()
            mic?.startRecording()
            val startUs = System.nanoTime() / 1000L
            baseUs.compareAndSet(-1L, startUs)
            while (active.get()) {
                val sysRead = sys?.read(sysBuf, 0, chunk) ?: 0
                val micRead = mic?.read(micBuf, 0, chunk) ?: 0
                val n = maxOf(sysRead, micRead)
                if (n <= 0) continue
                val mixed = ByteBuffer.allocate(n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until n) {
                    val a = if (i < sysRead) sysBuf[i].toInt() else 0
                    val b = if (i < micRead) micBuf[i].toInt() else 0
                    mixed.putShort((a + b).coerceIn(-32768, 32767).toShort())
                }
                mixed.flip()
                var offset = 0
                while (offset < mixed.limit() && active.get()) {
                    val idx = enc.dequeueInputBuffer(10_000L)
                    if (idx < 0) continue
                    val input = enc.getInputBuffer(idx) ?: continue
                    input.clear()
                    val size = minOf(input.remaining(), mixed.limit() - offset)
                    val slice = mixed.duplicate()
                    slice.position(offset)
                    slice.limit(offset + size)
                    input.put(slice)
                    val ptsUs = startUs + totalFrames * 1_000_000L / SAMPLE_RATE
                    enc.queueInputBuffer(idx, 0, size, ptsUs, 0)
                    totalFrames += size / 4
                    offset += size
                }
            }
            val idx = enc.dequeueInputBuffer(50_000L)
            if (idx >= 0) enc.queueInputBuffer(idx, 0, 0, System.nanoTime() / 1000L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        } catch (_: Throwable) {
        } finally {
            runCatching { sys?.stop(); sys?.release() }
            runCatching { mic?.stop(); mic?.release() }
        }
    }

    // --- muxing -------------------------------------------------------------------------------

    private fun drain(enc: MediaCodec, isVideo: Boolean) {
        val info = MediaCodec.BufferInfo()
        var idle = 0
        try {
            while (true) {
                val idx = enc.dequeueOutputBuffer(info, 10_000L)
                when {
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> synchronized(muxLock) {
                        val track = muxer!!.addTrack(enc.outputFormat)
                        if (isVideo) videoTrack = track else audioTrack = track
                        if (videoTrack >= 0 && (!wantAudio || audioTrack >= 0) && !muxerStarted) {
                            muxer?.start()
                            muxerStarted = true
                            pending.forEach { (v, bytes, bi) -> write(v, ByteBuffer.wrap(bytes), bi) }
                            pending.clear()
                        }
                    }
                    idx >= 0 -> {
                        val buf = enc.getOutputBuffer(idx)
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (buf != null && info.size > 0 && !config) {
                            baseUs.compareAndSet(-1L, info.presentationTimeUs)
                            val pts = (info.presentationTimeUs - baseUs.get()).coerceAtLeast(0L)
                            val out = MediaCodec.BufferInfo().apply { set(0, info.size, pts, info.flags) }
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val bytes = ByteArray(info.size)
                            buf.get(bytes)
                            synchronized(muxLock) {
                                if (muxerStarted) write(isVideo, ByteBuffer.wrap(bytes), out) else pending.add(Triple(isVideo, bytes, out))
                            }
                        }
                        enc.releaseOutputBuffer(idx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                    idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!active.get() && ++idle > 300) break
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun write(isVideo: Boolean, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        runCatching { muxer?.writeSampleData(if (isVideo) videoTrack else audioTrack, data, info) }
    }

    private fun releaseAll() {
        runCatching { virtualDisplay?.release() }
        sinkDisplayToken?.let { token ->
            runCatching { Class.forName("android.view.SurfaceControl").getMethod("destroyDisplay", IBinder::class.java).invoke(null, token) }
        }
        runCatching { videoEncoder?.stop() }
        runCatching { videoEncoder?.release() }
        runCatching { audioEncoder?.stop() }
        runCatching { audioEncoder?.release() }
        runCatching { inputSurface?.release() }
        runCatching { muxer?.release() }
        virtualDisplay = null
        sinkDisplayToken = null
        videoEncoder = null
        audioEncoder = null
        inputSurface = null
        muxer = null
        muxerStarted = false
        videoTrack = -1
        audioTrack = -1
        baseUs.set(-1L)
        pending.clear()
    }
}
