package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.example.ui.theme.ArenaBlurLevel
import com.example.ui.theme.ArenaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Full-resolution PackageManager Adaptive Icon Loader & Bounded LruCache (Addendum 4.1):
 * Renders the app's real adaptive icon cleanly at the requested display resolution onto an ImageBitmap,
 * using a bounded LRU cache so icon bitmaps never accumulate unboundedly in memory.
 */
object AppIconCache {
    private val bitmapCache = android.util.LruCache<String, ImageBitmap>(48)

    suspend fun loadFullResIcon(context: Context, packageName: String, targetPx: Int = 144): ImageBitmap? {
        val clampedPx = targetPx.coerceIn(64, 160)
        val cacheKey = "$packageName@$clampedPx"
        synchronized(bitmapCache) {
            bitmapCache.get(cacheKey)?.let { return it }
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                val appInfo = pm.getApplicationInfo(packageName, 0)
                val drawable = appInfo.loadUnbadgedIcon(pm) ?: pm.getApplicationIcon(packageName)
                val bmp = Bitmap.createBitmap(clampedPx, clampedPx, Bitmap.Config.ARGB_8888)
                val canvas = AndroidCanvas(bmp)
                drawable.setBounds(0, 0, clampedPx, clampedPx)
                drawable.draw(canvas)
                val img = bmp.asImageBitmap()
                synchronized(bitmapCache) {
                    bitmapCache.put(cacheKey, img)
                }
                img
            }.getOrNull()
        }
    }

    fun trimCache() {
        synchronized(bitmapCache) {
            bitmapCache.evictAll()
        }
    }
}

@Composable
fun AppIconAvatar(
    packageName: String,
    contentDescription: String?,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val colors = ArenaTheme.colors
    val targetPx = remember(size, density) {
        with(density) { size.roundToPx().coerceIn(64, 160) }
    }
    val iconBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = packageName, key2 = targetPx) {
        value = AppIconCache.loadFullResIcon(context, packageName, targetPx)
    }

    val bmp = iconBitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = contentDescription,
            modifier = modifier.size(size)
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(ArenaTheme.shapes.buttonShape)
                .background(colors.surfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Apps,
                contentDescription = contentDescription,
                tint = colors.textSecondary,
                modifier = Modifier.size(size * 0.55f)
            )
        }
    }
}

/**
 * Flat Neutral Surface Panel (Addendum 5B):
 * For cards, grouped settings rows, and top strip.
 * Uses the single flat neutral surface (#212121 in dark, #FFFFFF in light) with no gradients and no colored borders.
 */
@Composable
fun FlatSurfaceCard(
    modifier: Modifier = Modifier,
    shape: Shape = ArenaTheme.shapes.cardShape,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = ArenaTheme.colors
    Box(
        modifier = modifier
            .clip(shape)
            .background(colors.surface, shape),
        content = content
    )
}

/**
 * Glass Surface Panel (Addendum 5B):
 * Used ONLY on dropdown platters, dialogs, sheets, and the in-game sidebar panel.
 * Translucent tint over backdrop, 1dp hairline border, soft shadow, zero gradients, zero colored borders.
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = ArenaTheme.shapes.sheetShape,
    softShadowElevation: Dp = 12.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val blurLevel = ArenaTheme.blurLevel

    val surfaceFill = if (blurLevel == ArenaBlurLevel.OFF) {
        colors.surface
    } else {
        colors.surfaceGlass
    }

    val shadowMod = if (softShadowElevation > 0.dp) {
        modifier.shadow(
            elevation = softShadowElevation,
            shape = shape,
            ambientColor = colors.scrim,
            spotColor = colors.scrim
        )
    } else {
        modifier
    }

    Box(
        modifier = shadowMod
            .clip(shape)
            .background(surfaceFill, shape)
            .border(BorderStroke(dimens.hairline, colors.glassBorder), shape),
        content = content
    )
}

/**
 * Custom PopupPositionProvider for the Fluid Morphing Dropdown Platter (Addendum 5A):
 * - Aligns to the trigger's edge so the platter begins at the trigger's exact position.
 * - Flips above if there is no room below.
 * - Clamps 16dp inside the window and system insets.
 * - Reports whether the menu flipped above (`openAbove`) and the trigger's pixel size so the platter morphs
 *   smoothly from the trigger's exact bounds to the full menu rect.
 */
