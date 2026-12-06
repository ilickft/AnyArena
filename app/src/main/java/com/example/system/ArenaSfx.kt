package com.example.system

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.SystemClock
import com.example.R

/**
 * Lightweight sound effect engine for AnyArena.
 *
 * - Short UI sounds go through a [SoundPool] (low latency, no audio focus requested, so game audio is never interrupted).
 * - The boot sting plays through a one-shot [MediaPlayer].
 * - The enabled flag is mirrored into SharedPreferences so the very first boot sound respects the
 *   user's choice before DataStore has finished loading.
 */
object ArenaSfx {
    private const val PREFS = "arena_sfx"
    private const val KEY_ENABLED = "enabled"
    private const val TAP_DEBOUNCE_MS = 60L

    @Volatile
    private var enabled = true
    private var pool: SoundPool? = null
    private val soundIds = HashMap<Int, Int>()
    private val loadedIds = HashSet<Int>()
    private var boot: MediaPlayer? = null

    @Volatile
    private var lastTapMs = 0L

    @Synchronized
    fun init(context: Context) {
        if (pool != null) return
        val app = context.applicationContext
        enabled = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val sp = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attrs).build()
        sp.setOnLoadCompleteListener { _, id, status ->
            if (status == 0) synchronized(loadedIds) { loadedIds.add(id) }
        }
        intArrayOf(
            R.raw.sfx_tap,
            R.raw.sfx_focus,
            R.raw.sfx_launch,
            R.raw.sfx_open,
            R.raw.sfx_close
        ).forEach { res -> soundIds[res] = sp.load(app, res, 1) }
        pool = sp
    }

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, value)
            .apply()
        if (!value) stopBoot()
    }

    val isEnabled: Boolean get() = enabled

    private fun play(res: Int, volume: Float) {
        if (!enabled) return
        val sp = pool ?: return
        val id = soundIds[res] ?: return
        val ready = synchronized(loadedIds) { loadedIds.contains(id) }
        if (!ready) return
        sp.play(id, volume, volume, 1, 0, 1f)
    }

    fun tap() {
        val now = SystemClock.uptimeMillis()
        if (now - lastTapMs < TAP_DEBOUNCE_MS) return
        lastTapMs = now
        play(R.raw.sfx_tap, 0.7f)
    }

    fun focus() = play(R.raw.sfx_focus, 0.6f)
    fun launch() = play(R.raw.sfx_launch, 0.9f)
    fun panelOpen() = play(R.raw.sfx_open, 0.7f)
    fun panelClose() = play(R.raw.sfx_close, 0.6f)

    @Synchronized
    fun startBoot(context: Context) {
        if (!enabled) return
        stopBoot()
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val mp = MediaPlayer.create(
                context.applicationContext,
                R.raw.boot_thriller,
                attrs,
                AudioManager.AUDIO_SESSION_ID_GENERATE
            ) ?: return
            mp.setOnCompletionListener { player ->
                runCatching { player.release() }
                synchronized(this) { if (boot === player) boot = null }
            }
            mp.start()
            boot = mp
        }
    }

    @Synchronized
    fun stopBoot() {
        val mp = boot ?: return
        boot = null
        runCatching { if (mp.isPlaying) mp.stop() }
        runCatching { mp.release() }
    }
}
