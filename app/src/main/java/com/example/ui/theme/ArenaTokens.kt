package com.example.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

enum class ArenaThemeMode { LIGHT, DARK, SYSTEM, AMOLED }
enum class ArenaAccentSource { AMBIENT_COVER, DYNAMIC_MATERIAL, CUSTOM_SEED }
enum class ArenaBlurLevel(val radiusDp: Int) { OFF(0), LOW(8), MEDIUM(16), HIGH(26) }
enum class ArenaCornerStep { SHARP, BALANCED, ROUNDED }
enum class ArenaMotionSpeed(val multiplier: Float) { OFF(0f), NORMAL(1f), RELAXED(1.4f) }

/**
 * Pure Black, No-Gradient Token System (Addendum 5B):
 * - Dark mode background is true black (#000000) everywhere.
 * - Light mode background is plain flat light (#F2F2F7).
 * - Cards, rows, and menus use ONE neutral elevated surface (#212121 in dark, #FFFFFF in light).
 * - Text is #F3F3F3 in dark and #161616 in light.
 * - Single accent is used only for switch on-state, Play button, selected item check, and gauge fill.
 */
@Immutable
data class ArenaColors(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceGlass: Color,
    val glassBorder: Color,
    val accent: Color,
    val onAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val gaugeTrack: Color,
    val gaugeFill: Color,
    val scrim: Color,
    val isDark: Boolean
)

@Immutable
data class ArenaDimensions(
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    val touchTarget: Dp = 48.dp,
    val hairline: Dp = 1.dp,
    val topStripHeight: Dp = 56.dp,
    val ringGaugeSize: Dp = 36.dp,
    val ringStroke: Dp = 3.5.dp,
    val cardFocusedWidth: Dp = 340.dp,
    val cardFocusedHeight: Dp = 228.dp,
    val cardAppIconSize: Dp = 76.dp,
    val listAppIconSize: Dp = 40.dp,
    val sheetWidth: Dp = 390.dp,
    val sidebarHandleWidth: Dp = 10.dp,
    val sidebarHandleHeight: Dp = 96.dp,
    val sidebarRailWidth: Dp = 74.dp,
    val sidebarMainPanelWidth: Dp = 336.dp,
    val sidebarPanelWidth: Dp = 418.dp,
    val sidebarPanelHeight: Dp = 340.dp,
    val sidebarFlyoutWidth: Dp = 256.dp,
    val dropdownMaxWidth: Dp = 260.dp,
    val dropdownCornerRadius: Dp = 24.dp,
    val dropdownRowRadius: Dp = 18.dp,
    val floatingWindowMinW: Dp = 260.dp,
    val floatingWindowMinH: Dp = 180.dp,
    val iconSm: Dp = 16.dp,
    val iconMd: Dp = 20.dp,
    val iconLg: Dp = 24.dp,
    val heroMarkSize: Dp = 88.dp
)

@Immutable
data class ArenaShapes(
    val cardShape: Shape,
    val sheetShape: Shape,
    val dropdownShape: Shape,
    val dropdownRowShape: Shape,
    val buttonShape: Shape,
    val chipShape: Shape,
    val pillShape: Shape = CircleShape
)

@Immutable
data class ArenaMotionTokens(
    val fastMs: Int,
    val mediumMs: Int,
    val slowMs: Int,
    val springDamping: Float = 0.75f,
    val springStiffness: Float = 400f,
    val reduceMotion: Boolean = false
)

val ArenaFontFamily = FontFamily(
    Font(R.font.roboto, FontWeight.Normal),
    Font(R.font.roboto, FontWeight.Medium),
    Font(R.font.roboto, FontWeight.SemiBold),
    Font(R.font.roboto, FontWeight.Bold)
)

const val ARENA_TABULAR_NUMS = "tnum"

val ArenaTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = (-0.25).sp
    ),
    displayMedium = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 45.sp,
        lineHeight = 52.sp,
        letterSpacing = 0.sp
    ),
    displaySmall = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.25).sp,
        fontFeatureSettings = ARENA_TABULAR_NUMS
    ),
    headlineLarge = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = ARENA_TABULAR_NUMS
    ),
    titleLarge = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.1.sp
    ),
    titleSmall = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
        fontFeatureSettings = ARENA_TABULAR_NUMS
    ),
    bodyLarge = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.15.sp
    ),
    bodySmall = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp
    ),
    labelLarge = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
        fontFeatureSettings = ARENA_TABULAR_NUMS
    ),
    labelMedium = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = ARENA_TABULAR_NUMS
    ),
    labelSmall = TextStyle(
        fontFamily = ArenaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = ARENA_TABULAR_NUMS
    )
)

object ArenaPaletteSeeds {
    val CyanSeed = Color(0xFF22D3EE)
    val EmeraldSeed = Color(0xFF10B981)
    val AmberSeed = Color(0xFFF59E0B)
    val CrimsonSeed = Color(0xFFF43F5E)
    val VioletSeed = Color(0xFFA855F7)
    val ElectricBlueSeed = Color(0xFF38BDF8)

    val SeedOptions = listOf(
        CyanSeed,
        EmeraldSeed,
        ElectricBlueSeed,
        VioletSeed,
        AmberSeed,
        CrimsonSeed
    )

    val SeedNames = listOf(
        "Cyan",
        "Emerald",
        "Electric Blue",
        "Violet",
        "Amber",
        "Crimson"
    )

    fun handleTextColorArgb(themeMode: ArenaThemeMode): Int {
        return if (themeMode == ArenaThemeMode.LIGHT) {
            0xFF161616.toInt()
        } else {
            0xFFF3F3F3.toInt()
        }
    }
}

val LocalArenaColors = staticCompositionLocalOf {
    ArenaColors(
        background = Color(0xFF000000),
        surface = Color(0xFF212121),
        surfaceElevated = Color(0xFF2C2C2E),
        surfaceGlass = Color(0xEB212121),
        glassBorder = Color(0x26FFFFFF),
        accent = Color(0xFF22D3EE),
        onAccent = Color(0xFF000000),
        textPrimary = Color(0xFFF3F3F3),
        textSecondary = Color(0xFF9E9E9E),
        success = Color(0xFF10B981),
        warning = Color(0xFFF59E0B),
        danger = Color(0xFFF43F5E),
        gaugeTrack = Color(0xFF333333),
        gaugeFill = Color(0xFF22D3EE),
        scrim = Color(0xB3000000),
        isDark = true
    )
}

val LocalArenaDimensions = staticCompositionLocalOf { ArenaDimensions() }
val LocalArenaShapes = staticCompositionLocalOf {
    ArenaShapes(
        cardShape = SmoothRoundedShape(20.dp),
        sheetShape = SmoothRoundedShape(24.dp),
        dropdownShape = RoundedCornerShape(24.dp),
        dropdownRowShape = SmoothRoundedShape(18.dp),
        buttonShape = SmoothRoundedShape(12.dp),
        chipShape = RoundedCornerShape(8.dp)
    )
}
val LocalArenaMotion = staticCompositionLocalOf {
    ArenaMotionTokens(fastMs = 160, mediumMs = 240, slowMs = 340)
}
val LocalArenaBlurLevel = staticCompositionLocalOf { ArenaBlurLevel.MEDIUM }
val LocalArenaTintStrength = staticCompositionLocalOf { 0.90f }

object ArenaTheme {
    val colors: ArenaColors
        @Composable get() = LocalArenaColors.current
    val dimens: ArenaDimensions
        @Composable get() = LocalArenaDimensions.current
    val shapes: ArenaShapes
        @Composable get() = LocalArenaShapes.current
    val motion: ArenaMotionTokens
        @Composable get() = LocalArenaMotion.current
    val blurLevel: ArenaBlurLevel
        @Composable get() = LocalArenaBlurLevel.current
    val tintStrength: Float
        @Composable get() = LocalArenaTintStrength.current
}

