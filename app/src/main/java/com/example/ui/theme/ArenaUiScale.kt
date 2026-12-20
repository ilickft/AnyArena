package com.example.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/**
 * Overall UI scale for every AnyArena surface (launcher, settings, overlays, floating window chrome).
 * Compose state, so every composition that reads it updates when the user changes the scale.
 */
object ArenaUiScale {
    var factor by mutableFloatStateOf(1f)
}
