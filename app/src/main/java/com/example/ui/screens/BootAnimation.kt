package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.system.ArenaSfx
import com.example.ui.components.GamepadGeometry
import com.example.ui.components.GamepadShapes
import com.example.ui.theme.ArenaBrand
import com.example.ui.theme.ArenaTheme
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Event times (seconds) of the thriller boot sequence.
 * res/raw/boot_thriller.ogg is synthesised against this exact timeline, keep both in sync.
 */
internal object BootTimeline {
    const val HEART_1 = 0.20f
    const val HEART_2 = 0.52f
    const val POWER_ON = 0.42f
    const val GLITCH_START = 0.62f
    const val GLITCH_END = 1.10f
    const val STRIKE = 1.16f
    const val OUTLINE_START = 1.22f
    const val OUTLINE_END = 2.20f
    const val IMPACT = 2.25f
    const val WORD_START = 2.45f
    const val WORD_SETTLE = 3.05f
    const val FADE_START = 3.80f
    const val END = 4.30f
}

private fun unit(t: Float, a: Float, b: Float): Float = ((t - a) / (b - a)).coerceIn(0f, 1f)
private fun easeOutCubic(x: Float): Float {
    val k = 1f - x
    return 1f - k * k * k
}

private fun pulse(t: Float, at: Float, k: Float): Float = if (t < at) 0f else exp(-(t - at) * k)

private fun glitchAmp(t: Float): Float {
    if (t < BootTimeline.WORD_START || t >= BootTimeline.WORD_SETTLE) return 0f
    val r = Random((t * 24f).toInt() * 7919).nextFloat()
    val decay = 1f - unit(t, BootTimeline.WORD_START, BootTimeline.WORD_SETTLE)
    return if (r > 0.35f) r * decay else 0f
}

private fun endFade(t: Float): Float = 1f - unit(t, BootTimeline.FADE_START, BootTimeline.END)

/**
 * Full-screen thriller boot: heartbeat, power-on glitch, lightning strike, neon gamepad draws itself,
 * impact shockwave and glitched wordmark. Tapping anywhere skips it.
 */
@Composable
internal fun ThrillerBootAnimation(
    play: Boolean,
    soundEnabled: Boolean,
    verificationStatusText: String,
    onFinished: () -> Unit
) {
    val context = LocalContext.current
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val density = LocalDensity.current
    val onFinishedState = rememberUpdatedState(onFinished)
    val clock = remember {
        Animatable(if (play) 0f else BootTimeline.WORD_SETTLE + 0.6f)
    }
    var finished by remember { mutableStateOf(false) }

    fun finish() {
        if (finished) return
        finished = true
        ArenaSfx.stopBoot()
        onFinishedState.value()
    }

    LaunchedEffect(play) {
        if (!play) {
            delay(250L)
            finish()
            return@LaunchedEffect
        }
        if (soundEnabled) ArenaSfx.startBoot(context)
        clock.animateTo(
            BootTimeline.END,
            tween((BootTimeline.END * 1000f).toInt(), easing = LinearEasing)
        )
        finish()
    }
    DisposableEffect(Unit) { onDispose { ArenaSfx.stopBoot() } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ArenaBrand.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { finish() }
            )
            .testTag("cold_start_intro_screen")
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = endFade(clock.value) }
        ) {
            val gpWidth = minOf(maxWidth * 0.34f, maxHeight * 0.9f)
            val gpHeight = gpWidth * (GamepadGeometry.DESIGN_H / GamepadGeometry.DESIGN_W)
            val centerY = maxHeight * 0.42f
            val wordY = centerY + gpHeight / 2f + 26.dp

            val gpWidthPx = with(density) { gpWidth.toPx() }
            val cxPx = with(density) { maxWidth.toPx() } / 2f
            val cyPx = with(density) { centerY.toPx() }
            val shapes = remember(gpWidthPx, cxPx, cyPx) {
                val s = gpWidthPx / GamepadGeometry.DESIGN_W
                val h = GamepadGeometry.DESIGN_H * s
                GamepadGeometry.build(s, cxPx - gpWidthPx / 2f, cyPx - h / 2f)
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                drawBootFrame(clock.value, cxPx, cyPx, gpWidthPx, shapes)
            }

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = wordY),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(dimens.sm)
            ) {
                val wordStyle = MaterialTheme.typography.displayMedium.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 10.sp
                )
                val word = stringResource(R.string.app_name).uppercase()
                Box(contentAlignment = Alignment.Center) {
                    GlitchWordLayer(word, wordStyle, ArenaBrand.Crimson, clock, -1)
                    GlitchWordLayer(word, wordStyle, ArenaBrand.GlitchCyan, clock, 1)
                    GlitchWordLayer(word, wordStyle, ArenaBrand.HotWhite, clock, 0)
                }
                Text(
                    text = stringResource(R.string.brand_tagline),
                    style = MaterialTheme.typography.bodySmall.copy(letterSpacing = 3.sp),
                    color = colors.textSecondary,
                    modifier = Modifier.graphicsLayer {
                        alpha = unit(clock.value, BootTimeline.WORD_SETTLE, BootTimeline.WORD_SETTLE + 0.4f)
                    }
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = dimens.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (verificationStatusText.isNotBlank()) {
                    Text(
                        text = verificationStatusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = ArenaBrand.Amber.copy(alpha = 0.85f)
                    )
                }
                Text(
                    text = stringResource(R.string.intro_skip_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary.copy(alpha = 0.55f)
                )
            }
        }
    }
}

