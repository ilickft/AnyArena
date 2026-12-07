package com.example.system

import android.content.Context
import android.content.pm.PackageManager

/** A streaming / video app shown in the launcher's Video Hub and given the video toolbox. */
data class VideoAppItem(val packageName: String, val title: String)

/**
 * Streaming-app list, managed like the game library: starts from known apps that are installed,
 * then the user adds or removes apps (stored as a CSV; null means "use the defaults").
 */
object VideoApps {
    val DEFAULT_PACKAGES = listOf(
        "com.google.android.youtube",
        "com.google.android.apps.youtube.music",
        "com.spotify.music",
        "com.netflix.mediaclient",
        "com.amazon.avod.thirdpartyclient",
        "com.disney.disneyplus",
        "in.startv.hotstar",
        "tv.twitch.android.app",
        "com.google.android.apps.youtube.kids",
        "org.videolan.vlc",
        "com.mxtech.videoplayer.ad",
        "com.zhiliaoapp.musically",
        "com.hbo.hbonow",
        "com.apple.android.music"
    )

    fun isInstalled(context: Context, pkg: String): Boolean = runCatching {
        context.packageManager.getApplicationInfo(pkg, 0)
        true
    }.getOrDefault(false)

    fun label(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    fun resolvePackages(context: Context, csv: String?): List<String> {
        if (csv == null) return DEFAULT_PACKAGES.filter { isInstalled(context, it) }
        return csv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .filter { isInstalled(context, it) }
    }

    fun resolveItems(context: Context, csv: String?): List<VideoAppItem> =
        resolvePackages(context, csv).map { VideoAppItem(it, label(context, it)) }

    fun encode(packages: List<String>): String = packages.distinct().joinToString(",")

    fun toggled(context: Context, csv: String?, pkg: String, add: Boolean): String {
        val current = resolvePackages(context, csv)
        val next = if (add) current + pkg else current - pkg
        return encode(next)
    }

    fun launch(context: Context, pkg: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }
}
