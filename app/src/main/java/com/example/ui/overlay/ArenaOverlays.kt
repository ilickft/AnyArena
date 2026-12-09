package com.example.ui.overlay

import android.graphics.SurfaceTexture
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Minimize
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.ScreenLockLandscape
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Window
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.FloatingWindowMode
import com.example.data.GameEntity
import com.example.data.ProfileEntity
import com.example.system.FeatureCapability
import com.example.system.FeatureKey
import com.example.system.FloatingWindowSession
import com.example.system.LiveHardwareMetrics
import com.example.system.SnapPreset
import com.example.ui.InstalledAppCandidate
import com.example.ui.components.AppIconAvatar
import com.example.ui.components.ArenaChipTag
import com.example.ui.components.FlatSurfaceCard
import com.example.ui.components.GlassDivider
import com.example.ui.components.GlassDropdownItem
import com.example.ui.components.GlassDropdownSectionHeader
import com.example.ui.components.GlassDropdownToggleItem
import com.example.ui.components.GlassInsetDivider
import com.example.ui.components.GlassPanel
import com.example.ui.components.arenaTapSound
import com.example.ui.theme.ArenaTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sin

enum class SidebarAssistantTab {
    PERFORMANCE,
    TOOLS,
    ME
}

private enum class PerformanceDropdownId {
    PERF_MODE,
    REFRESH_RATE,
    FPS_CAP,
    DISPLAY_PROFILE,
    GAME_MODE
}

private data class PerfOpenRequest(
    val id: PerformanceDropdownId,
    val leftPx: Int,
    val topPx: Int,
    val widthPx: Int,
    val heightPx: Int
)

/** Natural content height of each dropdown (header 30dp, rows 48dp, divider 10dp, padding 8dp). */
private fun perfDropdownContentHeightDp(id: PerformanceDropdownId?): Int = when (id) {
    PerformanceDropdownId.PERF_MODE -> 30 + 3 * 48 + 8
    PerformanceDropdownId.REFRESH_RATE, PerformanceDropdownId.FPS_CAP -> 30 + 4 * 48 + 8
    PerformanceDropdownId.GAME_MODE -> 30 + 2 * 48 + 8
    PerformanceDropdownId.DISPLAY_PROFILE -> 30 + 5 * 48 + 10 + 30 + 4 * 48 + 8
    null -> 100
}

internal data class AssistantToolTileDef(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val isToggle: Boolean,
    val isOn: Boolean = false,
    val available: Boolean = true,
    val unavailableReason: String = "",
    val onClick: () -> Unit
)