/** One RGB-split layer of the wordmark. layer: -1 red (left), +1 cyan (right), 0 main. */
@Composable
private fun GlitchWordLayer(
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    clock: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    layer: Int
) {
    Text(
        text = text,
        style = style,
        color = color,
        modifier = Modifier.graphicsLayer {
            val t = clock.value
            val amp = glitchAmp(t)
            val settled = t >= BootTimeline.WORD_SETTLE
            val frameRnd = Random((t * 24f).toInt() * 31 + layer * 7).nextFloat()

            val visible = when {
                t < BootTimeline.WORD_START -> 0f
                settled -> 1f
                else -> if (frameRnd > 0.22f) 1f else 0.25f
            }
            // Colour split layers only show while glitching; the main layer is always on once visible.
            alpha = if (layer == 0) visible else if (amp > 0f) visible * 0.85f else 0f

            translationX = layer * amp * 26.dp.toPx() + (if (layer == 0) (frameRnd - 0.5f) * amp * 10.dp.toPx() else 0f)
            translationY = if (layer == 0) 0f else (frameRnd - 0.5f) * amp * 6.dp.toPx()
            val grow = 1f + 0.12f * (1f - unit(t, BootTimeline.WORD_START, BootTimeline.WORD_SETTLE))
            scaleX = grow
            scaleY = if (layer == 0 && amp > 0.6f) 0.94f else 1f
        }
    )
}

// ------------------------------------------------------------------------------------------------
// Frame renderer
// ------------------------------------------------------------------------------------------------

private fun DrawScope.drawBootFrame(
    t: Float,
    cx: Float,
    cy: Float,
    gpW: Float,
    shapes: GamepadShapes
) {
    val d = density
    val shakeAmp = (pulse(t, BootTimeline.STRIKE, 10f) + pulse(t, BootTimeline.IMPACT, 7f) * 1.4f) * 12f * d
    val shake = Random((t * 60f).toInt() * 31 + 5)
    val sx = (shake.nextFloat() - 0.5f) * 2f * shakeAmp
    val sy = (shake.nextFloat() - 0.5f) * 2f * shakeAmp

    translate(sx, sy) {
        drawAmbient(t, cx, cy)
        drawPowerOnLine(t, cx, cy)
        drawGlitchSlices(t, BootTimeline.GLITCH_START, BootTimeline.GLITCH_END, 1f)
        drawLightning(t, cx, cy, gpW, shapes)
        drawOutline(t, shapes)
        drawImpact(t, cx, cy, gpW, shapes)
        drawGlitchSlices(t, BootTimeline.WORD_START, BootTimeline.WORD_SETTLE, 0.55f)
    }

    drawFlash(t)
    drawScanlinesAndVignette()
}