@Composable
fun ArenaThemeProvider(
    themeMode: ArenaThemeMode = ArenaThemeMode.DARK,
    accentSource: ArenaAccentSource = ArenaAccentSource.AMBIENT_COVER,
    customSeedIndex: Int = 0,
    ambientAccent: Color = ArenaPaletteSeeds.CyanSeed,
    blurLevel: ArenaBlurLevel = ArenaBlurLevel.MEDIUM,
    tintStrength: Float = 0.90f,
    cornerStep: ArenaCornerStep = ArenaCornerStep.BALANCED,
    motionSpeed: ArenaMotionSpeed = ArenaMotionSpeed.NORMAL,
    translucentBackground: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ArenaThemeMode.LIGHT -> false
        ArenaThemeMode.DARK, ArenaThemeMode.AMOLED -> true
        ArenaThemeMode.SYSTEM -> systemDark
    }

    val dynamicAccent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (useDark) dynamicDarkColorScheme(context).primary else dynamicLightColorScheme(context).primary
    } else {
        ArenaPaletteSeeds.CyanSeed
    }

    val targetAccent = when (accentSource) {
        ArenaAccentSource.AMBIENT_COVER -> ambientAccent
        ArenaAccentSource.DYNAMIC_MATERIAL -> dynamicAccent
        ArenaAccentSource.CUSTOM_SEED -> ArenaPaletteSeeds.SeedOptions[customSeedIndex.coerceIn(0, ArenaPaletteSeeds.SeedOptions.lastIndex)]
    }

    // Pure Black (#000000) in Dark mode on EVERY screen, flat light (#F2F2F7) in Light mode (Addendum 5B)
    val rawBg = if (useDark) Color(0xFF000000) else Color(0xFFF2F2F7)
    // ONE neutral elevated surface (#212121 on black in dark, #FFFFFF in light)
    val rawSurface = if (useDark) Color(0xFF212121) else Color(0xFFFFFFFF)
    val rawElevated = if (useDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)

    val effectiveAlpha = if (blurLevel == ArenaBlurLevel.OFF) 1.0f else tintStrength.coerceIn(0.84f, 0.96f)
    val rawGlass = if (useDark) {
        Color(0xFF212121).copy(alpha = effectiveAlpha)
    } else {
        Color(0xFFFFFFFF).copy(alpha = effectiveAlpha)
    }

    val animDuration = (200 * motionSpeed.multiplier).toInt().coerceAtLeast(1)
    val animatedBg = animateColorAsState(rawBg, tween(animDuration), label = "bg").value
    val animatedSurface = animateColorAsState(rawSurface, tween(animDuration), label = "surface").value
    val animatedGlass = animateColorAsState(rawGlass, tween(animDuration), label = "glass").value
    val animatedAccent = animateColorAsState(targetAccent, tween(animDuration), label = "accent").value
    val onAccentColor = if (animatedAccent.luminance() > 0.45f) Color(0xFF000000) else Color(0xFFFFFFFF)

    val baseArenaColors = ArenaColors(
        background = animatedBg,
        surface = animatedSurface,
        surfaceElevated = rawElevated,
        surfaceGlass = animatedGlass,
        glassBorder = if (useDark) Color(0x22FFFFFF) else Color(0x1E000000),
        accent = animatedAccent,
        onAccent = onAccentColor,
        textPrimary = if (useDark) Color(0xFFF3F3F3) else Color(0xFF161616),
        textSecondary = if (useDark) Color(0xFF9E9E9E) else Color(0xFF636366),
        success = Color(0xFF10B981),
        warning = Color(0xFFF59E0B),
        danger = Color(0xFFF43F5E),
        gaugeTrack = if (useDark) Color(0xFF333333) else Color(0xFFD1D1D6),
        gaugeFill = animatedAccent,
        scrim = Color(0xB3000000),
        isDark = useDark
    )
    // With window blur active the surface behind the UI shows through, frosted by the system.
    val arenaColors = if (translucentBackground) {
        baseArenaColors.copy(background = baseArenaColors.background.copy(alpha = 0.58f))
    } else {
        baseArenaColors
    }

    val shapes = when (cornerStep) {
        ArenaCornerStep.SHARP -> ArenaShapes(
            cardShape = SmoothRoundedShape(14.dp),
            sheetShape = SmoothRoundedShape(18.dp),
            dropdownShape = RoundedCornerShape(24.dp),
            dropdownRowShape = SmoothRoundedShape(18.dp),
            buttonShape = SmoothRoundedShape(10.dp),
            chipShape = RoundedCornerShape(6.dp)
        )
        ArenaCornerStep.BALANCED -> ArenaShapes(
            cardShape = SmoothRoundedShape(20.dp),
            sheetShape = SmoothRoundedShape(24.dp),
            dropdownShape = RoundedCornerShape(24.dp),
            dropdownRowShape = SmoothRoundedShape(18.dp),
            buttonShape = SmoothRoundedShape(12.dp),
            chipShape = RoundedCornerShape(8.dp)
        )
        ArenaCornerStep.ROUNDED -> ArenaShapes(
            cardShape = SmoothRoundedShape(24.dp),
            sheetShape = SmoothRoundedShape(28.dp),
            dropdownShape = RoundedCornerShape(24.dp),
            dropdownRowShape = SmoothRoundedShape(18.dp),
            buttonShape = SmoothRoundedShape(14.dp),
            chipShape = RoundedCornerShape(10.dp)
        )
    }

    val motion = ArenaMotionTokens(
        fastMs = (160 * motionSpeed.multiplier).toInt(),
        mediumMs = (240 * motionSpeed.multiplier).toInt(),
        slowMs = (340 * motionSpeed.multiplier).toInt(),
        reduceMotion = motionSpeed == ArenaMotionSpeed.OFF
    )

    val m3Scheme = if (useDark) {
        darkColorScheme(
            primary = arenaColors.accent,
            onPrimary = arenaColors.onAccent,
            background = arenaColors.background,
            surface = arenaColors.surface,
            onBackground = arenaColors.textPrimary,
            onSurface = arenaColors.textPrimary,
            secondary = arenaColors.accent,
            error = arenaColors.danger
        )
    } else {
        lightColorScheme(
            primary = arenaColors.accent,
            onPrimary = arenaColors.onAccent,
            background = arenaColors.background,
            surface = arenaColors.surface,
            onBackground = arenaColors.textPrimary,
            onSurface = arenaColors.textPrimary,
            secondary = arenaColors.accent,
            error = arenaColors.danger
        )
    }

    val defaultTextStyle = ArenaTypography.bodyMedium.copy(
        fontFamily = ArenaFontFamily,
        color = arenaColors.textPrimary
    )

    // Layouts must not break when the user changes the system font size: keep fontScale at 1 for all AnyArena UI.
    val baseDensity = androidx.compose.ui.platform.LocalDensity.current
    val fixedDensity = androidx.compose.ui.unit.Density(baseDensity.density * ArenaUiScale.factor, 1f)

    CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides fixedDensity,
        LocalArenaColors provides arenaColors,
        LocalArenaDimensions provides ArenaDimensions(),
        LocalArenaShapes provides shapes,
        LocalArenaMotion provides motion,
        LocalArenaBlurLevel provides blurLevel,
        LocalArenaTintStrength provides effectiveAlpha,
        LocalTextStyle provides defaultTextStyle
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = ArenaTypography,
            content = content
        )
    }
}

/**
 * Fixed brand palette for the gamepad mark and the thriller boot sequence.
 * Intentionally theme-independent so the logo and boot animation always look the same.
 */
object ArenaBrand {
    val Black = Color(0xFF000000)
    val Ink = Color(0xFF14060E)
    val Crimson = Color(0xFFFF2A55)
    val Ember = Color(0xFFFF5A2A)
    val Amber = Color(0xFFFFB020)
    val Bolt = Color(0xFFFFF4D6)
    val HotWhite = Color(0xFFFFF1EA)
    val GlitchCyan = Color(0xFF22E4FF)
}