/**
 * Game Assistant In-Game Sidebar Panel (Addendum 6 & 7):
 * Hosted ONLY inside `InGameOverlayWindowController`'s real `TYPE_APPLICATION_OVERLAY` window.
 *
 * Layout:
 * - Fixed-size panel on the chosen side, ~95% of window height, never resizes.
 * - Opens with a spring slide from the edge; closes on outside tap, Back, or swipe toward the edge.
 * - Two parts (mirrored when docked on the right so the rail stays on the outer edge):
 *   a) Slim vertical rail:
 *      - Tabs: Performance, Tools, Me (icon above label; selected tab uses accent, others secondary text).
 *      - Divider, then pinned apps for floating windows (app icons; tap opens/focuses floating window,
 *        long-press opens another window of the same app).
 *   b) Main content panel (large radius, glass per Addendum 5):
 *      - Top stats row, 3 columns, label small and value large: Network latency (ms), Frame rate (fps), Temperature (C).
 *      - Full-width brightness slider with a lock icon on the thumb (brightness lock).
 *      - Active tab content (Performance fluid morphing dropdown rows, Tools 3-column tile grid / Windows launcher tray, or Me tab).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameAssistantSidebarOverlayWindow(
    isOpen: Boolean,
    rightSide: Boolean,
    activeGame: GameEntity?,
    activeProfile: ProfileEntity,
    capabilities: Map<FeatureKey, FeatureCapability>,
    metrics: LiveHardwareMetrics,
    pinnedWindowApps: List<GameEntity>,
    helperAppCandidates: List<InstalledAppCandidate>,
    sessionStartMs: Long,
    sevenDayPlaytimeMinutes: Int,
    isRecording: Boolean,
    hudVisible: Boolean,
    notesVisible: Boolean,
    stopwatchVisible: Boolean,
    initialBrightness: Int,
    statusBanner: String?,
    floatingWindowMode: FloatingWindowMode = FloatingWindowMode.TASKBAR_FREEFORM,
    onSwitchFloatingWindowMode: (FloatingWindowMode) -> Unit = {},
    onRequestClose: () -> Unit,
    onExitAnimationFinished: () -> Unit,
    onBrightnessChanged: (Int, Boolean) -> Unit,
    onUpdateProfile: (ProfileEntity) -> Unit,
    onLaunchFloatingWindow: (String, String, Boolean) -> Unit,
    onTogglePinnedWindowApp: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onAddCurrentAppToLibrary: () -> Unit,
    onProbeNetworkAndToggleLowLatency: () -> Unit,
    onToggleHud: () -> Unit,
    onToggleNotes: () -> Unit,
    onToggleStopwatch: () -> Unit,
    onFreeMemory: () -> Unit,
    onTakeScreenshot: () -> Unit,
    onToggleRecord: () -> Unit,
    onOpenGameProfileInAnyArena: () -> Unit,
    onOpenAnyArenaHome: () -> Unit,
    onRestoreDisplayNow: () -> Unit,
    onShowUnavailableReason: (String) -> Unit,
    extras: SidebarExtras = SidebarExtras.EMPTY,
    toolLayoutCsv: String? = null,
    onSaveToolLayout: (String) -> Unit = {},
    recentWindowAppsCsv: String? = null
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val motion = ArenaTheme.motion
    val density = LocalDensity.current

    var selectedTab by remember { mutableStateOf(SidebarAssistantTab.TOOLS) }
    var customizeOpen by remember { mutableStateOf(false) }
    var customizeTiles by remember { mutableStateOf<List<AssistantToolTileDef>>(emptyList()) }
    var showWindowsLauncherTray by remember { mutableStateOf(false) }
    var showManageWindowApps by remember { mutableStateOf(false) }
    var windowsSearchQuery by remember { mutableStateOf("") }

    var brightnessVal by remember(initialBrightness) { mutableFloatStateOf(initialBrightness.toFloat()) }

    // Panel spring slide animation (1f = offscreen, 0f = settled onscreen)
    val slideFraction = remember { Animatable(1f) }
    LaunchedEffect(isOpen) {
        if (isOpen) {
            if (motion.reduceMotion) {
                slideFraction.animateTo(0f, tween(140))
            } else {
                slideFraction.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 380f)
                )
            }
        } else {
            showManageWindowApps = false
            showWindowsLauncherTray = false
            if (motion.reduceMotion) {
                slideFraction.animateTo(1f, tween(140))
            } else {
                slideFraction.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = 400f)
                )
            }
            onExitAnimationFinished()
        }
    }

    // Fluid morphing dropdown state for Performance tab choices (Addendum 3 & 5A)
    var activePerfDropdown by remember { mutableStateOf<PerformanceDropdownId?>(null) }
    var retainedPerfDropdown by remember { mutableStateOf<PerformanceDropdownId?>(null) }
    var keepPerfDropdownComposed by remember { mutableStateOf(false) }
    val perfMorphProgress = remember { Animatable(0f) }
    var perfAnchorLeftPx by remember { mutableIntStateOf(60) }
    var perfAnchorTopPx by remember { mutableIntStateOf(120) }
    var perfAnchorWidthPx by remember { mutableIntStateOf(0) }
    var perfAnchorHeightPx by remember { mutableIntStateOf(0) }
    var queuedPerfOpen by remember { mutableStateOf<PerfOpenRequest?>(null) }
    var pendingPerfAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(activePerfDropdown, isOpen, selectedTab, showManageWindowApps) {
        if (!isOpen || selectedTab != SidebarAssistantTab.PERFORMANCE || showManageWindowApps) {
            activePerfDropdown = null
            queuedPerfOpen = null
        }
        if (activePerfDropdown != null) {
            retainedPerfDropdown = activePerfDropdown
            keepPerfDropdownComposed = true
            if (motion.reduceMotion) {
                perfMorphProgress.animateTo(1f, tween(140))
            } else {
                perfMorphProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.75f, stiffness = 400f)
                )
            }
        } else if (keepPerfDropdownComposed) {
            if (motion.reduceMotion) {
                perfMorphProgress.animateTo(0f, tween(140))
            } else {
                perfMorphProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 340f)
                )
            }
            keepPerfDropdownComposed = false
            pendingPerfAction?.let { act ->
                pendingPerfAction = null
                act()
            }
            // Switching between dropdowns: the old platter has fully morphed back, now open the next one.
            queuedPerfOpen?.let { q ->
                queuedPerfOpen = null
                perfAnchorLeftPx = q.leftPx
                perfAnchorTopPx = q.topPx
                perfAnchorWidthPx = q.widthPx
                perfAnchorHeightPx = q.heightPx
                activePerfDropdown = q.id
            }
        }
    }

    // Session elapsed timer for Me tab
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isOpen, selectedTab) {
        while (isActive && isOpen) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    // Portrait games: the landscape-sized panel would cover the whole screen, so shrink it.
    var rootSizePx by remember { mutableStateOf(IntSize.Zero) }
    val isPortraitHost = rootSizePx.width in 1 until rootSizePx.height
    val panelHeightFraction = if (isPortraitHost) 0.62f else 0.95f
    val mainPanelWidth = if (isPortraitHost) {
        (with(density) { rootSizePx.width.toDp() } - dimens.sidebarRailWidth - 56.dp)
            .coerceIn(240.dp, dimens.sidebarMainPanelWidth)
    } else {
        dimens.sidebarMainPanelWidth
    }

    val slidePx = with(density) {
        val totalW = (dimens.sidebarPanelWidth + 24.dp).toPx()
        val signed = if (rightSide) totalW * slideFraction.value else -totalW * slideFraction.value
        signed.roundToInt()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { rootSizePx = it }
            .arenaTapSound()
            .testTag("in_game_sidebar_overlay_root")
    ) {
        if (customizeOpen) {
            // Full-screen Customize interface; sits above everything else in the panel window.
            Box(modifier = Modifier.fillMaxSize().zIndex(10f)) {
                SidebarCustomizeScreen(
                    baseTiles = customizeTiles,
                    extras = extras,
                    layoutCsv = toolLayoutCsv,
                    onSaveLayout = onSaveToolLayout,
                    onUnavailable = onShowUnavailableReason,
                    onDone = { customizeOpen = false }
                )
            }
        }
        // Full-screen outside-tap catcher: consumes tap and closes panel so touch NEVER reaches the game (Addendum 6.3)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        if (activePerfDropdown != null) {
                            pendingPerfAction = null
                            activePerfDropdown = null
                        } else {
                            onRequestClose()
                        }
                    }
                )
        )

        // Fixed-size Game Assistant Sidebar Container (~95% of window height, never resizes)
        Row(
            modifier = Modifier
                .align(if (rightSide) Alignment.CenterEnd else Alignment.CenterStart)
                .fillMaxHeight(panelHeightFraction)
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = dimens.sm)
                .offset { IntOffset(slidePx, 0) }
                .pointerInput(rightSide) {
                    var dragSum = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dragSum = 0f },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            dragSum += amount
                            // Swipe toward the docked edge closes the panel (Addendum 6.3)
                            if ((rightSide && dragSum > 36f) || (!rightSide && dragSum < -36f)) {
                                onRequestClose()
                            }
                        }
                    )
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {} // Consume taps inside panel bounds
                ),
            horizontalArrangement = Arrangement.spacedBy(dimens.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val railComposable: @Composable () -> Unit = {
                SidebarVerticalRail(
                    selectedTab = selectedTab,
                    isManageAppsMode = showManageWindowApps,
                    onSelectTab = { tab ->
                        showManageWindowApps = false
                        showWindowsLauncherTray = false
                        activePerfDropdown = null
                        selectedTab = tab
                    },
                    pinnedApps = pinnedWindowApps,
                    helperFallbackApps = helperAppCandidates.filter { !it.isGameCategory }.ifEmpty { helperAppCandidates }.take(4),
                    onTapPinnedApp = { pkg, title ->
                        if (showManageWindowApps) {
                            onTogglePinnedWindowApp(pkg, title, false)
                        } else {
                            onLaunchFloatingWindow(pkg, title, false)
                        }
                    },
                    onLongPressPinnedApp = { pkg, title ->
                        if (!showManageWindowApps) {
                            onLaunchFloatingWindow(pkg, title, true)
                        }
                    },
                    onRemovePinnedApp = { pkg, title ->
                        onTogglePinnedWindowApp(pkg, title, false)
                    },
                    onOpenManageApps = {
                        activePerfDropdown = null
                        showManageWindowApps = !showManageWindowApps
                    }
                )
            }

            val mainPanelComposable: @Composable () -> Unit = {
                GlassPanel(
                    modifier = Modifier
                        .width(mainPanelWidth)
                        .fillMaxHeight()
                        .testTag("sidebar_glass_panel"),
                    shape = ArenaTheme.shapes.sheetShape,
                    softShadowElevation = 16.dp
                ) {
                    if (showManageWindowApps) {
                        SidebarManageFloatingAppsPanel(
                            pinnedApps = pinnedWindowApps,
                            allInstalledApps = helperAppCandidates,
                            onToggleAppPinned = onTogglePinnedWindowApp,
                            onDone = { showManageWindowApps = false }
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(dimens.md),
                            verticalArrangement = Arrangement.spacedBy(dimens.sm)
                        ) {
                            // 1. TOP STATS ROW: 3 columns, label small and value large (Addendum 6.3b)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(ArenaTheme.shapes.cardShape)
                                    .background(colors.surface)
                                    .padding(vertical = dimens.sm, horizontal = dimens.xs),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AssistantTopStatColumn(
                                    label = "Network latency",
                                    value = metrics.latencyMs?.let { "$it ms" } ?: "—",
                                    modifier = Modifier.weight(1f)
                                )
                                AssistantTopStatColumn(
                                    label = "Frame rate",
                                    value = metrics.fps?.let { "$it fps" } ?: "—",
                                    modifier = Modifier.weight(1f)
                                )
                                AssistantTopStatColumn(
                                    label = "Temperature",
                                    value = metrics.temperatureCelsius?.let {
                                        String.format(Locale.US, "%.1f °C", it)
                                    } ?: "—",
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            // 2. FULL-WIDTH BRIGHTNESS SLIDER WITH LOCK ICON ON THUMB (Addendum 6.3b)
                            BrightnessSliderWithLockThumb(
                                brightness0to255 = brightnessVal,
                                brightnessLocked = activeProfile.brightnessLock,
                                onBrightnessChange = { newVal ->
                                    brightnessVal = newVal
                                    onBrightnessChanged(newVal.roundToInt(), activeProfile.brightnessLock)
                                },
                                onToggleBrightnessLock = {
                                    val nextLock = !activeProfile.brightnessLock
                                    onUpdateProfile(activeProfile.copy(brightnessLock = nextLock))
                                    onBrightnessChanged(brightnessVal.roundToInt(), nextLock)
                                }
                            )

                            GlassDivider()

                            // 3. TAB CONTENT AREA (Fixed size, internal scroll if needed)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            ) {
                                when {
                                    showWindowsLauncherTray -> {
                                        SidebarWindowsLauncherTray(
                                            recentPackages = recentWindowAppsCsv.orEmpty().split(',').filter { it.isNotBlank() },
                                            pinnedApps = pinnedWindowApps,
                                            allHelperApps = helperAppCandidates,
                                            floatingWindowMode = floatingWindowMode,
                                            onSwitchFloatingWindowMode = onSwitchFloatingWindowMode,
                                            onBackToTools = { showWindowsLauncherTray = false },
                                            onOpenManageApps = { showManageWindowApps = true },
                                            onLaunchApp = { pkg, title, newInstance ->
                                                onLaunchFloatingWindow(pkg, title, newInstance)
                                            }
                                        )
                                    }

                                    selectedTab == SidebarAssistantTab.PERFORMANCE -> {
                                        SidebarPerformanceTabContent(
                                            activeProfile = activeProfile,
                                            capabilities = capabilities,
                                            activeDropdown = activePerfDropdown,
                                            retainedDropdown = if (keepPerfDropdownComposed) retainedPerfDropdown else null,
                                            onOpenDropdown = { id, leftPx, topPx, widthPx, heightPx ->
                                                val request = PerfOpenRequest(id, leftPx, topPx, widthPx, heightPx)
                                                when {
                                                    activePerfDropdown == id -> activePerfDropdown = null
                                                    activePerfDropdown != null -> {
                                                        // Close the current platter first, then open the new one.
                                                        queuedPerfOpen = request
                                                        activePerfDropdown = null
                                                    }
                                                    else -> {
                                                        perfAnchorLeftPx = request.leftPx
                                                        perfAnchorTopPx = request.topPx
                                                        perfAnchorWidthPx = request.widthPx
                                                        perfAnchorHeightPx = request.heightPx
                                                        activePerfDropdown = id
                                                    }
                                                }
                                            },
                                            onToggleAllowFloatingWindows = { allow ->
                                                onUpdateProfile(
                                                    activeProfile.copy(
                                                        allowFloatingWindows = allow
                                                    )
                                                )
                                            },
                                            onShowUnavailableReason = onShowUnavailableReason
                                        )
                                    }

                                    selectedTab == SidebarAssistantTab.TOOLS -> {
                                        val tools = buildAssistantToolTiles(
                                            activeGame = activeGame,
                                            activeProfile = activeProfile,
                                            capabilities = capabilities,
                                            isRecording = isRecording,
                                            hudVisible = hudVisible,
                                            notesVisible = notesVisible,
                                            stopwatchVisible = stopwatchVisible,
                                            onAddCurrentAppToLibrary = onAddCurrentAppToLibrary,
                                            onProbeNetworkAndToggleLowLatency = onProbeNetworkAndToggleLowLatency,
                                            onUpdateProfile = onUpdateProfile,
                                            onToggleHud = onToggleHud,
                                            onFreeMemory = onFreeMemory,
                                            onTakeScreenshot = onTakeScreenshot,
                                            onToggleRecord = onToggleRecord,
                                            onOpenWindowsTray = { showWindowsLauncherTray = true },
                                            onToggleNotes = onToggleNotes,
                                            onToggleStopwatch = onToggleStopwatch
                                        )
                                        SidebarToolsTab(
                                            baseTiles = tools,
                                            extras = extras,
                                            layoutCsv = toolLayoutCsv,
                                            onSaveLayout = onSaveToolLayout,
                                            onUnavailable = onShowUnavailableReason,
                                            onRequestCustomize = {
                                                customizeTiles = tools
                                                customizeOpen = true
                                            }
                                        )
                                    }

                                    selectedTab == SidebarAssistantTab.ME -> {
                                        val elapsedSec = if (sessionStartMs > 0L) {
                                            ((nowMs - sessionStartMs) / 1000L).coerceAtLeast(0L)
                                        } else {
                                            0L
                                        }
                                        SidebarMeTabContent(
                                            activeGame = activeGame,
                                            todayPlaytimeMinutes = activeGame?.todayPlaytimeMinutes ?: 0,
                                            sevenDayPlaytimeMinutes = sevenDayPlaytimeMinutes.coerceAtLeast(
                                                activeGame?.todayPlaytimeMinutes ?: 0
                                            ),
                                            elapsedSessionSeconds = elapsedSec,
                                            onOpenGameProfile = onOpenGameProfileInAnyArena,
                                            onOpenAnyArena = onOpenAnyArenaHome,
                                            onRestoreDisplayNow = onRestoreDisplayNow
                                        )
                                    }
                                }
                            }

                            // Optional 1-line status/unavailable reason footer inside the fixed panel
                            if (!statusBanner.isNullOrBlank()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(ArenaTheme.shapes.buttonShape)
                                        .background(colors.surface)
                                        .padding(horizontal = dimens.sm, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = statusBanner,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Addendum 6.3a: Mirrored when docked on the right so the rail stays on the outer edge
            if (rightSide) {
                mainPanelComposable()
                railComposable()
            } else {
                railComposable()
                mainPanelComposable()
            }
        }

        // FLUID MORPHING DROPDOWN PLATTER FOR PERFORMANCE TAB CHOICES (Addendum 3 & 5A)
        if (keepPerfDropdownComposed || perfMorphProgress.value > 0.005f) {
            val p = perfMorphProgress.value
            val clampedP = p.coerceIn(0f, 1.06f)
            val hostView = LocalView.current
            val hostW = hostView.width.takeIf { it > 0 } ?: with(density) { 360.dp.roundToPx() }
            val hostH = hostView.height.takeIf { it > 0 } ?: with(density) { 640.dp.roundToPx() }
            val marginPx = with(density) { 16.dp.roundToPx() }

            // Start exactly on the trigger pill, end on the full menu rect.
            val startWpx = perfAnchorWidthPx.coerceAtLeast(with(density) { 72.dp.roundToPx() })
            val startHpx = perfAnchorHeightPx.coerceAtLeast(with(density) { 30.dp.roundToPx() })
            val targetWpx = with(density) { dimens.dropdownMaxWidth.roundToPx() }
                .coerceAtMost((hostW - 2 * marginPx).coerceAtLeast(startWpx))
            val targetHpx = with(density) { perfDropdownContentHeightDp(retainedPerfDropdown).dp.roundToPx() }
                .coerceAtMost((hostH - 2 * marginPx).coerceAtLeast(startHpx))

            val curWpx = (startWpx + (targetWpx - startWpx) * clampedP).roundToInt()
            val curHpx = (startHpx + (targetHpx - startHpx) * clampedP).roundToInt()
            val currentW = with(density) { curWpx.toDp() }
            val currentH = with(density) { curHpx.toDp() }
            val currentRadius = with(density) {
                val startR = (startHpx / 2f).toDp().value
                (startR + (24f - startR) * p.coerceIn(0f, 1f)).coerceIn(12f, 40f).dp
            }

            val dipFactor = if (!motion.reduceMotion && p in 0.01f..0.42f) {
                sin((p / 0.42f) * Math.PI.toFloat())
            } else {
                0f
            }
            val dipPx = with(density) { (6.dp.toPx() * dipFactor).roundToInt() }

            // The menu grows leftwards from the pill's right edge and downwards from its top edge,
            // then slides to stay fully inside the window (clamped against its TARGET size, so it never jumps).
            val startRight = perfAnchorLeftPx + startWpx
            val xFinal = (startRight - targetWpx)
                .coerceIn(marginPx, (hostW - targetWpx - marginPx).coerceAtLeast(marginPx))
            val yFinal = perfAnchorTopPx
                .coerceIn(marginPx, (hostH - targetHpx - marginPx).coerceAtLeast(marginPx))
            val platterX = (perfAnchorLeftPx + (xFinal - perfAnchorLeftPx) * clampedP).roundToInt()
            val platterY = (perfAnchorTopPx + (yFinal - perfAnchorTopPx) * clampedP).roundToInt() + dipPx

            val rowsAlpha = ((p - 0.25f) / 0.50f).coerceIn(0f, 1f)

            Box(
                modifier = Modifier
                    .offset { IntOffset(platterX, platterY) }
                    .zIndex(25f)
            ) {
                GlassPanel(
                    modifier = Modifier
                        .width(currentW)
                        .height(currentH)
                        .testTag("sidebar_perf_morph_platter"),
                    shape = RoundedCornerShape(currentRadius),
                    softShadowElevation = 18.dp
                ) {
                    if (rowsAlpha > 0.01f) {
                        Column(
                            modifier = Modifier
                                .alpha(rowsAlpha)
                                .verticalScroll(rememberScrollState())
                                .padding(dimens.xs)
                        ) {
                            when (retainedPerfDropdown) {
                                PerformanceDropdownId.PERF_MODE -> {
                                    GlassDropdownSectionHeader(stringResource(R.string.profile_perf_mode_label))
                                    listOf(
                                        1 to stringResource(R.string.perf_standard),
                                        2 to stringResource(R.string.perf_performance),
                                        3 to stringResource(R.string.perf_battery)
                                    ).forEach { (mode, label) ->
                                        GlassDropdownItem(
                                            title = label,
                                            selected = activeProfile.gameMode == mode,
                                            onClick = {
                                                pendingPerfAction = {
                                                    onUpdateProfile(activeProfile.copy(gameMode = mode))
                                                }
                                                activePerfDropdown = null
                                            }
                                        )
                                    }
                                }

                                PerformanceDropdownId.REFRESH_RATE -> {
                                    GlassDropdownSectionHeader(stringResource(R.string.profile_refresh_rate_label))
                                    listOf(
                                        0 to "Auto Refresh Rate",
                                        60 to "60 Hz",
                                        90 to "90 Hz",
                                        120 to "120 Hz"
                                    ).forEach { (hz, label) ->
                                        GlassDropdownItem(
                                            title = label,
                                            selected = activeProfile.refreshRateLockHz == hz,
                                            onClick = {
                                                pendingPerfAction = {
                                                    onUpdateProfile(
                                                        activeProfile.copy(
                                                            refreshRateLockHz = hz
                                                        )
                                                    )
                                                }
                                                activePerfDropdown = null
                                            }
                                        )
                                    }
                                }

                                PerformanceDropdownId.FPS_CAP -> {
                                    GlassDropdownSectionHeader(stringResource(R.string.profile_fps_cap_label))
                                    listOf(
                                        0 to "Uncapped (Max)",
                                        60 to "60 FPS",
                                        90 to "90 FPS",
                                        120 to "120 FPS"
                                    ).forEach { (fps, label) ->
                                        GlassDropdownItem(
                                            title = label,
                                            selected = activeProfile.fpsCap == fps,
                                            onClick = {
                                                pendingPerfAction = {
                                                    onUpdateProfile(activeProfile.copy(fpsCap = fps))
                                                }
                                                activePerfDropdown = null
                                            }
                                        )
                                    }
                                }

                                PerformanceDropdownId.DISPLAY_PROFILE -> {
                                    GlassDropdownSectionHeader("Resolution & Density (wm)")
                                    listOf(
                                        "OFF" to stringResource(R.string.profile_res_off),
                                        "1440x3200@280" to stringResource(R.string.profile_res_1440),
                                        "1080x2400@320" to stringResource(R.string.profile_res_1080),
                                        "900x2000@260" to stringResource(R.string.profile_res_900),
                                        "720x1600@240" to stringResource(R.string.profile_res_720)
                                    ).forEach { (preset, label) ->
                                        GlassDropdownItem(
                                            title = label,
                                            selected = activeProfile.resolutionPreset == preset,
                                            onClick = {
                                                pendingPerfAction = {
                                                    onUpdateProfile(
                                                        activeProfile.copy(
                                                            resolutionPreset = preset
                                                        )
                                                    )
                                                }
                                                activePerfDropdown = null
                                            }
                                        )
                                    }
                                    GlassInsetDivider()
                                    GlassDropdownSectionHeader("Game Overlay Downscale")
                                    listOf(
                                        1.0f to "100% (Native)",
                                        0.85f to "85% Downscale",
                                        0.75f to "75% Downscale",
                                        0.60f to "60% Downscale"
                                    ).forEach { (factor, label) ->
                                        GlassDropdownItem(
                                            title = label,
                                            selected = activeProfile.downscaleFactor == factor,
                                            onClick = {
                                                pendingPerfAction = {
                                                    onUpdateProfile(
                                                        activeProfile.copy(
                                                            downscaleFactor = factor
                                                        )
                                                    )
                                                }
                                                activePerfDropdown = null
                                            }
                                        )
                                    }
                                }

                                PerformanceDropdownId.GAME_MODE -> {
                                    GlassDropdownSectionHeader("Android Game Mode")
                                    listOf(
                                        true to "Use Global Defaults",
                                        false to "Custom Per-Game Override"
                                    ).forEach { (useGlobal, label) ->
                                        GlassDropdownItem(
                                            title = label,
                                            selected = activeProfile.useGlobalDefaults == useGlobal,
                                            onClick = {
                                                pendingPerfAction = {
                                                    onUpdateProfile(activeProfile.copy(useGlobalDefaults = useGlobal))
                                                }
                                                activePerfDropdown = null
                                            }
                                        )
                                    }
                                }

                                null -> {}
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Slim Vertical Rail (Addendum 6.3a):
 * - Tabs: Performance, Tools, Me (icon above label; selected tab uses accent, others secondary text).
 * - Divider, then pinned apps for floating windows (app icons; tap launches freeform, long-press opens new window).
 * - Plus (+) button at the bottom after all apps in the floating window launch apps list to add or remove apps.
 * - Scrolls vertically if it overflows.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SidebarVerticalRail(
    selectedTab: SidebarAssistantTab,
    isManageAppsMode: Boolean,
    onSelectTab: (SidebarAssistantTab) -> Unit,
    pinnedApps: List<GameEntity>,
    helperFallbackApps: List<InstalledAppCandidate>,
    onTapPinnedApp: (String, String) -> Unit,
    onLongPressPinnedApp: (String, String) -> Unit,
    onRemovePinnedApp: (String, String) -> Unit,
    onOpenManageApps: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    GlassPanel(
        modifier = Modifier
            .width(dimens.sidebarRailWidth)
            .fillMaxHeight()
            .testTag("sidebar_vertical_rail"),
        shape = ArenaTheme.shapes.sheetShape,
        softShadowElevation = 14.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = dimens.sm, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(dimens.xs)
        ) {
            if (!isManageAppsMode) {
                RailTabItem(
                    icon = Icons.Default.Speed,
                    label = "Perf",
                    selected = selectedTab == SidebarAssistantTab.PERFORMANCE,
                    onClick = { onSelectTab(SidebarAssistantTab.PERFORMANCE) }
                )
                RailTabItem(
                    icon = Icons.Default.Build,
                    label = "Tools",
                    selected = selectedTab == SidebarAssistantTab.TOOLS,
                    onClick = { onSelectTab(SidebarAssistantTab.TOOLS) }
                )
                RailTabItem(
                    icon = Icons.Default.Person,
                    label = "Me",
                    selected = selectedTab == SidebarAssistantTab.ME,
                    onClick = { onSelectTab(SidebarAssistantTab.ME) }
                )

                GlassDivider(modifier = Modifier.padding(vertical = 4.dp))
            }

            val railWindowApps = if (pinnedApps.isNotEmpty()) {
                pinnedApps.map { it.packageName to it.title }
            } else {
                helperFallbackApps.map { it.packageName to it.title }
            }

            railWindowApps.forEach { (pkg, title) ->
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("sidebar_rail_app_$pkg"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(ArenaTheme.shapes.pillShape)
                            .background(colors.surface)
                            .combinedClickable(
                                onClick = { onTapPinnedApp(pkg, title) },
                                onLongClick = { onLongPressPinnedApp(pkg, title) }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        AppIconAvatar(
                            packageName = pkg,
                            contentDescription = title,
                            size = 34.dp
                        )
                    }

                    // In Manage apps mode, show red minus (-) badge on top-right of each rail app icon
                    if (isManageAppsMode) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(18.dp)
                                .clip(ArenaTheme.shapes.pillShape)
                                .background(colors.danger)
                                .clickable { onRemovePinnedApp(pkg, title) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Remove,
                                contentDescription = "Remove $title",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }
            }

            // Plus (+) button after (at the bottom of) all apps in the floating window launch apps list
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(ArenaTheme.shapes.pillShape)
                    .background(if (isManageAppsMode) colors.accent else colors.surfaceElevated)
                    .clickable(onClick = onOpenManageApps)
                    .testTag("sidebar_rail_manage_apps_plus_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isManageAppsMode) Icons.Default.Close else Icons.Default.Add,
                    contentDescription = "Manage floating window apps",
                    tint = if (isManageAppsMode) colors.onAccent else colors.textPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

/**
 * In-Sidebar "Manage apps" panel opened by tapping the plus (+) button at the bottom of the
 * floating window apps list in the sidebar.
 * Allows adding (+) or removing (-) apps from the floating window launch apps list, grouped A–Z.
 */