private fun DrawScope.drawAmbient(t: Float, cx: Float, cy: Float) {
    val beat = (pulse(t, BootTimeline.HEART_1, 10f) + pulse(t, BootTimeline.HEART_2, 9f) * 0.8f).coerceAtMost(1f)
    val ember = unit(t, 0f, BootTimeline.STRIKE) * 0.14f
    val afterglow = if (t >= BootTimeline.IMPACT) 0.10f + 0.05f * sin((t - BootTimeline.IMPACT) * 5f) else 0f
    val a = (0.55f * beat + ember + afterglow).coerceIn(0f, 0.8f)
    if (a > 0.01f) {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(ArenaBrand.Crimson.copy(alpha = a), Color.Transparent),
                center = Offset(cx, cy),
                radius = max(size.width, size.height) * 0.6f
            )
        )
    }
}

private fun DrawScope.drawPowerOnLine(t: Float, cx: Float, cy: Float) {
    if (t < BootTimeline.POWER_ON || t >= BootTimeline.STRIKE) return
    val p = easeOutCubic(unit(t, BootTimeline.POWER_ON, BootTimeline.GLITCH_START))
    val half = size.width * 0.5f * p
    val flicker = if (Random((t * 40f).toInt() * 13).nextFloat() > 0.2f) 1f else 0.35f
    val y = cy
    drawRect(
        color = ArenaBrand.Crimson.copy(alpha = 0.22f * flicker),
        topLeft = Offset(cx - half, y - 5f * density),
        size = Size(half * 2f, 10f * density)
    )
    drawRect(
        color = ArenaBrand.HotWhite.copy(alpha = flicker),
        topLeft = Offset(cx - half, y - 1f * density),
        size = Size(half * 2f, 2f * density)
    )
}

private fun DrawScope.drawGlitchSlices(t: Float, from: Float, to: Float, strength: Float) {
    if (t < from || t >= to) return
    val rnd = Random((t * 24f).toInt() * 104729 + (from * 100f).toInt())
    val count = 3 + rnd.nextInt(4)
    repeat(count) { i ->
        val h = (6f + rnd.nextFloat() * 34f) * density
        val y = rnd.nextFloat() * (size.height - h)
        val shift = (rnd.nextFloat() - 0.5f) * 120f * density
        val c = if (i % 2 == 0) ArenaBrand.Crimson else ArenaBrand.GlitchCyan
        drawRect(
            color = c.copy(alpha = (0.07f + rnd.nextFloat() * 0.15f) * strength),
            topLeft = Offset(shift, y),
            size = Size(size.width, h)
        )
    }
    if (rnd.nextFloat() > 0.5f) {
        val y = rnd.nextFloat() * size.height
        drawRect(
            color = ArenaBrand.HotWhite.copy(alpha = 0.35f * strength),
            topLeft = Offset(0f, y),
            size = Size(size.width, 1.5f * density)
        )
    }
}

private fun boltPoints(from: Offset, to: Offset, seed: Int, segments: Int, jitter: Float): List<Offset> {
    val r = Random(seed)
    val dx = to.x - from.x
    val dy = to.y - from.y
    val len = hypot(dx, dy).coerceAtLeast(1f)
    val nx = -dy / len
    val ny = dx / len
    val pts = ArrayList<Offset>(segments + 1)
    pts.add(from)
    for (i in 1 until segments) {
        val f = i / segments.toFloat()
        val off = (r.nextFloat() - 0.5f) * 2f * jitter * sin(PI.toFloat() * f)
        pts.add(Offset(from.x + dx * f + nx * off, from.y + dy * f + ny * off))
    }
    pts.add(to)
    return pts
}

