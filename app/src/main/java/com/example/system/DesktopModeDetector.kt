package com.example.system

import android.content.Context
import android.provider.Settings
import com.example.data.OwnHeaderMode

/**
 * Detects whether Android's own desktop windowing is active (it then draws its own window header with
 * minimize / maximize / close, which must not be duplicated by AnyArena's header).
 */
object DesktopModeDetector {
    private val DESKTOP_KEYS = arrayOf(
        "force_desktop_mode_on_external_displays",
        "force_desktop_mode"
    )

    fun isDesktopModeOn(context: Context): Boolean {
        val resolver = context.contentResolver
        return DESKTOP_KEYS.any { key ->
            runCatching { Settings.Global.getInt(resolver, key, 0) == 1 }.getOrDefault(false)
        }
    }

    /** Resolves the user's choice (auto / off / on) to "draw AnyArena's own header and handles". */
    fun shouldShowOwnHeader(context: Context, mode: OwnHeaderMode): Boolean = when (mode) {
        OwnHeaderMode.ON -> true
        OwnHeaderMode.OFF -> false
        OwnHeaderMode.AUTO -> !isDesktopModeOn(context)
    }
}