@Composable
private fun SidebarManageFloatingAppsPanel(
    pinnedApps: List<GameEntity>,
    allInstalledApps: List<InstalledAppCandidate>,
    onToggleAppPinned: (String, String, Boolean) -> Unit,
    onDone: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val pinnedPackageSet = remember(pinnedApps) { pinnedApps.map { it.packageName }.toSet() }

    // Group all installed apps alphabetically by first letter (A..Z, #)
    val groupedApps = remember(allInstalledApps) {
        allInstalledApps
            .sortedBy { it.title.lowercase() }
            .groupBy { candidate ->
                val ch = candidate.title.trim().firstOrNull()?.uppercaseChar() ?: '#'
                if (ch in 'A'..'Z') ch.toString() else "#"
            }
            .toSortedMap()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(dimens.md)
            .testTag("sidebar_manage_floating_apps_panel"),
        verticalArrangement = Arrangement.spacedBy(dimens.sm)
    ) {
        // Header: Back arrow + "Manage apps" + "Done" pill button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimens.xs)
            ) {
                IconButton(
                    onClick = onDone,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = "Manage apps",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary
                )
            }

            Button(
                onClick = onDone,
                shape = ArenaTheme.shapes.pillShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = colors.onAccent
                ),
                contentPadding = PaddingValues(horizontal = dimens.md, vertical = 4.dp),
                modifier = Modifier
                    .height(34.dp)
                    .testTag("sidebar_manage_apps_done_btn")
            ) {
                Text(
                    text = "Done",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Text(
            text = "You can add between 1 and 20 apps. Tap an app to add or remove it from the floating window list.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )

        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(dimens.xs),
            verticalArrangement = Arrangement.spacedBy(dimens.sm)
        ) {
            groupedApps.forEach { (letter, appsInGroup) ->
                item(
                    key = "header_$letter",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    Text(
                        text = letter,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                        modifier = Modifier.padding(top = 4.dp, start = 2.dp)
                    )
                }

                items(appsInGroup, key = { it.packageName }) { app ->
                    val isPinned = app.packageName in pinnedPackageSet
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ArenaTheme.shapes.buttonShape)
                            .clickable {
                                onToggleAppPinned(app.packageName, app.title, !isPinned)
                            }
                            .padding(vertical = 4.dp, horizontal = 2.dp)
                            .testTag("manage_floating_app_item_${app.packageName}"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            AppIconAvatar(
                                packageName = app.packageName,
                                contentDescription = app.title,
                                size = 40.dp
                            )

                            // Plus (+) badge if not in list, or Minus (-) badge if already added
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(18.dp)
                                    .clip(ArenaTheme.shapes.pillShape)
                                    .background(if (isPinned) colors.danger else colors.accent),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPinned) Icons.Default.Remove else Icons.Default.Add,
                                    contentDescription = if (isPinned) "Remove ${app.title}" else "Add ${app.title}",
                                    tint = if (isPinned) colors.textPrimary else colors.onAccent,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = app.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RailTabItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = ArenaTheme.colors
    val tint = if (selected) colors.accent else colors.textSecondary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(ArenaTheme.shapes.buttonShape)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AssistantTopStatColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val colors = ArenaTheme.colors
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            maxLines = 1
        )
    }
}

/**
 * Full-width brightness slider with a lock icon on the thumb (brightness lock) (Addendum 6.3b).
 */
@Composable
private fun BrightnessSliderWithLockThumb(
    brightness0to255: Float,
    brightnessLocked: Boolean,
    onBrightnessChange: (Float) -> Unit,
    onToggleBrightnessLock: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ArenaTheme.shapes.buttonShape)
            .background(colors.surface)
            .padding(horizontal = dimens.sm, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimens.sm)
    ) {
        Slider(
            value = brightness0to255.coerceIn(10f, 255f),
            onValueChange = onBrightnessChange,
            valueRange = 10f..255f,
            modifier = Modifier
                .weight(1f)
                .height(32.dp)
        )

        // Thumb / Lock Pill
        Row(
            modifier = Modifier
                .height(34.dp)
                .clip(ArenaTheme.shapes.pillShape)
                .background(if (brightnessLocked) colors.accent else colors.surfaceElevated)
                .clickable(onClick = onToggleBrightnessLock)
                .padding(horizontal = dimens.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (brightnessLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                contentDescription = "Brightness lock",
                tint = if (brightnessLocked) colors.onAccent else colors.textPrimary,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = "${((brightness0to255 / 255f) * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = if (brightnessLocked) colors.onAccent else colors.textPrimary
            )
        }
    }
}

