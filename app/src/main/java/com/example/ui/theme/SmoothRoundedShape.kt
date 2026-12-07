package com.example.ui.theme

import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.min

/**
 * Continuous ("squircle"-style) rounded rectangle: the curve starts earlier along each edge and eases into the
 * corner, so tiles and app icons look smoother than with plain circular arcs of the same nominal radius.
 */
class SmoothRoundedShape(private val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val half = min(w, h) / 2f
        val r = with(density) { radius.toPx() }.coerceIn(0f, half)
        if (r <= 0.5f) return Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, w, h))
        val e = min(r * 1.28f, half)
        val a = e * 0.72f
        val path = Path().apply {
            moveTo(e, 0f)
            lineTo(w - e, 0f)
            cubicTo(w - e + a, 0f, w, e - a, w, e)
            lineTo(w, h - e)
            cubicTo(w, h - e + a, w - e + a, h, w - e, h)
            lineTo(e, h)
            cubicTo(e - a, h, 0f, h - e + a, 0f, h - e)
            lineTo(0f, e)
            cubicTo(0f, e - a, e - a, 0f, e, 0f)
            close()
        }
        return Outline.Generic(path)
    }
}