class FluidMorphPositionProvider(
    private val alignToEnd: Boolean,
    private val clampMarginPx: Int,
    private val liquidDipOffsetPx: Int,
    private val onGeometryResolved: (triggerWidthPx: Int, triggerHeightPx: Int, openAbove: Boolean) -> Unit
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val isRtl = layoutDirection == LayoutDirection.Rtl
        val preferRight = (alignToEnd && !isRtl) || (!alignToEnd && isRtl)

        val rawX = if (preferRight) {
            anchorBounds.right - popupContentSize.width
        } else {
            anchorBounds.left
        }
        val maxX = (windowSize.width - popupContentSize.width - clampMarginPx).coerceAtLeast(clampMarginPx)
        val clampedX = rawX.coerceIn(clampMarginPx, maxX)

        val spaceBelow = windowSize.height - anchorBounds.top - clampMarginPx
        val spaceAbove = anchorBounds.bottom - clampMarginPx
        val openAbove = spaceBelow < popupContentSize.height && spaceAbove > spaceBelow

        // Start right on top of the trigger's bounds so the trigger itself stretches open into the platter
        val rawY = if (openAbove) {
            anchorBounds.bottom - popupContentSize.height + liquidDipOffsetPx
        } else {
            anchorBounds.top + liquidDipOffsetPx
        }
        val maxY = (windowSize.height - popupContentSize.height - clampMarginPx).coerceAtLeast(clampMarginPx)
        val clampedY = rawY.coerceIn(clampMarginPx, maxY)

        onGeometryResolved(
            anchorBounds.width.coerceAtLeast(48),
            anchorBounds.height.coerceAtLeast(36),
            openAbove
        )

        return IntOffset(clampedX, clampedY)
    }
}

/**
 * Fluid Morphing Glass Dropdown Platter (Addendum 5A — implemented independently in Jetpack Compose):
 * 1. When opened, the trigger itself hides (alpha 0 via `onTriggerVisibilityChanged(false)`) and a single rounded
 *    platter starts at the trigger's exact bounds and pill radius (half trigger height).
 * 2. One spring progress value (`progress` from 0f to 1f with dampingRatio = 0.75f, stiffness = 400f) morphs
 *    the platter width & height from the trigger rect to the menu rect, with a liquid vertical dip in the first 100ms.
 * 3. Corner radius morphs from the trigger's pill radius down to 24.dp (`dropdownCornerRadius`).
 * 4. Trigger ghost label/icon inside the platter fades out in the first 25% of the motion (`0..0.25f`).
 *    Menu rows fade in from 25% to 75% (`0.25..0.75f`), while their blur resolves from 8.dp down to 0.dp on API 31+.
 * 5. On close, the reverse spring runs (~500ms): rows fade out first, platter shrinks back to the trigger bounds,
 *    then the trigger reappears (`onTriggerVisibilityChanged(true)`), and any queued selection action runs AFTER the close finishes.
 */
