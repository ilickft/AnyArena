package com.example.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Surface
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.RecordAudioSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Observable recorder state shared with the capture controller and the UI. */
data class RecorderState(
    val recording: Boolean = false,
    val message: String? = null,
    val files: List<String> = emptyList()
)

/**
 * Screen recorder built on MediaProjection (same approach as IslandRecorder): the projection consent is granted
 * silently through Shizuku (PROJECT_MEDIA app-op), video is encoded with MediaCodec and audio (system playback
 * capture and / or microphone) is mixed and encoded to AAC, all muxed into one MP4.
 * fps, bitrate, resolution and sound source come from the launcher settings.
 */
class ScreenRecorderService : Service() {
    companion object {
        const val ACTION_START = "com.anyarena.app.REC_START"
        const val ACTION_STOP = "com.anyarena.app.REC_STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL_ID = "anyarena_recorder_channel"
        private const val NOTIFICATION_ID = 4108
        private const val SAMPLE_RATE = 44100

        private val _state = MutableStateFlow(RecorderState())
        val state: StateFlow<RecorderState> = _state.asStateFlow()

        fun publishMessage(message: String) {
            _state.value = _state.value.copy(message = message)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val baseUs = AtomicLong(-1L)
    private val muxLock = Any()

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var muxerStarted = false
    private var videoTrack = -1
    private var audioTrack = -1
    private var wantAudio = false
    private val pendingSamples = ArrayList<Triple<Boolean, ByteArray, MediaCodec.BufferInfo>>()
    private var videoThread: Thread? = null
    private var audioThread: Thread? = null
    private var outputPath: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val code = intent.getIntExtra(EXTRA_CODE, 0)
                val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_DATA)
                }
                if (data == null || running.get()) {
                    stopSelf()
                } else {
                    startRecording(code, data)
                }
            }
            ACTION_STOP -> stopRecording("Recording saved")
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNow(withMic: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Screen recording", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 7, Intent(this, ScreenRecorderService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val open = PendingIntent.getActivity(
            this, 8, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_arena)
            .setContentTitle("AnyArena is recording the screen")
            .setContentText("Tap Stop to finish and save.")
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            if (withMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            startForeground(NOTIFICATION_ID, notification, type)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startRecording(resultCode: Int, data: Intent) {
        val graph = ArenaRuntimeGraph.get(applicationContext)
        val cfg = runBlocking { graph.preferences.settingsFlow.first() }
        val audio = cfg.recAudioSource
        wantAudio = audio != RecordAudioSource.OFF
        val micGranted = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (wantAudio && !micGranted) wantAudio = false
        val withMic = wantAudio && (audio == RecordAudioSource.MIC || audio == RecordAudioSource.BOTH)
        try {
            startForegroundNow(withMic)
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mp = requireNotNull(mpm.getMediaProjection(resultCode, data)) { "Screen capture permission was not granted" }
            projection = mp
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    handler.post { if (running.get()) stopRecording("Recording stopped") }
                }
            }, handler)

            val bounds = (getSystemService(Context.WINDOW_SERVICE) as WindowManager).maximumWindowMetrics.bounds
            val percent = cfg.recResolutionPercent.coerceIn(25, 100)
            val width = ((bounds.width() * percent / 100) / 2) * 2
            val height = ((bounds.height() * percent / 100) / 2) * 2
            val fps = cfg.recFps.coerceIn(15, 120)
            val bitrate = cfg.recBitrateMbps.coerceIn(1, 100) * 1_000_000

            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "AnyArena")
            dir.mkdirs()
            outputPath = File(dir, "AnyArena_Rec_${System.currentTimeMillis()}.mp4").absolutePath
            muxer = MediaMuxer(outputPath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val vFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 1_000_000L / fps * 2)
            }
            val venc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            venc.configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = venc.createInputSurface()
            venc.start()
            videoEncoder = venc

            virtualDisplay = mp.createVirtualDisplay(
                "AnyArenaRecorder", width, height, resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, inputSurface, null, handler
            )

            var sysRecord: AudioRecord? = null
            var micRecord: AudioRecord? = null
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
                val pcmFormat = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                    .build()
                val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
                val bufSize = (minBuf * 2).coerceAtLeast(8192)
                if (audio == RecordAudioSource.SYSTEM || audio == RecordAudioSource.BOTH) {
                    val capture = AudioPlaybackCaptureConfiguration.Builder(mp)
                        .addMatchingUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(android.media.AudioAttributes.USAGE_GAME)
                        .addMatchingUsage(android.media.AudioAttributes.USAGE_UNKNOWN)
                        .build()
                    sysRecord = AudioRecord.Builder()
                        .setAudioPlaybackCaptureConfig(capture)
                        .setAudioFormat(pcmFormat)
                        .setBufferSizeInBytes(bufSize)
                        .build()
                }
                if (audio == RecordAudioSource.MIC || audio == RecordAudioSource.BOTH) {
                    micRecord = AudioRecord.Builder()
                        .setAudioSource(MediaRecorder.AudioSource.MIC)
                        .setAudioFormat(pcmFormat)
                        .setBufferSizeInBytes(bufSize)
                        .build()
                }
            }

            running.set(true)
            _state.value = RecorderState(recording = true, message = "Recording…")
            videoThread = Thread({ drainEncoder(venc, true) }, "arena-rec-video").also { it.start() }
            if (wantAudio) {
                val aenc = audioEncoder!!
                audioThread = Thread({ audioLoop(aenc, sysRecord, micRecord) }, "arena-rec-audio").also { it.start() }
                Thread({ drainEncoder(aenc, false) }, "arena-rec-audio-out").start()
            }
        } catch (t: Throwable) {
            _state.value = RecorderState(recording = false, message = "Recording failed: ${t.message ?: t.javaClass.simpleName}")
            releaseAll()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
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
            while (running.get()) {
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
                while (offset < mixed.limit() && running.get()) {
                    val idx = enc.dequeueInputBuffer(10_000L)
                    if (idx < 0) continue
                    val input = enc.getInputBuffer(idx) ?: continue
                    input.clear()
                    val size = minOf(input.remaining(), mixed.limit() - offset)
                    val slice = mixed.duplicate()
                    slice.position(offset)
                    slice.limit(offset + size)
                    input.put(slice)
                    val frames = size / 4
                    val ptsUs = startUs + totalFrames * 1_000_000L / SAMPLE_RATE
                    enc.queueInputBuffer(idx, 0, size, ptsUs, 0)
                    totalFrames += frames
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

    private fun drainEncoder(enc: MediaCodec, isVideo: Boolean) {
        val info = MediaCodec.BufferInfo()
        var idleAfterStop = 0
        try {
            while (true) {
                val idx = enc.dequeueOutputBuffer(info, 10_000L)
                when {
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> synchronized(muxLock) {
                        val track = muxer!!.addTrack(enc.outputFormat)
                        if (isVideo) videoTrack = track else audioTrack = track
                        tryStartMuxer()
                    }
                    idx >= 0 -> {
                        val buf = enc.getOutputBuffer(idx)
                        val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (buf != null && info.size > 0 && !isConfig) {
                            baseUs.compareAndSet(-1L, info.presentationTimeUs)
                            val ptsUs = (info.presentationTimeUs - baseUs.get()).coerceAtLeast(0L)
                            val outInfo = MediaCodec.BufferInfo().apply { set(0, info.size, ptsUs, info.flags) }
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val bytes = ByteArray(info.size)
                            buf.get(bytes)
                            synchronized(muxLock) {
                                if (muxerStarted) {
                                    writeSample(isVideo, ByteBuffer.wrap(bytes), outInfo)
                                } else {
                                    pendingSamples.add(Triple(isVideo, bytes, outInfo))
                                }
                            }
                        }
                        enc.releaseOutputBuffer(idx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                    idx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        // After stop, give the encoder up to ~3 s to deliver EOS, then give up so the thread cannot hang.
                        if (!running.get()) {
                            idleAfterStop++
                            if (idleAfterStop > 300) break
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun tryStartMuxer() {
        val needAudio = wantAudio
        if (videoTrack >= 0 && (!needAudio || audioTrack >= 0) && !muxerStarted) {
            muxer?.start()
            muxerStarted = true
            pendingSamples.forEach { (isVideo, bytes, info) -> writeSample(isVideo, ByteBuffer.wrap(bytes), info) }
            pendingSamples.clear()
        }
    }

    private fun writeSample(isVideo: Boolean, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        runCatching { muxer?.writeSampleData(if (isVideo) videoTrack else audioTrack, data, info) }
    }

    private fun stopRecording(message: String) {
        if (!running.compareAndSet(true, false)) {
            stopSelf()
            return
        }
        Thread {
            runCatching { videoEncoder?.signalEndOfInputStream() }
            runCatching { videoThread?.join(4_000L) }
            runCatching { audioThread?.join(2_000L) }
            runCatching { Thread.sleep(300L) }
            synchronized(muxLock) {
                runCatching { if (muxerStarted) muxer?.stop() }
            }
            val path = outputPath
            releaseAll()
            val ok = File(path).let { it.exists() && it.length() > 1024 }
            if (ok) {
                runCatching { android.media.MediaScannerConnection.scanFile(applicationContext, arrayOf(path), null, null) }
            }
            _state.value = RecorderState(
                recording = false,
                message = if (ok) "$message: Movies/AnyArena/${File(path).name}" else "Recording stopped but nothing was saved",
                files = if (ok) listOf(path) else emptyList()
            )
            handler.post {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }.start()
    }

    private fun releaseAll() {
        runCatching { virtualDisplay?.release() }
        runCatching { videoEncoder?.stop() }
        runCatching { videoEncoder?.release() }
        runCatching { audioEncoder?.stop() }
        runCatching { audioEncoder?.release() }
        runCatching { inputSurface?.release() }
        runCatching { muxer?.release() }
        runCatching { projection?.stop() }
        virtualDisplay = null
        videoEncoder = null
        audioEncoder = null
        inputSurface = null
        muxer = null
        projection = null
        muxerStarted = false
        videoTrack = -1
        audioTrack = -1
        baseUs.set(-1L)
        pendingSamples.clear()
    }

    override fun onDestroy() {
        if (running.get()) {
            running.set(false)
            releaseAll()
            _state.value = _state.value.copy(recording = false)
        }
        super.onDestroy()
    }
}