private fun DrawScope.strokePolyline(points: List<Offset>, alpha: Float, widthDp: Float) {
    if (alpha <= 0.01f || points.size < 2) return
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
    }
    val round = StrokeCap.Round
    val join = StrokeJoin.Round
    drawPath(path, ArenaBrand.Crimson.copy(alpha = 0.22f * alpha), style = Stroke(widthDp * 2.6f * density, cap = round, join = join))
    drawPath(path, ArenaBrand.Amber.copy(alpha = 0.55f * alpha), style = Stroke(widthDp * 1.4f * density, cap = round, join = join))
    drawPath(path, ArenaBrand.HotWhite.copy(alpha = alpha), style = Stroke(widthDp * density, cap = round, join = join))
}

private fun DrawScope.drawLightning(t: Float, cx: Float, cy: Float, gpW: Float, shapes: GamepadShapes) {
    val dt = t - BootTimeline.STRIKE
    if (dt < 0f || dt > 0.55f) return
    val restrike = if (dt in 0.10f..0.16f) 0.55f else 1f
    val alpha = (exp(-dt * 6f) * restrike).coerceIn(0f, 1f)
    val gpTop = cy - gpW * (GamepadGeometry.DESIGN_H / GamepadGeometry.DESIGN_W) * 0.5f
    val from = Offset(cx + gpW * 0.04f, -20f * density)
    val to = Offset(cx, gpTop + gpW * 0.02f)
    val main = boltPoints(from, to, seed = 7, segments = 14, jitter = gpW * 0.10f)
    strokePolyline(main, alpha, 3f)

    val mid = main[main.size / 2]
    val left = boltPoints(mid, Offset(mid.x - gpW * 0.55f, mid.y + gpW * 0.55f), seed = 11, segments = 8, jitter = gpW * 0.06f)
    val right = boltPoints(main[main.size / 3], Offset(cx + gpW * 0.6f, main[main.size / 3].y + gpW * 0.5f), seed = 23, segments = 8, jitter = gpW * 0.06f)
    strokePolyline(left, alpha * 0.7f, 2f)
    strokePolyline(right, alpha * 0.6f, 1.6f)
}

private fun DrawScope.drawOutline(t: Float, shapes: GamepadShapes) {
    if (t < BootTimeline.OUTLINE_START) return
    // The outline stays until the solid fill covers it, then fades.
    val fillCover = unit(t, BootTimeline.IMPACT, BootTimeline.IMPACT + 0.25f)
    if (fillCover >= 1f) return
    val p = easeOutCubic(unit(t, BootTimeline.OUTLINE_START, BootTimeline.OUTLINE_END))
    val flicker = 0.78f + 0.22f * Random((t * 45f).toInt() * 17).nextFloat()
    val pm = PathMeasure()
    pm.setPath(shapes.body, true)
    val seg = Path()
    pm.getSegment(0f, pm.length * p, seg, true)
    val a = flicker * (1f - fillCover)
    val round = StrokeCap.Round
    val join = StrokeJoin.Round
    drawPath(seg, ArenaBrand.Crimson.copy(alpha = 0.10f * a), style = Stroke(18f * density, cap = round, join = join))
    drawPath(seg, ArenaBrand.Ember.copy(alpha = 0.20f * a), style = Stroke(10f * density, cap = round, join = join))
    drawPath(seg, ArenaBrand.Amber.copy(alpha = 0.45f * a), style = Stroke(5f * density, cap = round, join = join))
    drawPath(seg, ArenaBrand.HotWhite.copy(alpha = a), style = Stroke(2.2f * density, cap = round, join = join))

    if (p < 1f) {
        val head = pm.getPosition(pm.length * p)
        drawCircle(ArenaBrand.Amber.copy(alpha = 0.35f), radius = 18f * density, center = head)
        drawCircle(ArenaBrand.HotWhite, radius = 6f * density, center = head)
    }
}