@Composable
fun GlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    alignToEnd: Boolean = true,
    scrollable: Boolean = true,
    triggerLabelText: String? = null,
    onTriggerVisibilityChanged: ((Boolean) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val motion = ArenaTheme.motion
    val density = LocalDensity.current
    val hostView = LocalView.current

    val progress = remember { Animatable(0f) }
    var keepPopupComposed by remember { mutableStateOf(false) }
    var triggerWpx by remember { mutableIntStateOf(with(density) { 108.dp.roundToPx() }) }
    var triggerHpx by remember { mutableIntStateOf(with(density) { 38.dp.roundToPx() }) }
    var measuredMenuWpx by remember { mutableIntStateOf(with(density) { 236.dp.roundToPx() }) }
    var measuredMenuHpx by remember { mutableIntStateOf(with(density) { 200.dp.roundToPx() }) }
    var openAbove by remember { mutableStateOf(false) }

    LaunchedEffect(expanded) {
        if (expanded) {
            keepPopupComposed = true
            onTriggerVisibilityChanged?.invoke(false)
            if (motion.reduceMotion) {
                progress.animateTo(1f, tween(140))
            } else {
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.75f,
                        stiffness = 400f
                    )
                )
            }
        } else if (keepPopupComposed) {
            if (motion.reduceMotion) {
                progress.animateTo(0f, tween(140))
            } else {
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = 0.82f,
                        stiffness = 340f
                    )
                )
            }
            onTriggerVisibilityChanged?.invoke(true)
            keepPopupComposed = false
        }
    }

    if (keepPopupComposed || progress.value > 0.005f) {
        val p = progress.value
        val clampedP = p.coerceIn(0f, 1.08f)

        // Small vertical liquid dip during the first ~100ms (0..0.38 progress)
        val dipFactor = if (!motion.reduceMotion && p in 0.01f..0.42f) {
            sin((p / 0.42f) * Math.PI.toFloat())
        } else {
            0f
        }
        val dipPx = with(density) { (6.dp.toPx() * dipFactor).roundToInt() } * (if (openAbove) -1 else 1)
        val clampMarginPx = with(density) { 16.dp.roundToPx() }

        val positionProvider = remember(alignToEnd, clampMarginPx, dipPx) {
            FluidMorphPositionProvider(
                alignToEnd = alignToEnd,
                clampMarginPx = clampMarginPx,
                liquidDipOffsetPx = dipPx,
                onGeometryResolved = { tW, tH, above ->
                    triggerWpx = tW
                    triggerHpx = tH
                    openAbove = above
                }
            )
        }

        val maxWindowHeightDp = with(density) {
            val hPx = hostView.height.takeIf { it > 0 } ?: 1080
            (hPx * 0.60f).toDp()
        }

        val currentWpx = (triggerWpx + (measuredMenuWpx - triggerWpx) * clampedP).roundToInt().coerceAtLeast(triggerWpx)
        val currentHpx = (triggerHpx + (measuredMenuHpx - triggerHpx) * clampedP).roundToInt().coerceAtLeast(triggerHpx)
        val currentWidthDp = with(density) { currentWpx.toDp() }
        val currentHeightDp = with(density) { currentHpx.toDp() }

        // Corner radius morphs from trigger pill radius (half height) down to 24.dp
        val startRadiusDp = with(density) { (triggerHpx / 2f).toDp() }
        val targetRadiusDp = dimens.dropdownCornerRadius
        val morphedRadiusDp = (startRadiusDp.value + (targetRadiusDp.value - startRadiusDp.value) * p.coerceIn(0f, 1f))
            .coerceIn(12f, 40f).dp

        // Trigger label/icon fades out inside the first 25% of the motion
        val triggerGhostAlpha = (1f - (p / 0.25f)).coerceIn(0f, 1f)
        // Menu rows fade in from 25% to 75% of the motion, and their blur resolves from 8.dp to 0.dp
        val rowsAlpha = ((p - 0.25f) / 0.50f).coerceIn(0f, 1f)
        val rowsBlurDp = ((1f - rowsAlpha) * 8f).dp

        Popup(
            popupPositionProvider = positionProvider,
            onDismissRequest = onDismissRequest,
            properties = PopupProperties(
                focusable = true,
                dismissOnBackPress = true,
                dismissOnClickOutside = true
            )
        ) {
            // Outer wrapper holds the target menu bounds for PopupPositionProvider, while the inner platter morphs
            Box(
                modifier = Modifier
                    .widthIn(min = with(density) { triggerWpx.toDp() }, max = dimens.dropdownMaxWidth)
                    .heightIn(max = maxWindowHeightDp),
                contentAlignment = when {
                    openAbove && alignToEnd -> Alignment.BottomEnd
                    openAbove && !alignToEnd -> Alignment.BottomStart
                    !openAbove && alignToEnd -> Alignment.TopEnd
                    else -> Alignment.TopStart
                }
            ) {
                // Invisible measurer box so we always know the full target menu width and height
                Box(
                    modifier = Modifier
                        .alpha(0f)
                        .widthIn(min = with(density) { triggerWpx.toDp().coerceAtLeast(180.dp) }, max = dimens.dropdownMaxWidth)
                        .heightIn(max = maxWindowHeightDp)
                        .onGloballyPositioned { coords ->
                            if (coords.size.width > 0 && coords.size.height > 0) {
                                measuredMenuWpx = coords.size.width
                                measuredMenuHpx = coords.size.height
                            }
                        }
                ) {
                    Column(modifier = Modifier.padding(dimens.xs), content = content)
                }

                // Visible Morphing Platter
                GlassPanel(
                    modifier = modifier
                        .width(currentWidthDp)
                        .height(currentHeightDp),
                    shape = RoundedCornerShape(morphedRadiusDp),
                    softShadowElevation = 16.dp
                ) {
                    // Ghost trigger label in the first 25% of the stretch
                    if (triggerGhostAlpha > 0.01f && triggerLabelText != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(triggerGhostAlpha)
                                .padding(horizontal = dimens.md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = triggerLabelText,
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.textPrimary,
                                maxLines = 1
                            )
                        }
                    }

                    // Menu rows fading in from 25% to 75% with 8dp -> 0dp blur resolution on API 31+
                    if (rowsAlpha > 0.01f) {
                        val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && rowsBlurDp > 0.2.dp) {
                            Modifier.blur(rowsBlurDp)
                        } else {
                            Modifier
                        }
                        val scrollMod = if (scrollable) {
                            Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(dimens.xs)
                        } else {
                            Modifier
                                .fillMaxWidth()
                                .padding(dimens.xs)
                        }
                        Column(
                            modifier = scrollMod
                                .alpha(rowsAlpha)
                                .then(blurMod),
                            content = content
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun GlassDropdownSectionHeader(title: String) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = colors.textSecondary,
        modifier = Modifier.padding(horizontal = dimens.md, vertical = dimens.xs)
    )
}

/**
 * Dropdown Row Item (Addendum 5A/5B):
 * At least 48.dp tall, 18.dp rounded ripple (`dropdownRowShape`), single accent used ONLY for the selected check icon.
 */
@Composable
fun GlassDropdownItem(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = dimens.touchTarget)
            .clip(ArenaTheme.shapes.dropdownRowShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = dimens.md, vertical = dimens.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimens.sm)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (!enabled) colors.textSecondary.copy(alpha = 0.4f) else colors.textPrimary,
                modifier = Modifier.size(dimens.iconMd)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (!enabled) colors.textSecondary.copy(alpha = 0.45f) else colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Selected",
                tint = colors.accent,
                modifier = Modifier.size(dimens.iconMd)
            )
        }
    }
}

