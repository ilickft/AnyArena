package com.example.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.example.system.ArenaSfx

/**
 * Plays the AnyArena tap tick for every real tap (finger lifts within touch slop) inside this subtree.
 * Observes events in the Initial pass and never consumes them, so scrolling and clicks are unaffected.
 */
fun Modifier.arenaTapSound(): Modifier = this.pointerInput(Unit) {
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val up = waitForUpOrCancellation(PointerEventPass.Initial)
        if (up != null && (up.position - down.position).getDistance() <= slop) {
            ArenaSfx.tap()
        }
    }
}