private fun DrawScope.drawImpact(t: Float, cx: Float, cy: Float, gpW: Float, shapes: GamepadShapes) {
    val dt = t - BootTimeline.IMPACT
    if (dt < 0f) return

    // Halo
    val halo = (0.55f * exp(-dt * 2.2f)).coerceIn(0f, 1f)
    if (halo > 0.01f) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(ArenaBrand.Ember.copy(alpha = halo), Color.Transparent),
                center = Offset(cx, cy),
                radius = gpW * 0.95f
            ),
            radius = gpW * 0.95f,
            center = Offset(cx, cy)
        )
    }

    // Solid body
    val fill = unit(t, BootTimeline.IMPACT, BootTimeline.IMPACT + 0.14f)
    val brush = Brush.linearGradient(
        colors = listOf(ArenaBrand.Amber, ArenaBrand.Ember, ArenaBrand.Crimson),
        start = Offset(cx - gpW / 2f, cy - gpW * 0.3f),
        end = Offset(cx + gpW / 2f, cy + gpW * 0.3f)
    )
    drawPath(shapes.bumpers, ArenaBrand.Ember, alpha = fill)
    drawPath(shapes.body, brush, alpha = fill)

    val detail = unit(t, BootTimeline.IMPACT + 0.05f, BootTimeline.IMPACT + 0.22f)
    drawPath(shapes.dpad, ArenaBrand.Ink, alpha = detail)
    drawPath(shapes.buttons, ArenaBrand.Ink, alpha = detail)
    val breathe = 0.88f + 0.12f * sin(dt * 6f)
    drawPath(shapes.bolt, ArenaBrand.Bolt, alpha = detail * breathe)

    // Shockwave rings
    val maxR = max(size.width, size.height) * 0.7f
    for (i in 0..1) {
        val tt = dt - i * 0.09f
        if (tt <= 0f || tt > 0.8f) continue
        val p = unit(tt, 0f, 0.8f)
        val r = easeOutCubic(p) * maxR
        val color = if (i == 0) ArenaBrand.Amber else ArenaBrand.Crimson
        drawCircle(
            color = color.copy(alpha = (1f - p) * 0.6f),
            radius = r,
            center = Offset(cx, cy),
            style = Stroke(width = ((1f - p) * 10f + 1.5f) * density)
        )
    }

    // Sparks
    if (dt < 0.9f) {
        val r = Random(99)
        val p = easeOutCubic(unit(dt, 0f, 0.9f))
        repeat(22) {
            val ang = r.nextFloat() * 2f * PI.toFloat()
            val speed = (0.35f + r.nextFloat() * 0.85f) * gpW
            val dir = Offset(cos(ang), sin(ang))
            val pos = Offset(cx + dir.x * speed * p, cy + dir.y * speed * p * 0.7f)
            val tail = Offset(pos.x - dir.x * 14f * density, pos.y - dir.y * 14f * density * 0.7f)
            drawLine(
                color = ArenaBrand.Amber.copy(alpha = (1f - p)),
                start = tail,
                end = pos,
                strokeWidth = 2f * density,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawFlash(t: Float) {
    var a = 0f
    if (t >= BootTimeline.STRIKE) a += 0.9f * exp(-(t - BootTimeline.STRIKE) * 13f)
    if (t >= BootTimeline.IMPACT) a += 0.45f * exp(-(t - BootTimeline.IMPACT) * 18f)
    if (a > 0.01f) drawRect(ArenaBrand.HotWhite.copy(alpha = a.coerceIn(0f, 1f)))
}

private fun DrawScope.drawScanlinesAndVignette() {
    val step = 5f * density
    val lineH = 1.5f * density
    var y = 0f
    while (y < size.height) {
        drawRect(
            color = Color.Black.copy(alpha = 0.20f),
            topLeft = Offset(0f, y),
            size = Size(size.width, lineH)
        )
        y += step
    }
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)),
            center = Offset(size.width / 2f, size.height / 2f),
            radius = hypot(size.width, size.height) * 0.55f
        )
    )
}