data class ArenaDropdownOption<T>(
    val value: T,
    val label: String,
    val subtitle: String? = null
)

/**
 * Choice Setting Dropdown Row with Fluid Trigger-to-Platter Morph (Addendum 5A):
 * - Trigger on the right is a pill-shaped value button (value + chevron).
 * - Tapping hides the pill trigger (`alpha = 0f`) while the platter stretches open from the pill's exact bounds.
 * - Picking an item closes the platter in reverse (~500ms) and executes `onValueSelected` AFTER the close finishes.
 */
@Composable
fun <T> GlassDropdownSelectRow(
    title: String,
    selectedValue: T,
    options: List<ArenaDropdownOption<T>>,
    onValueSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    disabledReason: String? = null
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    var expanded by remember { mutableStateOf(false) }
    var triggerVisible by remember { mutableStateOf(true) }
    var pendingSelection by remember { mutableStateOf<T?>(null) }

    val currentLabel = options.firstOrNull { it.value == selectedValue }?.label ?: selectedValue.toString()

    // Execute the chosen action AFTER the reverse close animation finishes (Addendum 5A Rule 6)
    LaunchedEffect(triggerVisible, expanded) {
        if (triggerVisible && !expanded && pendingSelection != null) {
            val chosen = pendingSelection
            pendingSelection = null
            if (chosen != null) {
                onValueSelected(chosen)
            }
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = dimens.touchTarget)
            .clickable(enabled = enabled) { expanded = true }
            .padding(horizontal = dimens.lg, vertical = dimens.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = dimens.md)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) colors.textPrimary else colors.textSecondary.copy(alpha = 0.5f)
            )
            if (!enabled && disabledReason != null) {
                Text(
                    text = disabledReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.warning
                )
            } else if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }

        // Pill-shaped value trigger that morphs into the platter
        Box {
            Row(
                modifier = Modifier
                    .alpha(if (triggerVisible) 1f else 0f)
                    .clip(ArenaTheme.shapes.pillShape)
                    .background(colors.surfaceElevated)
                    .padding(horizontal = dimens.md, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimens.xs)
            ) {
                Text(
                    text = currentLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Default.UnfoldMore,
                    contentDescription = "Select $title",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(dimens.iconSm)
                )
            }

            GlassDropdownMenu(
                expanded = expanded,
                onDismissRequest = {
                    pendingSelection = null
                    expanded = false
                },
                alignToEnd = true,
                triggerLabelText = currentLabel,
                onTriggerVisibilityChanged = { visible -> triggerVisible = visible }
            ) {
                options.forEachIndexed { idx, opt ->
                    GlassDropdownItem(
                        title = opt.label,
                        subtitle = opt.subtitle,
                        selected = opt.value == selectedValue,
                        onClick = {
                            pendingSelection = opt.value
                            expanded = false
                        }
                    )
                    if (idx < options.lastIndex) {
                        GlassInsetDivider()
                    }
                }
            }
        }
    }
}

