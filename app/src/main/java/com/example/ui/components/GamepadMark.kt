package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.runtime.Composable
import com.example.ui.theme.ArenaBrand

/**
 * Geometry of the AnyArena gamepad mark. Coordinates come from the launcher icon (108 unit space),
 * normalised so the mark occupies [DESIGN_W] x [DESIGN_H] units starting at its top-left corner.
 */
class GamepadShapes(
    val body: Path,
    val bumpers: Path,
    val dpad: Path,
    val buttons: Path,
    val bolt: Path,
    val outlineLength: Float
)

object GamepadGeometry {
    const val DESIGN_W = 64f
    const val DESIGN_H = 37.5f
    private const val X0 = 22f
    private const val Y0 = 35.5f

    fun build(scale: Float, originX: Float, originY: Float): GamepadShapes {
        fun x(v: Float) = originX + (v - X0) * scale
        fun y(v: Float) = originY + (v - Y0) * scale

        val body = Path().apply {
            moveTo(x(36f), y(40f))
            cubicTo(x(30f), y(40f), x(27f), y(44f), x(25.5f), y(52f))
            lineTo(x(22.5f), y(66f))
            cubicTo(x(21.8f), y(70f), x(24.5f), y(73f), x(28.5f), y(73f))
            cubicTo(x(31.5f), y(73f), x(33.5f), y(71.5f), x(35f), y(69f))
            lineTo(x(38.5f), y(63.5f))
            cubicTo(x(39.3f), y(62.2f), x(40.7f), y(61.5f), x(42.2f), y(61.5f))
            lineTo(x(65.8f), y(61.5f))
            cubicTo(x(67.3f), y(61.5f), x(68.7f), y(62.2f), x(69.5f), y(63.5f))
            lineTo(x(73f), y(69f))
            cubicTo(x(74.5f), y(71.5f), x(76.5f), y(73f), x(79.5f), y(73f))
            cubicTo(x(83.5f), y(73f), x(86.2f), y(70f), x(85.5f), y(66f))
            lineTo(x(82.5f), y(52f))
            cubicTo(x(81f), y(44f), x(78f), y(40f), x(72f), y(40f))
            close()
        }

        fun poly(vararg p: Float): Path = Path().apply {
            moveTo(x(p[0]), y(p[1]))
            var i = 2
            while (i < p.size) {
                lineTo(x(p[i]), y(p[i + 1]))
                i += 2
            }
            close()
        }

        val bumpers = Path().apply {
            addPath(poly(33f, 39.4f, 33.8f, 36.4f, 36f, 35.5f, 43f, 35.5f, 45f, 36.4f, 45.6f, 39.4f))
            addPath(poly(63f, 39.4f, 63.6f, 36.4f, 65.6f, 35.5f, 72f, 35.5f, 74.2f, 36.4f, 75f, 39.4f))
        }
        val dpad = poly(
            36.3f, 46f, 39.7f, 46f, 39.7f, 49.3f, 43f, 49.3f, 43f, 52.7f, 39.7f, 52.7f,
            39.7f, 56f, 36.3f, 56f, 36.3f, 52.7f, 33f, 52.7f, 33f, 49.3f, 36.3f, 49.3f
        )
        val r = 2.1f * scale
        val buttons = Path().apply {
            listOf(70f to 46.5f, 74.5f to 51f, 70f to 55.5f, 65.5f to 51f).forEach { (cx, cy) ->
                addOval(Rect(x(cx) - r, y(cy) - r, x(cx) + r, y(cy) + r))
            }
        }
        val bolt = poly(56.5f, 42.5f, 48.5f, 53.5f, 53.3f, 53.5f, 51f, 60.2f, 60f, 49.5f, 54.8f, 49.5f)

        val pm = PathMeasure()
        pm.setPath(body, true)
        return GamepadShapes(body, bumpers, dpad, buttons, bolt, pm.length)
    }
}

/**
 * AnyArena gamepad logo mark (matches the launcher icon).
 * [ringProgress] draws the neon outline 0..1, [chevronProgress] fades in the fill, pads and bolt.
 */
@Composable
fun AnyArenaLogoMark(
    modifier: Modifier = Modifier,
    ringProgress: Float = 1f,
    chevronProgress: Float = 1f
) {
    Canvas(modifier = modifier) {
        val scale = minOf(size.width / GamepadGeometry.DESIGN_W, size.height / GamepadGeometry.DESIGN_H)
        val gw = GamepadGeometry.DESIGN_W * scale
        val gh = GamepadGeometry.DESIGN_H * scale
        val shapes = GamepadGeometry.build(scale, (size.width - gw) / 2f, (size.height - gh) / 2f)
        val fillAlpha = chevronProgress.coerceIn(0f, 1f)
        val outline = ringProgress.coerceIn(0f, 1f)

        if (fillAlpha > 0f) {
            val brush = Brush.linearGradient(
                colors = listOf(ArenaBrand.Amber, ArenaBrand.Ember, ArenaBrand.Crimson),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            )
            drawPath(shapes.bumpers, ArenaBrand.Ember, alpha = fillAlpha)
            drawPath(shapes.body, brush, alpha = fillAlpha)
            drawPath(shapes.dpad, ArenaBrand.Ink, alpha = fillAlpha)
            drawPath(shapes.buttons, ArenaBrand.Ink, alpha = fillAlpha)
            drawPath(shapes.bolt, ArenaBrand.Bolt, alpha = fillAlpha)
        }
        if (outline > 0f) {
            val pm = PathMeasure()
            pm.setPath(shapes.body, true)
            val seg = Path()
            pm.getSegment(0f, pm.length * outline, seg, true)
            drawPath(
                seg,
                ArenaBrand.Crimson,
                style = Stroke(width = scale * 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}