@Composable
private fun SidebarPerformanceTabContent(
    activeProfile: ProfileEntity,
    capabilities: Map<FeatureKey, FeatureCapability>,
    activeDropdown: PerformanceDropdownId?,
    retainedDropdown: PerformanceDropdownId?,
    onOpenDropdown: (PerformanceDropdownId, Int, Int, Int, Int) -> Unit,
    onToggleAllowFloatingWindows: (Boolean) -> Unit,
    onShowUnavailableReason: (String) -> Unit
) {
    val dimens = ArenaTheme.dimens
    val modeLabel = when (activeProfile.gameMode) {
        2 -> stringResource(R.string.perf_performance)
        3 -> stringResource(R.string.perf_battery)
        else -> stringResource(R.string.perf_standard)
    }
    val hzLabel = if (activeProfile.refreshRateLockHz == 0) "Auto" else "${activeProfile.refreshRateLockHz} Hz"
    val fpsLabel = if (activeProfile.fpsCap == 0) "Uncapped" else "${activeProfile.fpsCap} FPS"
    val resLabel = if (activeProfile.resolutionPreset == "OFF") {
        "Native (${(activeProfile.downscaleFactor * 100).roundToInt()}%)"
    } else {
        "${activeProfile.resolutionPreset.substringBefore("@")}p"
    }
    val gmSourceLabel = if (activeProfile.useGlobalDefaults) "Global" else "Custom"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val gmCap = capabilities[FeatureKey.ANDROID_GAME_MODE]
        SidebarMorphChoiceRow(
            title = "Performance mode",
            valueText = modeLabel,
            available = gmCap?.available != false,
            unavailableReason = gmCap?.reason ?: "",
            isMorphingOpen = activeDropdown == PerformanceDropdownId.PERF_MODE ||
                retainedDropdown == PerformanceDropdownId.PERF_MODE,
            onTriggerTap = { l, t, w, h -> onOpenDropdown(PerformanceDropdownId.PERF_MODE, l, t, w, h) },
            onUnavailableTap = onShowUnavailableReason
        )

        val rrCap = capabilities[FeatureKey.REFRESH_RATE_LOCK]
        SidebarMorphChoiceRow(
            title = "Refresh rate",
            valueText = hzLabel,
            available = rrCap?.available != false,
            unavailableReason = rrCap?.reason ?: "",
            isMorphingOpen = activeDropdown == PerformanceDropdownId.REFRESH_RATE ||
                retainedDropdown == PerformanceDropdownId.REFRESH_RATE,
            onTriggerTap = { l, t, w, h -> onOpenDropdown(PerformanceDropdownId.REFRESH_RATE, l, t, w, h) },
            onUnavailableTap = onShowUnavailableReason
        )

        val fpsCap = capabilities[FeatureKey.FPS_CAP_THROTTLING]
        SidebarMorphChoiceRow(
            title = "FPS cap",
            valueText = fpsLabel,
            available = fpsCap?.available != false,
            unavailableReason = fpsCap?.reason ?: "",
            isMorphingOpen = activeDropdown == PerformanceDropdownId.FPS_CAP ||
                retainedDropdown == PerformanceDropdownId.FPS_CAP,
            onTriggerTap = { l, t, w, h -> onOpenDropdown(PerformanceDropdownId.FPS_CAP, l, t, w, h) },
            onUnavailableTap = onShowUnavailableReason
        )

        val wmCap = capabilities[FeatureKey.WM_RESOLUTION_DENSITY]
        SidebarMorphChoiceRow(
            title = "Display profile",
            valueText = resLabel,
            available = wmCap?.available != false,
            unavailableReason = wmCap?.reason ?: "",
            isMorphingOpen = activeDropdown == PerformanceDropdownId.DISPLAY_PROFILE ||
                retainedDropdown == PerformanceDropdownId.DISPLAY_PROFILE,
            onTriggerTap = { l, t, w, h -> onOpenDropdown(PerformanceDropdownId.DISPLAY_PROFILE, l, t, w, h) },
            onUnavailableTap = onShowUnavailableReason
        )

        SidebarMorphChoiceRow(
            title = "Game Mode",
            valueText = gmSourceLabel,
            available = true,
            unavailableReason = "",
            isMorphingOpen = activeDropdown == PerformanceDropdownId.GAME_MODE ||
                retainedDropdown == PerformanceDropdownId.GAME_MODE,
            onTriggerTap = { l, t, w, h -> onOpenDropdown(PerformanceDropdownId.GAME_MODE, l, t, w, h) },
            onUnavailableTap = onShowUnavailableReason
        )

        GlassInsetDivider()

        GlassDropdownToggleItem(
            title = "Allow floating windows",
            subtitle = "Disable if this game pauses when losing focus",
            checked = activeProfile.allowFloatingWindows,
            onCheckedChange = onToggleAllowFloatingWindows
        )
    }
}