/**
 * Floating "Advanced Options" Flyout Trigger Row with pill morph (Addendum 5A).
 */
@Composable
fun GlassAdvancedFlyoutTriggerRow(
    title: String,
    summary: String? = null,
    flyoutContent: @Composable ColumnScope.() -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    var expanded by remember { mutableStateOf(false) }
    var triggerVisible by remember { mutableStateOf(true) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = dimens.touchTarget)
            .clickable { expanded = true }
            .padding(horizontal = dimens.lg, vertical = dimens.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = dimens.md)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary
            )
            if (summary != null) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }

        Box {
            Row(
                modifier = Modifier
                    .alpha(if (triggerVisible) 1f else 0f)
                    .clip(ArenaTheme.shapes.pillShape)
                    .background(colors.surfaceElevated)
                    .padding(horizontal = dimens.md, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimens.xs)
            ) {
                Text(
                    text = "Configure",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary
                )
                Icon(
                    imageVector = Icons.Default.UnfoldMore,
                    contentDescription = title,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(dimens.iconSm)
                )
            }

            GlassDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                alignToEnd = true,
                triggerLabelText = "Configure",
                onTriggerVisibilityChanged = { triggerVisible = it }
            ) {
                GlassDropdownSectionHeader(title)
                flyoutContent()
            }
        }
    }
}

@Composable
fun GlassDropdownToggleItem(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    enabled: Boolean = true,
    disabledReason: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = dimens.touchTarget)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = dimens.lg, vertical = dimens.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = dimens.sm)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) colors.textPrimary else colors.textSecondary.copy(alpha = 0.5f)
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            if (!enabled && disabledReason != null) {
                Text(
                    text = disabledReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.warning
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = if (enabled) onCheckedChange else null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onAccent,
                checkedTrackColor = colors.accent,
                uncheckedThumbColor = colors.textSecondary,
                uncheckedTrackColor = colors.gaugeTrack
            )
        )
    }
}

@Composable
fun GlassDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = ArenaTheme.dimens.hairline,
        color = ArenaTheme.colors.glassBorder
    )
}

@Composable
fun GlassInsetDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = ArenaTheme.dimens.lg),
        thickness = ArenaTheme.dimens.hairline,
        color = ArenaTheme.colors.glassBorder
    )
}

/**
 * Compact ring or bar gauge for the top strip (CPU, GPU, RAM, Storage).
 * Uses the single accent for gaugeFill.
 */
@Composable
fun ArenaCompactGauge(
    label: String,
    percent: Int?,
    useBarStyle: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val displayValue = percent?.let { "${it.coerceIn(0, 100)}%" } ?: "N/A"
    val progress = (percent?.coerceIn(0, 100) ?: 0) / 100f

    Row(
        modifier = modifier
            .semantics { contentDescription = "$label $displayValue" }
            .padding(horizontal = dimens.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimens.xs)
    ) {
        if (!useBarStyle) {
            Box(
                modifier = Modifier.size(dimens.ringGaugeSize),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = dimens.ringStroke.toPx()
                    val diameter = size.minDimension - strokePx
                    val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                    drawArc(
                        color = colors.gaugeTrack,
                        startAngle = 135f,
                        sweepAngle = 270f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = Size(diameter, diameter),
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                    if (percent != null) {
                        drawArc(
                            color = colors.gaugeFill,
                            startAngle = 135f,
                            sweepAngle = 270f * progress,
                            useCenter = false,
                            topLeft = topLeft,
                            size = Size(diameter, diameter),
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                }
                Text(
                    text = displayValue,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textPrimary
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
        } else {
            Column(modifier = Modifier.width(56.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                    Text(text = displayValue, style = MaterialTheme.typography.labelSmall, color = colors.textPrimary)
                }
                Spacer(modifier = Modifier.height(dimens.xs))
                Canvas(modifier = Modifier.fillMaxWidth().height(4.dp)) {
                    drawRoundRect(
                        color = colors.gaugeTrack,
                        size = size
                    )
                    if (percent != null) {
                        drawRoundRect(
                            color = colors.gaugeFill,
                            size = Size(size.width * progress, size.height)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AnyArenaLogoMark(
    modifier: Modifier = Modifier,
    ringProgress: Float = 1f,
    chevronProgress: Float = 1f
) {
    val colors = ArenaTheme.colors
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.085f
        val ringRadius = w * 0.36f
        val center = Offset(w / 2f, h * 0.54f)

        if (ringProgress > 0f) {
            drawArc(
                color = colors.textPrimary,
                startAngle = 130f,
                sweepAngle = 280f * ringProgress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(center.x - ringRadius, center.y - ringRadius),
                size = Size(ringRadius * 2f, ringRadius * 2f),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }

        if (chevronProgress > 0f) {
            val p = chevronProgress.coerceIn(0f, 1f)
            val apexY = h * (0.14f + (1f - p) * 0.18f)
            val baseBottom = h * 0.84f
            val path = Path().apply {
                moveTo(w * 0.50f, apexY)
                lineTo(w * 0.24f, baseBottom)
                lineTo(w * 0.35f, baseBottom)
                lineTo(w * 0.50f, apexY + (baseBottom - apexY) * 0.36f)
                lineTo(w * 0.65f, baseBottom)
                lineTo(w * 0.76f, baseBottom)
                close()
            }
            drawPath(
                path = path,
                color = colors.textPrimary.copy(alpha = p)
            )
            val barPath = Path().apply {
                moveTo(w * 0.39f, h * 0.62f)
                lineTo(w * 0.61f, h * 0.62f)
                lineTo(w * 0.64f, h * 0.70f)
                lineTo(w * 0.36f, h * 0.70f)
                close()
            }
            drawPath(
                path = barPath,
                color = colors.accent.copy(alpha = p)
            )
        }
    }
}

enum class ArenaIllustrationType {
    NO_GAMES,
    NO_SHIZUKU,
    NO_PERMISSION,
    ONBOARD_SHIZUKU,
    ONBOARD_PERMISSIONS,
    ONBOARD_READY
}

@Composable
fun ArenaVectorIllustration(
    type: ArenaIllustrationType,
    modifier: Modifier = Modifier.size(64.dp)
) {
    val colors = ArenaTheme.colors
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
        drawArc(
            color = colors.textSecondary,
            startAngle = 140f,
            sweepAngle = 260f,
            useCenter = false,
            topLeft = Offset(w * 0.1f, h * 0.1f),
            size = Size(w * 0.8f, h * 0.8f),
            style = stroke
        )
        when (type) {
            ArenaIllustrationType.NO_GAMES -> {
                drawRoundRect(
                    color = colors.textPrimary,
                    topLeft = Offset(w * 0.25f, h * 0.34f),
                    size = Size(w * 0.5f, h * 0.32f),
                    style = stroke
                )
            }
            ArenaIllustrationType.NO_SHIZUKU, ArenaIllustrationType.ONBOARD_SHIZUKU -> {
                val path = Path().apply {
                    moveTo(w * 0.32f, h * 0.38f)
                    lineTo(w * 0.46f, h * 0.50f)
                    lineTo(w * 0.32f, h * 0.62f)
                }
                drawPath(path, color = colors.textPrimary, style = stroke)
                drawLine(
                    color = colors.textPrimary,
                    start = Offset(w * 0.52f, h * 0.62f),
                    end = Offset(w * 0.68f, h * 0.62f),
                    strokeWidth = stroke.width
                )
            }
            ArenaIllustrationType.NO_PERMISSION, ArenaIllustrationType.ONBOARD_PERMISSIONS -> {
                val shield = Path().apply {
                    moveTo(w * 0.5f, h * 0.26f)
                    lineTo(w * 0.7f, h * 0.35f)
                    lineTo(w * 0.65f, h * 0.65f)
                    lineTo(w * 0.5f, h * 0.76f)
                    lineTo(w * 0.35f, h * 0.65f)
                    lineTo(w * 0.3f, h * 0.35f)
                    close()
                }
                drawPath(shield, color = colors.textPrimary, style = stroke)
            }
            ArenaIllustrationType.ONBOARD_READY -> {
                val check = Path().apply {
                    moveTo(w * 0.33f, h * 0.52f)
                    lineTo(w * 0.46f, h * 0.64f)
                    lineTo(w * 0.68f, h * 0.38f)
                }
                drawPath(check, color = colors.textPrimary, style = stroke)
            }
        }
    }
}

/**
 * Flat Neutral Chip Tag (Addendum 4.4 & 5B):
 * Uses flat neutral surface with no colored fills or accent borders.
 */
@Composable
fun ArenaChipTag(
    text: String
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    Surface(
        shape = ArenaTheme.shapes.chipShape,
        color = colors.surfaceElevated
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textPrimary,
            modifier = Modifier.padding(horizontal = dimens.sm, vertical = dimens.xs)
        )
    }
}