@Composable
private fun SidebarMorphChoiceRow(
    title: String,
    valueText: String,
    available: Boolean,
    unavailableReason: String,
    isMorphingOpen: Boolean,
    onTriggerTap: (Int, Int, Int, Int) -> Unit,
    onUnavailableTap: (String) -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    var pillLeftPx by remember { mutableIntStateOf(60) }
    var pillTopPx by remember { mutableIntStateOf(120) }
    var pillWidthPx by remember { mutableIntStateOf(0) }
    var pillHeightPx by remember { mutableIntStateOf(0) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(ArenaTheme.shapes.buttonShape)
            .background(colors.surface)
            .alpha(if (available) 1f else 0.48f)
            .clickable {
                if (available) {
                    onTriggerTap(pillLeftPx, pillTopPx, pillWidthPx, pillHeightPx)
                } else {
                    onUnavailableTap(unavailableReason.ifBlank { "Unavailable on this device" })
                }
            }
            .padding(horizontal = dimens.sm, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textPrimary
        )

        Row(
            modifier = Modifier
                .alpha(if (isMorphingOpen) 0f else 1f)
                .clip(ArenaTheme.shapes.pillShape)
                .background(colors.surfaceElevated)
                .onGloballyPositioned { coords ->
                    val pos = coords.positionInRoot()
                    pillLeftPx = pos.x.roundToInt()
                    pillTopPx = pos.y.roundToInt()
                    pillWidthPx = coords.size.width
                    pillHeightPx = coords.size.height
                }
                .padding(horizontal = dimens.sm, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textPrimary,
                maxLines = 1
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private fun buildAssistantToolTiles(
    activeGame: GameEntity?,
    activeProfile: ProfileEntity,
    capabilities: Map<FeatureKey, FeatureCapability>,
    isRecording: Boolean,
    hudVisible: Boolean,
    notesVisible: Boolean,
    stopwatchVisible: Boolean,
    onAddCurrentAppToLibrary: () -> Unit,
    onProbeNetworkAndToggleLowLatency: () -> Unit,
    onUpdateProfile: (ProfileEntity) -> Unit,
    onToggleHud: () -> Unit,
    onFreeMemory: () -> Unit,
    onTakeScreenshot: () -> Unit,
    onToggleRecord: () -> Unit,
    onOpenWindowsTray: () -> Unit,
    onToggleNotes: () -> Unit,
    onToggleStopwatch: () -> Unit
): List<AssistantToolTileDef> {
    val dndCap = capabilities[FeatureKey.DND_SUPPRESSION]
    val captureCap = capabilities[FeatureKey.SHELL_CAPTURE]
    val rotCap = capabilities[FeatureKey.ROTATION_BRIGHTNESS_LOCK]
    val winCap = capabilities[FeatureKey.FREEFORM_WINDOWS]
    val inLibrary = activeGame != null && !activeGame.isHidden

    return listOf(
        AssistantToolTileDef(
            id = "add_to_arena",
            label = if (inLibrary) "In Library" else "Add to AnyArena",
            icon = Icons.Default.AddCircleOutline,
            isToggle = true,
            isOn = inLibrary,
            onClick = onAddCurrentAppToLibrary
        ),
        AssistantToolTileDef(
            id = "network",
            label = "Network",
            icon = Icons.Default.NetworkCheck,
            isToggle = true,
            isOn = activeProfile.wifiLowLatencyLock,
            onClick = onProbeNetworkAndToggleLowLatency
        ),
        AssistantToolTileDef(
            id = "notifications",
            label = "Notifications",
            icon = Icons.Default.DoNotDisturbOn,
            isToggle = true,
            isOn = activeProfile.dndEnabled || activeProfile.suppressHeadsUp,
            available = dndCap?.available != false,
            unavailableReason = dndCap?.reason ?: "Requires DND access or Shizuku",
            onClick = {
                val next = !(activeProfile.dndEnabled || activeProfile.suppressHeadsUp)
                onUpdateProfile(
                    activeProfile.copy(
                        dndEnabled = next,
                        suppressHeadsUp = next
                    )
                )
            }
        ),
        AssistantToolTileDef(
            id = "system_status",
            label = "System status",
            icon = Icons.Default.Speed,
            isToggle = true,
            isOn = hudVisible,
            onClick = onToggleHud
        ),
        AssistantToolTileDef(
            id = "free_memory",
            label = "Free memory",
            icon = Icons.Default.Memory,
            isToggle = false,
            onClick = onFreeMemory
        ),
        AssistantToolTileDef(
            id = "screenshot",
            label = "Screenshot",
            icon = Icons.Default.CameraAlt,
            isToggle = false,
            available = captureCap?.available != false,
            unavailableReason = captureCap?.reason ?: "Requires Shizuku for shell screencap",
            onClick = onTakeScreenshot
        ),
        AssistantToolTileDef(
            id = "screen_recording",
            label = "Screen record",
            icon = Icons.Default.Videocam,
            isToggle = true,
            isOn = isRecording,
            available = captureCap?.available != false,
            unavailableReason = captureCap?.reason ?: "Requires Shizuku for shell screenrecord",
            onClick = onToggleRecord
        ),
        AssistantToolTileDef(
            id = "touch_guard",
            label = "Touch guard",
            icon = Icons.Default.PanTool,
            isToggle = true,
            isOn = activeProfile.touchGuardEdges,
            onClick = {
                onUpdateProfile(
                    activeProfile.copy(
                        touchGuardEdges = !activeProfile.touchGuardEdges
                    )
                )
            }
        ),
        AssistantToolTileDef(
            id = "windows",
            label = "Windows",
            icon = Icons.Default.Window,
            isToggle = false,
            available = winCap?.available != false || activeProfile.allowFloatingWindows,
            unavailableReason = winCap?.reason ?: "Enable Freeform support in Developer Options",
            onClick = onOpenWindowsTray
        ),
        AssistantToolTileDef(
            id = "notes",
            label = "Notes",
            icon = Icons.Default.EditNote,
            isToggle = true,
            isOn = notesVisible,
            onClick = onToggleNotes
        ),
        AssistantToolTileDef(
            id = "stopwatch",
            label = "Stopwatch",
            icon = Icons.Default.Timer,
            isToggle = true,
            isOn = stopwatchVisible,
            onClick = onToggleStopwatch
        ),
        AssistantToolTileDef(
            id = "center_overlay",
            label = "Center overlay",
            icon = Icons.Default.CenterFocusStrong,
            isToggle = true,
            isOn = activeProfile.centerOverlayEnabled,
            onClick = {
                onUpdateProfile(
                    activeProfile.copy(
                        centerOverlayEnabled = !activeProfile.centerOverlayEnabled
                    )
                )
            }
        ),
        AssistantToolTileDef(
            id = "rotation_lock",
            label = "Rotation lock",
            icon = Icons.Default.ScreenLockLandscape,
            isToggle = true,
            isOn = activeProfile.rotationLockLandscape,
            available = rotCap?.available != false,
            unavailableReason = rotCap?.reason ?: "Requires Modify System Settings",
            onClick = {
                onUpdateProfile(
                    activeProfile.copy(
                        rotationLockLandscape = !activeProfile.rotationLockLandscape
                    )
                )
            }
        )
    )
}

/**
 * 3-Column Equal-Size Tool Tile (Addendum 6.3b & 6.4):
 * - Icon above label, equal sizes, touch target >= 48 dp.
 * - Toggle tiles show an ON state as a lighter filled surface (`colors.surfaceElevated`).
 * - Unavailable tiles are greyed and show a one-line reason on tap.
 */
@Composable
internal fun AssistantGridTile(
    tile: AssistantToolTileDef,
    onUnavailableTap: (String) -> Unit
) {
    val colors = ArenaTheme.colors
    val isActiveSurface = tile.isToggle && tile.isOn && tile.available
    val bgColor = if (isActiveSurface) colors.surfaceElevated else colors.surface
    val iconTint = when {
        !tile.available -> colors.textSecondary
        isActiveSurface -> colors.accent
        else -> colors.textPrimary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(ArenaTheme.shapes.buttonShape)
            .background(bgColor)
            .alpha(if (tile.available) 1f else 0.45f)
            .clickable {
                if (tile.available) {
                    tile.onClick()
                } else {
                    onUnavailableTap(tile.unavailableReason.ifBlank { "${tile.label} unavailable on this device" })
                }
            }
            .padding(horizontal = 6.dp, vertical = 8.dp)
            .testTag("sidebar_tool_tile_${tile.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = tile.icon,
            contentDescription = tile.label,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = tile.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (isActiveSurface) colors.textPrimary else colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * In-Sidebar Searchable Windows Launcher Tray (Addendum 7.6):
 * Searchable start menu of all non-game helper apps plus pinned apps.
 * Normal tap closes panel, waits 180 ms, and launches/focuses freeform window.
 * Long-press opens another window of the same app.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SidebarWindowsLauncherTray(
    recentPackages: List<String>,
    pinnedApps: List<GameEntity>,
    allHelperApps: List<InstalledAppCandidate>,
    floatingWindowMode: FloatingWindowMode,
    onSwitchFloatingWindowMode: (FloatingWindowMode) -> Unit,
    onBackToTools: () -> Unit,
    onOpenManageApps: () -> Unit = {},
    onLaunchApp: (String, String, Boolean) -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    // Only the 4 most recent floating apps (topped up with pinned apps), not the whole app list.
    val filteredApps = remember(recentPackages, pinnedApps, allHelperApps) {
        val byPackage = allHelperApps.associateBy { it.packageName }
        val fromRecent = recentPackages.mapNotNull { byPackage[it] }
        val fromPinned = pinnedApps.mapNotNull { byPackage[it.packageName] }
        (fromRecent + fromPinned).distinctBy { it.packageName }.take(4)
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(dimens.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Floating Windows",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary
            )
            OutlinedButton(
                onClick = onBackToTools,
                shape = ArenaTheme.shapes.buttonShape,
                contentPadding = PaddingValues(horizontal = dimens.sm, vertical = 2.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Text("Back", style = MaterialTheme.typography.labelSmall)
            }
        }

        // Quick 2-pill selector for Taskbar Style vs Virtual Display mode
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ArenaTheme.shapes.buttonShape)
                .background(colors.surface)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val isTaskbar = floatingWindowMode == FloatingWindowMode.TASKBAR_FREEFORM
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(28.dp)
                    .clip(ArenaTheme.shapes.buttonShape)
                    .background(if (isTaskbar) colors.accent else colors.surface)
                    .clickable { onSwitchFloatingWindowMode(FloatingWindowMode.TASKBAR_FREEFORM) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Taskbar Style",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isTaskbar) colors.onAccent else colors.textSecondary,
                    maxLines = 1
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(28.dp)
                    .clip(ArenaTheme.shapes.buttonShape)
                    .background(if (!isTaskbar) colors.accent else colors.surface)
                    .clickable { onSwitchFloatingWindowMode(FloatingWindowMode.VIRTUAL_DISPLAY) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Virtual Display",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (!isTaskbar) colors.onAccent else colors.textSecondary,
                    maxLines = 1
                )
            }
        }

        Text(
            text = "Tap to open floating window • Long-press for new window",
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(dimens.xs),
            verticalArrangement = Arrangement.spacedBy(dimens.xs)
        ) {
            items(filteredApps, key = { it.packageName }) { app ->
                val isPinned = pinnedApps.any { it.packageName == app.packageName }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(70.dp)
                        .clip(ArenaTheme.shapes.buttonShape)
                        .background(if (isPinned) colors.surfaceElevated else colors.surface)
                        .combinedClickable(
                            onClick = { onLaunchApp(app.packageName, app.title, false) },
                            onLongClick = { onLaunchApp(app.packageName, app.title, true) }
                        )
                        .padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    AppIconAvatar(
                        packageName = app.packageName,
                        contentDescription = app.title,
                        size = 28.dp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = app.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Plus (+) button after all apps in the floating window launch apps list
            item(key = "manage_floating_apps_plus_tile") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(70.dp)
                        .clip(ArenaTheme.shapes.buttonShape)
                        .background(colors.surfaceElevated)
                        .clickable(onClick = onOpenManageApps)
                        .padding(6.dp)
                        .testTag("windows_tray_manage_apps_plus_btn"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(ArenaTheme.shapes.pillShape)
                            .background(colors.accent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Manage floating window apps",
                            tint = colors.onAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Manage apps",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Me Tab Content (Addendum 6.4):
 * Today and 7-day playtime, live session timer, quick link to this game's profile,
 * open AnyArena, and Restore display now.
 */
@Composable
private fun SidebarMeTabContent(
    activeGame: GameEntity?,
    todayPlaytimeMinutes: Int,
    sevenDayPlaytimeMinutes: Int,
    elapsedSessionSeconds: Long,
    onOpenGameProfile: () -> Unit,
    onOpenAnyArena: () -> Unit,
    onRestoreDisplayNow: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    val hrs = elapsedSessionSeconds / 3600
    val mins = (elapsedSessionSeconds % 3600) / 60
    val secs = elapsedSessionSeconds % 60
    val sessionTimerText = String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(dimens.sm)
    ) {
        // Active game header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ArenaTheme.shapes.buttonShape)
                .background(colors.surface)
                .padding(dimens.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimens.sm)
        ) {
            if (activeGame != null) {
                AppIconAvatar(
                    packageName = activeGame.packageName,
                    contentDescription = activeGame.title,
                    size = 36.dp
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = activeGame?.title ?: "Active Session",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Session timer: $sessionTimerText",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.accent
                )
            }
        }

        // Playtime stats row: Today & 7-Day
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(dimens.xs)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(ArenaTheme.shapes.buttonShape)
                    .background(colors.surface)
                    .padding(dimens.sm)
            ) {
                Text("Today's playtime", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                Text("${todayPlaytimeMinutes}m", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(ArenaTheme.shapes.buttonShape)
                    .background(colors.surface)
                    .padding(dimens.sm)
            ) {
                Text("7-day playtime", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                Text("${sevenDayPlaytimeMinutes}m", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
            }
        }

        // Quick actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(ArenaTheme.shapes.buttonShape)
                .background(colors.surface)
                .clickable(onClick = onOpenGameProfile)
                .padding(horizontal = dimens.sm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimens.sm)
            ) {
                Icon(Icons.Default.Tune, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
                Text("This game's profile", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(ArenaTheme.shapes.buttonShape)
                .background(colors.surface)
                .clickable(onClick = onOpenAnyArena)
                .padding(horizontal = dimens.sm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimens.sm)
            ) {
                Icon(Icons.Default.OpenInNew, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
                Text("Open AnyArena", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary)
        }

        Button(
            onClick = onRestoreDisplayNow,
            shape = ArenaTheme.shapes.buttonShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.surfaceElevated,
                contentColor = colors.textPrimary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Restore display now")
        }
    }
}

/**
 * Static Layout Illustration for Settings > Sidebar (Addendum 6.1):
 * Shows a small non-interactive schematic of the docked handle, outer rail, and Game Assistant panel.
 * Never a live sidebar.
 */
@Composable
fun SidebarStaticLayoutIllustration(
    rightSide: Boolean,
    handleYFraction: Float,
    handleOpacity: Float,
    modifier: Modifier = Modifier
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(118.dp)
            .clip(ArenaTheme.shapes.cardShape)
            .background(colors.background)
            .padding(dimens.sm)
            .testTag("sidebar_static_illustration")
    ) {
        // Simulated landscape display frame
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(ArenaTheme.shapes.buttonShape)
                .background(colors.surface)
                .padding(dimens.xs)
        ) {
            // Static handle preview at proportional Y
            Box(
                modifier = Modifier
                    .align(if (rightSide) Alignment.TopEnd else Alignment.TopStart)
                    .padding(top = (handleYFraction.coerceIn(0.1f, 0.75f) * 64f).dp)
                    .width(4.dp)
                    .height(26.dp)
                    .alpha(handleOpacity)
                    .clip(ArenaTheme.shapes.pillShape)
                    .background(colors.textPrimary)
            )

            // Static Game Assistant panel + rail schematic
            Row(
                modifier = Modifier
                    .align(if (rightSide) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(horizontal = 10.dp)
                    .fillMaxHeight(0.88f),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val railSchematic: @Composable () -> Unit = {
                    Column(
                        modifier = Modifier
                            .width(22.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.surfaceElevated)
                            .padding(3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Box(modifier = Modifier.size(6.dp).clip(ArenaTheme.shapes.pillShape).background(colors.accent))
                        Box(modifier = Modifier.size(6.dp).clip(ArenaTheme.shapes.pillShape).background(colors.textSecondary))
                        Box(modifier = Modifier.size(6.dp).clip(ArenaTheme.shapes.pillShape).background(colors.textSecondary))
                    }
                }
                val panelSchematic: @Composable () -> Unit = {
                    Column(
                        modifier = Modifier
                            .width(96.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.surfaceElevated)
                            .padding(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("ms", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            Text("fps", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                            Text("°C", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(ArenaTheme.shapes.pillShape)
                                .background(colors.accent)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            repeat(3) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(18.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(colors.surface)
                                )
                            }
                        }
                    }
                }

                if (rightSide) {
                    panelSchematic()
                    railSchematic()
                } else {
                    railSchematic()
                    panelSchematic()
                }
            }

            Text(
                text = if (rightSide) "Docked Right • In-Game Overlay Only" else "Docked Left • In-Game Overlay Only",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                modifier = Modifier
                    .align(if (rightSide) Alignment.BottomStart else Alignment.BottomEnd)
                    .padding(4.dp)
            )
        }
    }
}

/**
 * Layer hosted inside `InGameOverlayWindowController`'s auxiliary `TYPE_APPLICATION_OVERLAY` window
 * for Notes and Stopwatch while in-game.
 */
@Composable
fun InGameAuxiliaryOverlaysLayer(
    notesVisible: Boolean,
    noteText: String,
    onNoteTextChange: (String) -> Unit,
    onCloseNotes: () -> Unit,
    stopwatchVisible: Boolean,
    stopwatchSeconds: Long,
    stopwatchRunning: Boolean,
    onToggleStopwatch: () -> Unit,
    onResetStopwatch: () -> Unit,
    onCloseStopwatch: () -> Unit,
    onDragAuxBy: (Float, Float) -> Unit = { _, _ -> }
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        FloatingNotesAndStopwatchOverlays(
            showNotes = notesVisible,
            noteText = noteText,
            onNoteTextChange = onNoteTextChange,
            onCloseNotes = onCloseNotes,
            showStopwatch = stopwatchVisible,
            elapsedSeconds = stopwatchSeconds,
            isRunning = stopwatchRunning,
            onToggleStartPause = onToggleStopwatch,
            onResetStopwatch = onResetStopwatch,
            onCloseStopwatch = onCloseStopwatch,
            onDragBy = onDragAuxBy
        )
    }
}

/**
 * Draggable Live HUD Overlay (Part 1.8 & Addendum 5B):
 * Flat neutral surface with tabular figures ("tnum").
 * Shown strictly in-game via TYPE_APPLICATION_OVERLAY when enabled (off by default).
 */
@Composable
fun DraggableLiveHudOverlay(
    metrics: LiveHardwareMetrics,
    compactLine: Boolean,
    opacity: Float,
    centerAligned: Boolean = false,
    useWindowPosition: Boolean = false,
    onDragHudBy: (Float, Float) -> Unit = { _, _ -> },
    onSwitchLayout: () -> Unit,
    onClose: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    var offsetX by remember(centerAligned) { mutableFloatStateOf(if (centerAligned) 320f else 24f) }
    var offsetY by remember(centerAligned) { mutableFloatStateOf(if (centerAligned) 16f else 70f) }

    val baseMod = if (useWindowPosition) {
        Modifier
    } else {
        Modifier.offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
    }

    FlatSurfaceCard(
        modifier = baseMod
            .alpha(opacity)
            .pointerInput(useWindowPosition) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    if (useWindowPosition) {
                        onDragHudBy(dragAmount.x, dragAmount.y)
                    } else {
                        offsetX = (offsetX + dragAmount.x).coerceIn(0f, 1100f)
                        offsetY = (offsetY + dragAmount.y).coerceIn(0f, 620f)
                    }
                }
            }
            .testTag("live_hud_overlay"),
        shape = ArenaTheme.shapes.cardShape
    ) {
        if (compactLine) {
            Row(
                modifier = Modifier
                    .clickable(onClick = onSwitchLayout)
                    .padding(horizontal = dimens.md, vertical = dimens.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimens.md)
            ) {
                Text(
                    text = "FPS ${metrics.fps ?: "—"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textPrimary
                )
                Text(
                    text = "CPU ${metrics.cpuPercent?.let { "$it%" } ?: "—"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textPrimary
                )
                Text(
                    text = "GPU ${metrics.gpuPercent?.let { "$it%" } ?: "—"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textPrimary
                )
                Text(
                    text = "RAM ${metrics.ramPercent}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textPrimary
                )
                Text(
                    text = metrics.temperatureCelsius?.let { String.format(Locale.US, "%.1f°C", it) } ?: "—",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                Text(
                    text = metrics.latencyMs?.let { "${it}ms" } ?: "—",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Hide stats overlay",
                    tint = colors.textSecondary,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable(onClick = onClose)
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .width(236.dp)
                    .clickable(onClick = onSwitchLayout)
                    .padding(dimens.md),
                verticalArrangement = Arrangement.spacedBy(dimens.xs)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ANYARENA LIVE HUD",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${metrics.fps ?: "—"} FPS",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary
                        )
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Hide stats overlay",
                            tint = colors.textSecondary,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable(onClick = onClose)
                        )
                    }
                }
                GlassDivider()
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("CPU Load", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    Text(metrics.cpuPercent?.let { "$it%" } ?: "—", style = MaterialTheme.typography.labelSmall, color = colors.textPrimary)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("GPU Load", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    Text(metrics.gpuPercent?.let { "$it%" } ?: "—", style = MaterialTheme.typography.labelSmall, color = colors.textPrimary)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("RAM Used", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    Text("${metrics.ramUsedMb} / ${metrics.ramTotalMb} MB", style = MaterialTheme.typography.labelSmall, color = colors.textPrimary)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Thermal / Bat", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    Text(
                        "${metrics.temperatureCelsius?.let { String.format(Locale.US, "%.1f°C", it) } ?: "—"} • ${metrics.batteryTimeLeftText}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textPrimary
                    )
                }
            }
        }
    }
}

/**
 * Per-window overlay host rendered inside its own dedicated `TYPE_APPLICATION_OVERLAY` window
 * positioned directly via `WindowManager.LayoutParams.x` and `y` in real screen pixels.
 *
 * Modes:
 * 1. Minimized (`window.isMinimized == true`):
 *    - Compact `52.dp x 52.dp` Floating App-Icon Bubble that can be dragged anywhere and tapped to restore.
 * 2. Taskbar Style (`FloatingWindowMode.TASKBAR_FREEFORM`):
 *    - Slim, non-blocking `34.dp` Top Control Pill docked ABOVE the native Android Freeform window.
 *    - Never covers or obscures the real freeform app window underneath!
 * 3. Virtual Display (`FloatingWindowMode.VIRTUAL_DISPLAY`):
 *    - Full movable, resizable overlay container hosting a live Android `TextureView` connected
 *      to `DisplayManager.createVirtualDisplay`, with touch forwarding and bottom mini navigation bar.
 */
@Composable
fun FloatingWindowOverlayHost(
    window: FloatingWindowSession,
    onDragWindowBy: (Int, Int) -> Unit,
    onResizeWindowBy: (Int, Int) -> Unit,
    onSnapPreset: (SnapPreset) -> Unit,
    onSwitchMode: (FloatingWindowMode) -> Unit,
    onToggleMinimize: () -> Unit,
    onOpacityChange: (Float) -> Unit,
    onFocusRealApp: () -> Unit,
    onClose: () -> Unit,
    onAttachVirtualDisplaySurface: (Surface, Int, Int) -> Unit,
    onResizeVirtualDisplaySurface: (Int, Int) -> Unit,
    onDetachVirtualDisplaySurface: () -> Unit,
    onForwardVirtualDisplayTouch: (MotionEvent, Float, Float, Long) -> Unit,
    onSendVirtualDisplayKey: (Int) -> Unit,
    onRelaunchVirtualDisplay: () -> Unit
) {
    if (window.isMinimized) {
        MinimizedFloatingAppBubble(
            window = window,
            onDragBy = onDragWindowBy,
            onRestore = onToggleMinimize
        )
        return
    }

    when (window.windowMode) {
        FloatingWindowMode.TASKBAR_FREEFORM -> {
            TaskbarFreeformControlPill(
                window = window,
                onDragBy = onDragWindowBy,
                onSnapPreset = onSnapPreset,
                onSwitchToVirtualDisplay = { onSwitchMode(FloatingWindowMode.VIRTUAL_DISPLAY) },
                onToggleMinimize = onToggleMinimize,
                onOpacityChange = onOpacityChange,
                onFocusRealApp = onFocusRealApp,
                onClose = onClose
            )
        }

        FloatingWindowMode.VIRTUAL_DISPLAY -> {
            VirtualDisplayWindowContainer(
                window = window,
                onDragBy = onDragWindowBy,
                onResizeBy = onResizeWindowBy,
                onSnapPreset = onSnapPreset,
                onSwitchToTaskbarFreeform = { onSwitchMode(FloatingWindowMode.TASKBAR_FREEFORM) },
                onToggleMinimize = onToggleMinimize,
                onOpacityChange = onOpacityChange,
                onClose = onClose,
                onAttachSurface = onAttachVirtualDisplaySurface,
                onResizeSurface = onResizeVirtualDisplaySurface,
                onDetachSurface = onDetachVirtualDisplaySurface,
                onForwardTouch = onForwardVirtualDisplayTouch,
                onSendBackKey = { onSendVirtualDisplayKey(4) },
                onRelaunchVirtualDisplay = onRelaunchVirtualDisplay
            )
        }
    }
}

@Composable
private fun MinimizedFloatingAppBubble(
    window: FloatingWindowSession,
    onDragBy: (Int, Int) -> Unit,
    onRestore: () -> Unit
) {
    val colors = ArenaTheme.colors
    GlassPanel(
        modifier = Modifier
            .size(52.dp)
            .pointerInput(window.id) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDragBy(dragAmount.x.roundToInt(), dragAmount.y.roundToInt())
                }
            }
            .clickable(onClick = onRestore)
            .testTag("floating_window_bubble_${window.packageName}"),
        shape = ArenaTheme.shapes.pillShape,
        softShadowElevation = 10.dp
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            AppIconAvatar(
                packageName = window.packageName,
                contentDescription = window.title,
                size = 32.dp
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .size(10.dp)
                    .clip(ArenaTheme.shapes.pillShape)
                    .background(colors.accent)
            )
        }
    }
}

/**
 * Slim, non-blocking 34.dp Top Control Pill for Taskbar Style (`FloatingWindowMode.TASKBAR_FREEFORM`).
 * Docked cleanly ABOVE the native Android Freeform window so it never covers the app content!
 */
@Composable
private fun TaskbarFreeformControlPill(
    window: FloatingWindowSession,
    onDragBy: (Int, Int) -> Unit,
    onSnapPreset: (SnapPreset) -> Unit,
    onSwitchToVirtualDisplay: () -> Unit,
    onToggleMinimize: () -> Unit,
    onOpacityChange: (Float) -> Unit,
    onFocusRealApp: () -> Unit,
    onClose: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val motion = ArenaTheme.motion
    val density = LocalDensity.current

    var showSnapFlyout by remember { mutableStateOf(false) }
    var keepSnapComposed by remember { mutableStateOf(false) }
    val snapMorphProgress = remember { Animatable(0f) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(showSnapFlyout) {
        if (showSnapFlyout) {
            keepSnapComposed = true
            if (motion.reduceMotion) {
                snapMorphProgress.animateTo(1f, tween(140))
            } else {
                snapMorphProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.75f, stiffness = 400f)
                )
            }
        } else if (keepSnapComposed) {
            if (motion.reduceMotion) {
                snapMorphProgress.animateTo(0f, tween(140))
            } else {
                snapMorphProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 340f)
                )
            }
            keepSnapComposed = false
            pendingAction?.let { act ->
                pendingAction = null
                act()
            }
        }
    }

    val pillWidthDp = with(density) { window.boundsWidth.toDp().coerceIn(220.dp, 440.dp) }

    Column(
        modifier = Modifier
            .width(pillWidthDp)
            .alpha(window.opacity)
            .testTag("taskbar_freeform_pill_${window.packageName}")
    ) {
        GlassPanel(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp),
            shape = ArenaTheme.shapes.pillShape,
            softShadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(window.id) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onDragBy(dragAmount.x.roundToInt(), dragAmount.y.roundToInt())
                        }
                    }
                    .padding(horizontal = dimens.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onFocusRealApp)
                ) {
                    AppIconAvatar(
                        packageName = window.packageName,
                        contentDescription = window.title,
                        size = 18.dp
                    )
                    ArenaChipTag(text = "TASKBAR")
                    Text(
                        text = window.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showSnapFlyout = !showSnapFlyout },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CropFree,
                            contentDescription = "Taskbar Window Sizes & Mode",
                            tint = if (showSnapFlyout) colors.accent else colors.textSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    IconButton(
                        onClick = onFocusRealApp,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInNew,
                            contentDescription = "Bring freeform window to front",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    IconButton(
                        onClick = onToggleMinimize,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Minimize,
                            contentDescription = "Minimize to bubble",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close control bar",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }

        if (keepSnapComposed || snapMorphProgress.value > 0.005f) {
            val p = snapMorphProgress.value
            val clampedP = p.coerceIn(0f, 1.06f)
            val startSize = 28.dp
            val targetW = 248.dp
            val targetH = 290.dp
            val currentW = startSize + (targetW - startSize) * clampedP
            val currentH = startSize + (targetH - startSize) * clampedP
            val currentRadius = (14f + (24f - 14f) * p.coerceIn(0f, 1f)).dp
            val rowsAlpha = ((p - 0.25f) / 0.50f).coerceIn(0f, 1f)

            Spacer(modifier = Modifier.height(4.dp))
            GlassPanel(
                modifier = Modifier
                    .align(Alignment.End)
                    .width(currentW)
                    .heightIn(min = startSize, max = currentH),
                shape = RoundedCornerShape(currentRadius),
                softShadowElevation = 14.dp
            ) {
                if (rowsAlpha > 0.01f) {
                    Column(
                        modifier = Modifier
                            .alpha(rowsAlpha)
                            .verticalScroll(rememberScrollState())
                            .padding(dimens.xs)
                    ) {
                        GlassDropdownSectionHeader("Taskbar Window Size Presets")
                        SnapPreset.entries.forEach { preset ->
                            GlassDropdownItem(
                                title = preset.label,
                                selected = window.preset == preset,
                                onClick = {
                                    pendingAction = { onSnapPreset(preset) }
                                    showSnapFlyout = false
                                }
                            )
                        }
                        GlassInsetDivider()
                        GlassDropdownItem(
                            title = "Switch to Virtual Display Mode",
                            selected = false,
                            onClick = {
                                pendingAction = onSwitchToVirtualDisplay
                                showSnapFlyout = false
                            }
                        )
                        GlassInsetDivider()
                        Column(modifier = Modifier.padding(horizontal = dimens.sm, vertical = 4.dp)) {
                            Text(
                                text = "Bar Opacity ${(window.opacity * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                            Slider(
                                value = window.opacity,
                                onValueChange = onOpacityChange,
                                valueRange = 0.45f..1.0f
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Curved white corner bracket resize handle for Taskbar Freeform & Virtual Display floating windows.
 * Hosted in its own touch-isolated 32.dp x 32.dp `TYPE_APPLICATION_OVERLAY` corner window
 * (for Taskbar Freeform mode) so the entire interior of the app remains touch-passthrough,
 * while dragging either bottom corner resizes the freeform window live.
 */
@Composable
fun TaskbarCornerResizeHandle(
    isRightCorner: Boolean,
    packageName: String,
    onResizeDragBy: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ArenaTheme.colors
    val strokeColor = colors.textPrimary

    Box(
        modifier = modifier
            .size(32.dp)
            .pointerInput(isRightCorner, packageName) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onResizeDragBy(dragAmount.x.roundToInt(), dragAmount.y.roundToInt())
                }
            }
            .testTag(
                if (isRightCorner) {
                    "taskbar_corner_resize_right_$packageName"
                } else {
                    "taskbar_corner_resize_left_$packageName"
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val strokePx = 3.5.dp.toPx()
            val inset = 4.dp.toPx()
            val armLen = 17.dp.toPx()

            val path = Path().apply {
                if (isRightCorner) {
                    // Bottom-right curved corner bracket
                    moveTo(w - inset, h - inset - armLen)
                    lineTo(w - inset, h - inset - 8.dp.toPx())
                    quadraticTo(
                        w - inset,
                        h - inset,
                        w - inset - 8.dp.toPx(),
                        h - inset
                    )
                    lineTo(w - inset - armLen, h - inset)
                } else {
                    // Bottom-left curved corner bracket
                    moveTo(inset, h - inset - armLen)
                    lineTo(inset, h - inset - 8.dp.toPx())
                    quadraticTo(
                        inset,
                        h - inset,
                        inset + 8.dp.toPx(),
                        h - inset
                    )
                    lineTo(inset + armLen, h - inset)
                }
            }

            drawPath(
                path = path,
                color = strokeColor,
                style = Stroke(
                    width = strokePx,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }
    }
}

/**
 * In-Overlay Virtual Display Window Container (`FloatingWindowMode.VIRTUAL_DISPLAY`):
 * Renders a real Android `TextureView` connected to `DisplayManager.createVirtualDisplay`,
 * with top drag titlebar, Taskbar size presets, touch forwarding, corner resize handle,
 * and bottom mini navigation strip (Back, Re-project, Pop-out to Taskbar Freeform).
 */
@Composable
private fun VirtualDisplayWindowContainer(
    window: FloatingWindowSession,
    onDragBy: (Int, Int) -> Unit,
    onResizeBy: (Int, Int) -> Unit,
    onSnapPreset: (SnapPreset) -> Unit,
    onSwitchToTaskbarFreeform: () -> Unit,
    onToggleMinimize: () -> Unit,
    onOpacityChange: (Float) -> Unit,
    onClose: () -> Unit,
    onAttachSurface: (Surface, Int, Int) -> Unit,
    onResizeSurface: (Int, Int) -> Unit,
    onDetachSurface: () -> Unit,
    onForwardTouch: (MotionEvent, Float, Float, Long) -> Unit,
    onSendBackKey: () -> Unit,
    onRelaunchVirtualDisplay: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val motion = ArenaTheme.motion

    var showSnapFlyout by remember { mutableStateOf(false) }
    var keepSnapComposed by remember { mutableStateOf(false) }
    val snapMorphProgress = remember { Animatable(0f) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(showSnapFlyout) {
        if (showSnapFlyout) {
            keepSnapComposed = true
            if (motion.reduceMotion) {
                snapMorphProgress.animateTo(1f, tween(140))
            } else {
                snapMorphProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.75f, stiffness = 400f)
                )
            }
        } else if (keepSnapComposed) {
            if (motion.reduceMotion) {
                snapMorphProgress.animateTo(0f, tween(140))
            } else {
                snapMorphProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 340f)
                )
            }
            keepSnapComposed = false
            pendingAction?.let { act ->
                pendingAction = null
                act()
            }
        }
    }

    GlassPanel(
        modifier = Modifier
            .fillMaxSize()
            .alpha(window.opacity)
            .testTag("virtual_display_window_${window.packageName}"),
        shape = ArenaTheme.shapes.cardShape,
        softShadowElevation = 12.dp
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 1. Top Draggable Titlebar Chrome (36.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .background(colors.surfaceElevated)
                        .pointerInput(window.id) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                onDragBy(dragAmount.x.roundToInt(), dragAmount.y.roundToInt())
                            }
                        }
                        .padding(horizontal = dimens.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        AppIconAvatar(
                            packageName = window.packageName,
                            contentDescription = window.title,
                            size = 18.dp
                        )
                        ArenaChipTag(
                            text = if (window.virtualDisplayId > 0) "VD #${window.virtualDisplayId}" else "VIRTUAL"
                        )
                        Text(
                            text = window.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { showSnapFlyout = !showSnapFlyout },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CropFree,
                                contentDescription = "Window Sizes & Mode",
                                tint = if (showSnapFlyout) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        IconButton(
                            onClick = onToggleMinimize,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Minimize,
                                contentDescription = "Minimize to bubble",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close Virtual Display",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }

                // 2. Live Android VirtualDisplay TextureView Surface
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(colors.background)
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            var touchDownX = 0f
                            var touchDownY = 0f
                            var touchDownTime = 0L

                            TextureView(ctx).apply {
                                isOpaque = false
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(
                                        st: SurfaceTexture,
                                        width: Int,
                                        height: Int
                                    ) {
                                        st.setDefaultBufferSize(width.coerceAtLeast(240), height.coerceAtLeast(160))
                                        onAttachSurface(Surface(st), width, height)
                                    }

                                    override fun onSurfaceTextureSizeChanged(
                                        st: SurfaceTexture,
                                        width: Int,
                                        height: Int
                                    ) {
                                        st.setDefaultBufferSize(width.coerceAtLeast(240), height.coerceAtLeast(160))
                                        onResizeSurface(width, height)
                                    }

                                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                        onDetachSurface()
                                        return true
                                    }

                                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                                }

                                setOnTouchListener { _, event ->
                                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                                        touchDownX = event.x
                                        touchDownY = event.y
                                        touchDownTime = SystemClock.uptimeMillis()
                                    }
                                    onForwardTouch(event, touchDownX, touchDownY, touchDownTime)
                                    true
                                }
                            }
                        }
                    )
                }

                // 3. Bottom Mini Navigation & Status Strip (32.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .background(colors.surfaceElevated)
                        .padding(start = dimens.sm, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = onSendBackKey,
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Virtual Display Back",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        IconButton(
                            onClick = onRelaunchVirtualDisplay,
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Re-project app onto Virtual Display",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        IconButton(
                            onClick = onSwitchToTaskbarFreeform,
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.OpenInNew,
                                contentDescription = "Switch to Taskbar Freeform",
                                tint = colors.accent,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    Text(
                        text = window.virtualDisplayStatus.ifBlank { "VirtualDisplay ready" },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                    )

                    // Bottom-right corner resize drag handle
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(ArenaTheme.shapes.chipShape)
                            .background(colors.surface)
                            .pointerInput(window.id) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    onResizeBy(dragAmount.x.roundToInt(), dragAmount.y.roundToInt())
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CropFree,
                            contentDescription = "Resize Virtual Display window",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }

            // Fluid Morphing Size Preset & Mode Platter
            if (keepSnapComposed || snapMorphProgress.value > 0.005f) {
                val p = snapMorphProgress.value
                val clampedP = p.coerceIn(0f, 1.06f)
                val startSize = 28.dp
                val targetW = 244.dp
                val targetH = 280.dp
                val currentW = startSize + (targetW - startSize) * clampedP
                val currentH = startSize + (targetH - startSize) * clampedP
                val currentRadius = (14f + (24f - 14f) * p.coerceIn(0f, 1f)).dp
                val rowsAlpha = ((p - 0.25f) / 0.50f).coerceIn(0f, 1f)

                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 38.dp, end = 12.dp)
                        .zIndex(20f)
                ) {
                    GlassPanel(
                        modifier = Modifier
                            .width(currentW)
                            .heightIn(min = startSize, max = currentH),
                        shape = RoundedCornerShape(currentRadius),
                        softShadowElevation = 14.dp
                    ) {
                        if (rowsAlpha > 0.01f) {
                            Column(
                                modifier = Modifier
                                    .alpha(rowsAlpha)
                                    .verticalScroll(rememberScrollState())
                                    .padding(dimens.xs)
                            ) {
                                GlassDropdownSectionHeader("Window Size Presets")
                                SnapPreset.entries.forEach { preset ->
                                    GlassDropdownItem(
                                        title = preset.label,
                                        selected = window.preset == preset,
                                        onClick = {
                                            pendingAction = { onSnapPreset(preset) }
                                            showSnapFlyout = false
                                        }
                                    )
                                }
                                GlassInsetDivider()
                                GlassDropdownItem(
                                    title = "Switch to Taskbar Style (Freeform)",
                                    selected = false,
                                    onClick = {
                                        pendingAction = onSwitchToTaskbarFreeform
                                        showSnapFlyout = false
                                    }
                                )
                                GlassInsetDivider()
                                Column(modifier = Modifier.padding(horizontal = dimens.sm, vertical = 4.dp)) {
                                    Text(
                                        text = "Window Opacity ${(window.opacity * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.textSecondary
                                    )
                                    Slider(
                                        value = window.opacity,
                                        onValueChange = onOpacityChange,
                                        valueRange = 0.45f..1.0f
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FloatingNotesAndStopwatchOverlays(
    showNotes: Boolean,
    noteText: String,
    onNoteTextChange: (String) -> Unit,
    onCloseNotes: () -> Unit,
    showStopwatch: Boolean,
    elapsedSeconds: Long,
    isRunning: Boolean,
    onToggleStartPause: () -> Unit,
    onResetStopwatch: () -> Unit,
    onCloseStopwatch: () -> Unit,
    onDragBy: (Float, Float) -> Unit = { _, _ -> }
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    if (showNotes) {
        GlassPanel(
            modifier = Modifier
                .width(260.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDragBy(dragAmount.x, dragAmount.y)
                    }
                }
                .testTag("floating_notes_overlay"),
            shape = ArenaTheme.shapes.cardShape,
            softShadowElevation = 10.dp
        ) {
            Column(
                modifier = Modifier.padding(dimens.sm),
                verticalArrangement = Arrangement.spacedBy(dimens.xs)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.tools_notes_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary
                    )
                    IconButton(onClick = onCloseNotes, modifier = Modifier.size(24.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close notes",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = noteText,
                    onValueChange = onNoteTextChange,
                    placeholder = { Text(stringResource(R.string.tools_notes_hint)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp)
                )
            }
        }
    }

    if (showStopwatch) {
        val mins = elapsedSeconds / 60
        val secs = elapsedSeconds % 60
        val timeFormatted = String.format(Locale.US, "%02d:%02d", mins, secs)

        GlassPanel(
            modifier = Modifier
                .width(210.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDragBy(dragAmount.x, dragAmount.y)
                    }
                }
                .testTag("floating_stopwatch_overlay"),
            shape = ArenaTheme.shapes.cardShape,
            softShadowElevation = 10.dp
        ) {
            Column(
                modifier = Modifier.padding(dimens.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(dimens.xs)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.tools_stopwatch_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary
                    )
                    IconButton(onClick = onCloseStopwatch, modifier = Modifier.size(24.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close stopwatch",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Text(
                    text = timeFormatted,
                    style = MaterialTheme.typography.displaySmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(dimens.xs)) {
                    Button(
                        onClick = onToggleStartPause,
                        shape = ArenaTheme.shapes.buttonShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = colors.onAccent
                        )
                    ) {
                        Text(if (isRunning) "Pause" else "Start")
                    }
                    Button(
                        onClick = onResetStopwatch,
                        shape = ArenaTheme.shapes.buttonShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.surfaceElevated,
                            contentColor = colors.textPrimary
                        )
                    ) {
                        Text("Reset")
                    }
                }
            }
        }
    }
}
