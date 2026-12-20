package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Window
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.ArenaAppSettings
import com.example.data.GameEntity
import com.example.data.LibrarySortOrder
import com.example.data.LibraryViewMode
import com.example.data.ProfileEntity
import com.example.data.SessionEntity
import com.example.data.SystemRestoreSnapshot
import com.example.system.FeatureCapability
import com.example.system.FeatureKey
import com.example.system.LiveHardwareMetrics
import com.example.system.MemoryBoostReport
import com.example.ui.InstalledAppCandidate
import com.example.ui.components.AppIconAvatar
import com.example.ui.components.ArenaChipTag
import com.example.ui.components.ArenaCompactGauge
import com.example.ui.components.ArenaDropdownOption
import com.example.ui.components.FlatSurfaceCard
import com.example.ui.components.GlassDivider
import com.example.ui.components.GlassDropdownItem
import com.example.ui.components.GlassDropdownMenu
import com.example.ui.components.GlassDropdownSectionHeader
import com.example.ui.components.GlassDropdownSelectRow
import com.example.ui.components.GlassDropdownToggleItem
import com.example.ui.components.GlassInsetDivider
import com.example.ui.components.GlassPanel
import com.example.ui.theme.ArenaTheme
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.ui.input.pointer.pointerInput
import com.example.system.VideoAppItem
import com.example.system.HomeStat
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/**
 * Main Landscape Home Screen (Addendum 4 & 5):
 * - Pure Black (#000000) dark background or flat light background, with NO stage glow or gradients.
 * - Top Strip on flat neutral surface:
 *   Left: compact ring/bar gauges for CPU, GPU, RAM, Storage.
 *   Centre: temperature, battery time, Wi-Fi.
 *   Right: circle icon triggers that fluidly morph into dropdown platters, plus an icon-only Add (+) button
 *   next to Settings ONLY when games.isNotEmpty(). When games.isEmpty(), the top-right Add button is hidden so the
 *   action is not duplicated.
 * - Empty state (no games added): ONE centered card in the carousel area with a large plus icon and "Add games".
 * - Game cards: full-res adaptive app icon centered on a flat neutral surface (unless user picked a custom cover),
 *   game name, today's playtime, up to two profile tags + overflow count, and Play button.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArenaHomeScreen(
    games: List<GameEntity>,
    allGamesUnfiltered: List<GameEntity>,
    installedCandidates: List<InstalledAppCandidate>,
    focusedIndex: Int,
    onFocusedIndexChange: (Int) -> Unit,
    settings: ArenaAppSettings,
    metrics: LiveHardwareMetrics,
    snapshot: SystemRestoreSnapshot,
    activeSessionPkg: String?,
    capabilities: Map<FeatureKey, FeatureCapability>,
    getEffectiveProfile: (String) -> ProfileEntity,
    activeProfileSheetPkg: String?,
    onOpenProfileSheet: (String?) -> Unit,
    onSaveProfile: (ProfileEntity) -> Unit,
    onPickCustomCover: (String, String?) -> Unit,
    onPlayGame: (GameEntity) -> Unit,
    onRestoreNow: () -> Unit,
    onChangeViewMode: (LibraryViewMode) -> Unit,
    onChangeSortOrder: (LibrarySortOrder) -> Unit,
    onOpenAddGamesDialog: (Boolean) -> Unit,
    showAddGamesDialog: Boolean,
    onToggleAppInArena: (InstalledAppCandidate, Boolean) -> Unit,
    onOpenFloatingWindow: (String, String, Boolean) -> Unit,
    onTogglePinnedWindowApp: (String, String) -> Unit,
    onSetupFreeform: () -> Unit,
    freeformEnabled: Boolean,
    onOpenToolsDialog: (Boolean) -> Unit,
    showToolsDialog: Boolean,
    recentSessions: List<SessionEntity>,
    noteText: String,
    onNoteTextChange: (String) -> Unit,
    stopwatchSeconds: Long,
    stopwatchRunning: Boolean,
    onToggleStopwatch: () -> Unit,
    onResetStopwatch: () -> Unit,
    lastMemoryReport: MemoryBoostReport?,
    onRunMemoryBoost: () -> Unit,
    onRunLatencyProbe: (String) -> Unit,
    onOpenSettings: () -> Unit,
    launcherMode: LauncherMode = LauncherMode.GAME,
    onLauncherModeChange: (LauncherMode) -> Unit = {},
    videoApps: List<VideoAppItem> = emptyList(),
    onOpenVideoApp: (VideoAppItem) -> Unit = {},
    onRemoveVideoApp: (VideoAppItem) -> Unit = {},
    showVideoAppsDialog: Boolean = false,
    onShowVideoAppsDialog: (Boolean) -> Unit = {},
    onToggleVideoApp: (InstalledAppCandidate, Boolean) -> Unit = { _, _ -> },
    hiddenStatsMask: Int = 0,
    onToggleStat: (Int) -> Unit = {}
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    var showWindowsDropdown by remember { mutableStateOf(false) }
    var windowsTriggerVisible by remember { mutableStateOf(true) }
    var showViewSortDropdown by remember { mutableStateOf(false) }
    var sortTriggerVisible by remember { mutableStateOf(true) }

    val safeIndex = focusedIndex.coerceIn(0, (games.size - 1).coerceAtLeast(0))

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            // Ignore the camera cutout: the launcher draws edge to edge (system bars are hidden anyway).
            .windowInsetsPadding(WindowInsets.systemBars)
            .testTag("arena_home_screen")
    ) {
        // The launcher blurs while the profile sheet is open (Android 12+; no-op below).
        val sheetBlur by androidx.compose.animation.core.animateDpAsState(
            targetValue = if (activeProfileSheetPkg != null) 16.dp else 0.dp,
            label = "profile_sheet_blur"
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .blur(sheetBlur)
                .padding(horizontal = dimens.md, vertical = dimens.sm),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // 1. TOP STRIP (Flat Neutral Surface)
            FlatSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(dimens.topStripHeight)
                    .testTag("home_top_glass_strip"),
                shape = ArenaTheme.shapes.cardShape
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = dimens.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (launcherMode == LauncherMode.VIDEO) {
                        VideoHubHeaderTitle(appCount = videoApps.size)
                    } else {
                    // Left: Compact Ring or Bar Gauges for CPU, GPU, RAM, Storage
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(dimens.xs)
                    ) {
                        StatToggle(bit = HomeStat.CPU, hiddenMask = hiddenStatsMask, label = stringResource(R.string.gauge_cpu), onToggle = onToggleStat) {
                            ArenaCompactGauge(
                                label = stringResource(R.string.gauge_cpu),
                                percent = metrics.cpuPercent,
                                useBarStyle = settings.gaugeBarStyle
                            )
                        }
                        StatToggle(bit = HomeStat.GPU, hiddenMask = hiddenStatsMask, label = stringResource(R.string.gauge_gpu), onToggle = onToggleStat) {
                            ArenaCompactGauge(
                                label = stringResource(R.string.gauge_gpu),
                                percent = metrics.gpuPercent,
                                useBarStyle = settings.gaugeBarStyle
                            )
                        }
                        StatToggle(bit = HomeStat.RAM, hiddenMask = hiddenStatsMask, label = stringResource(R.string.gauge_ram), onToggle = onToggleStat) {
                            ArenaCompactGauge(
                                label = stringResource(R.string.gauge_ram),
                                percent = metrics.ramPercent,
                                useBarStyle = settings.gaugeBarStyle
                            )
                        }
                        StatToggle(bit = HomeStat.ROM, hiddenMask = hiddenStatsMask, label = stringResource(R.string.gauge_storage), onToggle = onToggleStat) {
                            ArenaCompactGauge(
                                label = stringResource(R.string.gauge_storage),
                                percent = metrics.storagePercentUsed,
                                useBarStyle = settings.gaugeBarStyle
                            )
                        }
                    }

                    }

                    // Centre: Temperature, Battery time, Wi-Fi as plain text with small icons
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(dimens.md)
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(ArenaTheme.shapes.pillShape)
                                .clickable { onToggleStat(HomeStat.TEMP) }
                                .alpha(if (hiddenStatsMask and HomeStat.TEMP != 0) 0.45f else 1f)
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                .testTag("stat_toggle_thermostat"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Thermostat,
                                contentDescription = "Temperature",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(dimens.iconSm)
                            )
                            Text(
                                text = if (hiddenStatsMask and HomeStat.TEMP != 0) "off" else metrics.temperatureCelsius?.let {
                                    String.format(java.util.Locale.US, "%.1f°C", it)
                                } ?: stringResource(R.string.metric_unavailable),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary
                            )
                        }

                        Row(
                            modifier = Modifier
                                .clip(ArenaTheme.shapes.pillShape)
                                .clickable { onToggleStat(HomeStat.BATTERY) }
                                .alpha(if (hiddenStatsMask and HomeStat.BATTERY != 0) 0.45f else 1f)
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                .testTag("stat_toggle_batterychargingfull"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BatteryChargingFull,
                                contentDescription = "Battery",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(dimens.iconSm)
                            )
                            Text(
                                text = if (hiddenStatsMask and HomeStat.BATTERY != 0) "off" else metrics.batteryTimeLeftText,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary
                            )
                        }

                        Row(
                            modifier = Modifier
                                .clip(ArenaTheme.shapes.pillShape)
                                .clickable { onToggleStat(HomeStat.WIFI) }
                                .alpha(if (hiddenStatsMask and HomeStat.WIFI != 0) 0.45f else 1f)
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                .testTag("stat_toggle_wifi"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Wifi,
                                contentDescription = "Wi-Fi",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(dimens.iconSm)
                            )
                            Text(
                                text = if (hiddenStatsMask and HomeStat.WIFI != 0) "off" else metrics.wifiRssiDbm?.let { "${it}dBm" } ?: "Offline",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary
                            )
                        }
                    }

                    // Right: Restore now (if active), Windows circle trigger, Toolbox, Sort/View circle trigger,
                    // Add (+) icon-only button (ONLY when games.isNotEmpty() per Addendum 4.2 & 4.3), Settings
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (snapshot.hasActiveOverride || activeSessionPkg != null) {
                            Button(
                                onClick = onRestoreNow,
                                shape = ArenaTheme.shapes.buttonShape,
                                contentPadding = PaddingValues(horizontal = dimens.sm, vertical = 2.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.surfaceElevated,
                                    contentColor = colors.textPrimary
                                ),
                                modifier = Modifier
                                    .height(34.dp)
                                    .testTag("home_restore_now_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Restore,
                                    contentDescription = null,
                                    modifier = Modifier.size(dimens.iconSm)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.top_restore_btn),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }

                        // Taskbar-Style Windows Circle Trigger that morphs into platter
                        Box {
                            IconButton(
                                onClick = { showWindowsDropdown = true },
                                modifier = Modifier
                                    .alpha(if (windowsTriggerVisible) 1f else 0f)
                                    .clip(ArenaTheme.shapes.pillShape)
                                    .background(colors.surfaceElevated)
                                    .size(38.dp)
                                    .testTag("top_windows_dropdown_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Window,
                                    contentDescription = stringResource(R.string.top_windows_btn),
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(dimens.iconMd)
                                )
                            }
                            TaskbarWindowsDropdown(
                                expanded = showWindowsDropdown,
                                onDismiss = { showWindowsDropdown = false },
                                onTriggerVisibilityChanged = { windowsTriggerVisible = it },
                                candidates = installedCandidates,
                                allGames = allGamesUnfiltered,
                                freeformEnabled = freeformEnabled,
                                onSetupFreeform = onSetupFreeform,
                                onLaunchFloating = { pkg, title, openNewInstance ->
                                    showWindowsDropdown = false
                                    onOpenFloatingWindow(pkg, title, openNewInstance)
                                },
                                onTogglePin = onTogglePinnedWindowApp
                            )
                        }

                        // Toolbox & Stats button
                        IconButton(
                            onClick = { onOpenToolsDialog(true) },
                            modifier = Modifier
                                .clip(ArenaTheme.shapes.pillShape)
                                .background(colors.surfaceElevated)
                                .size(38.dp)
                                .testTag("top_toolbox_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Build,
                                contentDescription = stringResource(R.string.top_tools_btn),
                                tint = colors.textPrimary,
                                modifier = Modifier.size(dimens.iconMd)
                            )
                        }

                        // View Mode & Sort Circle Trigger that morphs into platter
                        Box {
                            var pendingViewMode by remember { mutableStateOf<LibraryViewMode?>(null) }
                            var pendingSortOrder by remember { mutableStateOf<LibrarySortOrder?>(null) }

                            LaunchedEffect(sortTriggerVisible, showViewSortDropdown) {
                                if (sortTriggerVisible && !showViewSortDropdown) {
                                    pendingViewMode?.let {
                                        pendingViewMode = null
                                        onChangeViewMode(it)
                                    }
                                    pendingSortOrder?.let {
                                        pendingSortOrder = null
                                        onChangeSortOrder(it)
                                    }
                                }
                            }

                            IconButton(
                                onClick = { showViewSortDropdown = true },
                                modifier = Modifier
                                    .alpha(if (sortTriggerVisible) 1f else 0f)
                                    .clip(ArenaTheme.shapes.pillShape)
                                    .background(colors.surfaceElevated)
                                    .size(38.dp)
                                    .testTag("top_sort_view_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Sort,
                                    contentDescription = stringResource(R.string.top_sort_cd),
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(dimens.iconMd)
                                )
                            }
                            GlassDropdownMenu(
                                expanded = showViewSortDropdown,
                                onDismissRequest = {
                                    pendingViewMode = null
                                    pendingSortOrder = null
                                    showViewSortDropdown = false
                                },
                                onTriggerVisibilityChanged = { sortTriggerVisible = it }
                            ) {
                                GlassDropdownSectionHeader("Library View")
                                GlassDropdownItem(
                                    title = stringResource(R.string.view_carousel),
                                    icon = Icons.Default.ViewCarousel,
                                    selected = settings.viewMode == LibraryViewMode.CAROUSEL,
                                    onClick = {
                                        pendingViewMode = LibraryViewMode.CAROUSEL
                                        showViewSortDropdown = false
                                    }
                                )
                                GlassDropdownItem(
                                    title = stringResource(R.string.view_grid),
                                    icon = Icons.Default.GridView,
                                    selected = settings.viewMode == LibraryViewMode.GRID,
                                    onClick = {
                                        pendingViewMode = LibraryViewMode.GRID
                                        showViewSortDropdown = false
                                    }
                                )
                                GlassDropdownItem(
                                    title = stringResource(R.string.view_list),
                                    icon = Icons.Default.ViewList,
                                    selected = settings.viewMode == LibraryViewMode.LIST,
                                    onClick = {
                                        pendingViewMode = LibraryViewMode.LIST
                                        showViewSortDropdown = false
                                    }
                                )
                                GlassInsetDivider()
                                GlassDropdownSectionHeader("Sort Order")
                                listOf(
                                    LibrarySortOrder.RECENT to R.string.sort_recent,
                                    LibrarySortOrder.PLAYTIME to R.string.sort_playtime,
                                    LibrarySortOrder.AZ to R.string.sort_az,
                                    LibrarySortOrder.MANUAL to R.string.sort_manual
                                ).forEach { (order, labelRes) ->
                                    GlassDropdownItem(
                                        title = stringResource(labelRes),
                                        selected = settings.sortOrder == order,
                                        onClick = {
                                            pendingSortOrder = order
                                            showViewSortDropdown = false
                                        }
                                    )
                                }
                            }
                        }

                        // Icon-only Add (+) button next to Settings ONLY after games are added (Addendum 4.2 & 4.3)
                        if (games.isNotEmpty() || launcherMode == LauncherMode.VIDEO) {
                            IconButton(
                                onClick = {
                                    if (launcherMode == LauncherMode.VIDEO) {
                                        onShowVideoAppsDialog(true)
                                    } else {
                                        onOpenAddGamesDialog(true)
                                    }
                                },
                                modifier = Modifier
                                    .clip(ArenaTheme.shapes.pillShape)
                                    .background(colors.surfaceElevated)
                                    .size(38.dp)
                                    .testTag("top_add_games_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = stringResource(R.string.top_add_game_cd),
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(dimens.iconMd)
                                )
                            }
                        }

                        // Settings Button
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier
                                .clip(ArenaTheme.shapes.pillShape)
                                .background(colors.surfaceElevated)
                                .size(38.dp)
                                .testTag("top_settings_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = stringResource(R.string.top_settings_cd),
                                tint = colors.textPrimary,
                                modifier = Modifier.size(dimens.iconMd)
                            )
                        }
                    }
                }
            }

            // 2. CENTRE STAGE: Perspective Carousel, Grid, List, or Single Centered "Add games" Card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .pointerInput(launcherMode) {
                        var total = 0f
                        val threshold = 72.dp.toPx()
                        detectVerticalDragGestures(
                            onDragStart = { total = 0f },
                            onVerticalDrag = { _, dy -> total += dy },
                            onDragEnd = {
                                if (launcherMode == LauncherMode.GAME && total < -threshold) {
                                    onLauncherModeChange(LauncherMode.VIDEO)
                                } else if (launcherMode == LauncherMode.VIDEO && total > threshold) {
                                    onLauncherModeChange(LauncherMode.GAME)
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = launcherMode,
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                    transitionSpec = {
                        // Swipe up: games slide away upwards while video slides in from below (and the reverse).
                        if (targetState == LauncherMode.VIDEO) {
                            (slideInVertically(tween(420)) { it / 2 } + fadeIn(tween(420))) togetherWith
                                (slideOutVertically(tween(420)) { -it / 2 } + fadeOut(tween(260)))
                        } else {
                            (slideInVertically(tween(420)) { -it / 2 } + fadeIn(tween(420))) togetherWith
                                (slideOutVertically(tween(420)) { it / 2 } + fadeOut(tween(260)))
                        }
                    },
                    label = "launcher_mode"
                ) { mode ->
                if (mode == LauncherMode.VIDEO) {
                    VideoHubCarousel(
                        apps = videoApps,
                        onOpenApp = onOpenVideoApp,
                        onRemoveApp = onRemoveVideoApp,
                        onAddApps = { onShowVideoAppsDialog(true) }
                    )
                } else if (games.isEmpty()) {
                    EmptyAddGamesCenteredCard(
                        onClick = { onOpenAddGamesDialog(true) }
                    )
                } else {
                    when (settings.viewMode) {
                        LibraryViewMode.CAROUSEL -> {
                            PerspectiveGameCarousel(
                                games = games,
                                focusedIndex = safeIndex,
                                onFocusedIndexChange = onFocusedIndexChange,
                                activeSessionPkg = activeSessionPkg,
                                getEffectiveProfile = getEffectiveProfile,
                                onOpenProfile = { onOpenProfileSheet(it.packageName) },
                                onPlayGame = onPlayGame
                            )
                        }
                        LibraryViewMode.GRID -> {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 230.dp),
                                contentPadding = PaddingValues(dimens.sm),
                                horizontalArrangement = Arrangement.spacedBy(dimens.md),
                                verticalArrangement = Arrangement.spacedBy(dimens.md),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                itemsIndexed(games, key = { _, g -> g.packageName }) { idx, game ->
                                    val profile = getEffectiveProfile(game.packageName)
                                    FocusedOrGridGameCard(
                                        game = game,
                                        profile = profile,
                                        isFocused = idx == safeIndex,
                                        isRunning = activeSessionPkg == game.packageName,
                                        onSelect = { onFocusedIndexChange(idx) },
                                        onOpenProfile = { onOpenProfileSheet(game.packageName) },
                                        onPlay = { onPlayGame(game) }
                                    )
                                }
                            }
                        }
                        LibraryViewMode.LIST -> {
                            LazyColumn(
                                contentPadding = PaddingValues(vertical = dimens.sm),
                                verticalArrangement = Arrangement.spacedBy(dimens.xs),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                itemsIndexed(games, key = { _, g -> g.packageName }) { idx, game ->
                                    val profile = getEffectiveProfile(game.packageName)
                                    GameListViewRow(
                                        game = game,
                                        profile = profile,
                                        isRunning = activeSessionPkg == game.packageName,
                                        onSelect = { onFocusedIndexChange(idx) },
                                        onOpenProfile = { onOpenProfileSheet(game.packageName) },
                                        onPlay = { onPlayGame(game) }
                                    )
                                }
                            }
                        }
                    }
                }
                }

                // Mode switch hint / button (also reachable with a vertical swipe)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .clip(ArenaTheme.shapes.pillShape)
                        .clickable {
                            onLauncherModeChange(
                                if (launcherMode == LauncherMode.GAME) LauncherMode.VIDEO else LauncherMode.GAME
                            )
                        }
                        .padding(horizontal = dimens.sm, vertical = 2.dp)
                        .testTag("launcher_mode_switch"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (launcherMode == LauncherMode.GAME) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(dimens.iconSm)
                    )
                    Text(
                        text = if (launcherMode == LauncherMode.GAME) "Video Hub" else "Games",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary
                    )
                }
            }
        }

        // Scrim behind the sheet: swallows every tap so nothing underneath (app banners, buttons) is triggered, and
        // tapping outside the sheet closes it.
        AnimatedVisibility(
            visible = activeProfileSheetPkg != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.scrim.copy(alpha = 0.28f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onOpenProfileSheet(null) }
                    )
                    .testTag("profile_sheet_scrim")
            )
        }

        // 3. RIGHT-SIDE GLASS SHEET FOR PER-GAME PROFILE (Allowed Glass Surface per Addendum 5B)
        AnimatedVisibility(
            visible = activeProfileSheetPkg != null,
            enter = fadeIn() + slideInHorizontally(initialOffsetX = { it }),
            exit = fadeOut() + slideOutHorizontally(targetOffsetX = { it }),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            val targetPkg = activeProfileSheetPkg ?: return@AnimatedVisibility
            val targetGame = allGamesUnfiltered.firstOrNull { it.packageName == targetPkg }
            val profile = getEffectiveProfile(targetPkg)
            val globalProfile = getEffectiveProfile("__GLOBAL__")
            PerGameProfileGlassSheet(
                game = targetGame,
                profile = profile,
                globalProfile = globalProfile,
                capabilities = capabilities,
                onSaveProfile = onSaveProfile,
                onPickCover = { uriStr -> onPickCustomCover(targetPkg, uriStr) },
                onClose = { onOpenProfileSheet(null) }
            )
        }

        // 4. ADD / HIDE APPS MODAL DIALOG
        if (showAddGamesDialog) {
            AddOrHideAppsModal(
                candidates = installedCandidates,
                allGames = allGamesUnfiltered,
                onToggleApp = onToggleAppInArena,
                onDismiss = { onOpenAddGamesDialog(false) }
            )
        }

        if (showVideoAppsDialog) {
            VideoAppsPickerModal(
                candidates = installedCandidates,
                selectedPackages = videoApps.map { it.packageName }.toSet(),
                onToggle = onToggleVideoApp,
                onDismiss = { onShowVideoAppsDialog(false) }
            )
        }

        // 5. TOOLBOX & STATS MODAL DIALOG
        if (showToolsDialog) {
            ArenaToolboxModal(
                games = games,
                recentSessions = recentSessions,
                noteText = noteText,
                onNoteTextChange = onNoteTextChange,
                stopwatchSeconds = stopwatchSeconds,
                stopwatchRunning = stopwatchRunning,
                onToggleStopwatch = onToggleStopwatch,
                onResetStopwatch = onResetStopwatch,
                lastMemoryReport = lastMemoryReport,
                onRunMemoryBoost = onRunMemoryBoost,
                latencyEndpoint = settings.latencyEndpoint,
                currentLatencyMs = metrics.latencyMs,
                onRunLatencyProbe = onRunLatencyProbe,
                onDismiss = { onOpenToolsDialog(false) }
            )
        }
    }
}

/** Tap-to-hide wrapper for a launcher stat: hidden stats show a dim "off" label and are not polled. */
@Composable
private fun StatToggle(
    bit: Int,
    hiddenMask: Int,
    label: String,
    onToggle: (Int) -> Unit,
    content: @Composable () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val hidden = (hiddenMask and bit) != 0
    Box(
        modifier = Modifier
            .clip(ArenaTheme.shapes.pillShape)
            .clickable { onToggle(bit) }
            .testTag("stat_toggle_$bit"),
        contentAlignment = Alignment.Center
    ) {
        if (hidden) {
            Text(
                text = "$label off",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary.copy(alpha = 0.5f),
                modifier = Modifier.padding(horizontal = dimens.sm, vertical = dimens.sm)
            )
        } else {
            content()
        }
    }
}

/**
 * Empty State (no games added — Addendum 4.2):
 * The carousel area shows ONE centered card with a large plus icon and the text "Add games".
 * Tapping it opens the Add apps picker. Nothing else in the carousel.
 */
@Composable
private fun EmptyAddGamesCenteredCard(
    onClick: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    FlatSurfaceCard(
        modifier = Modifier
            .width(dimens.cardFocusedWidth)
            .height(dimens.cardFocusedHeight)
            .clickable(onClick = onClick)
            .testTag("empty_add_games_card"),
        shape = ArenaTheme.shapes.cardShape
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "Add games",
                tint = colors.textPrimary,
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.height(dimens.sm))
            Text(
                text = "Add games",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PerspectiveGameCarousel(
    games: List<GameEntity>,
    focusedIndex: Int,
    onFocusedIndexChange: (Int) -> Unit,
    activeSessionPkg: String?,
    getEffectiveProfile: (String) -> ProfileEntity,
    onOpenProfile: (GameEntity) -> Unit,
    onPlayGame: (GameEntity) -> Unit
) {
    val dimens = ArenaTheme.dimens
    val pagerState = rememberPagerState(
        initialPage = focusedIndex.coerceIn(0, (games.size - 1).coerceAtLeast(0)),
        pageCount = { games.size }
    )
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(pagerState.currentPage) {
        onFocusedIndexChange(pagerState.currentPage)
    }

    HorizontalPager(
        state = pagerState,
        pageSize = PageSize.Fixed(dimens.cardFocusedWidth),
        contentPadding = PaddingValues(horizontal = 160.dp),
        pageSpacing = dimens.lg,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("perspective_game_carousel")
    ) { page ->
        val game = games[page]
        val profile = getEffectiveProfile(game.packageName)
        val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
        val absOffset = pageOffset.absoluteValue.coerceIn(0f, 1.5f)
        val isFocused = page == pagerState.currentPage

        val animatedScale by animateFloatAsState(
            targetValue = 1f - (absOffset * 0.14f).coerceAtMost(0.22f),
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "card_scale"
        )
        val animatedAlpha by animateFloatAsState(
            targetValue = 1f - (absOffset * 0.42f).coerceAtMost(0.60f),
            label = "card_alpha"
        )

        FocusedOrGridGameCard(
            game = game,
            profile = profile,
            isFocused = isFocused,
            isRunning = activeSessionPkg == game.packageName,
            onSelect = {
                coroutineScope.launch { pagerState.animateScrollToPage(page) }
            },
            onOpenProfile = { onOpenProfile(game) },
            onPlay = { onPlayGame(game) },
            modifier = Modifier
                .width(dimens.cardFocusedWidth)
                .height(dimens.cardFocusedHeight)
                .graphicsLayer {
                    cameraDistance = 16f * density
                    rotationY = (pageOffset * -14f).coerceIn(-22f, 22f)
                    scaleX = animatedScale
                    scaleY = animatedScale
                    alpha = animatedAlpha
                }
        )
    }
}

/**
 * Game Card (Addendum 4.1, 4.4 & 5B):
 * - Flat neutral surface (`#212121` in dark, `#FFFFFF` in light), zero gradients, zero borders.
 * - Shows the game's real full-resolution adaptive app icon large and centered in the cover area by default.
 * - If the user set a custom cover image in the game's profile, renders that cover instead.
 * - Focused card content: app icon (or user cover), game name, today's playtime, up to two profile tags
 *   with an overflow count, and the Play button (single accent fill).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FocusedOrGridGameCard(
    game: GameEntity,
    profile: ProfileEntity,
    isFocused: Boolean,
    isRunning: Boolean,
    onSelect: () -> Unit,
    onOpenProfile: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val tags = profile.summaryTags()
    val visibleTags = tags.take(2)
    val overflowCount = (tags.size - 2).coerceAtLeast(0)

    FlatSurfaceCard(
        modifier = modifier
            .combinedClickable(
                onClick = {
                    if (isFocused) onPlay() else onSelect()
                },
                onLongClick = onOpenProfile
            )
            .testTag("game_card_${game.packageName}"),
        shape = ArenaTheme.shapes.cardShape
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Cover Area: Large centered full-res adaptive App Icon on flat neutral surface (or user-picked cover)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp),
                contentAlignment = Alignment.Center
            ) {
                if (!game.customCoverUri.isNullOrBlank()) {
                    AsyncImage(
                        model = game.customCoverUri,
                        contentDescription = game.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AppIconAvatar(
                        packageName = game.packageName,
                        contentDescription = game.title,
                        size = dimens.cardAppIconSize
                    )
                }
            }

            // Top-right Profile Configure Button
            IconButton(
                onClick = onOpenProfile,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(dimens.xs)
                    .testTag("card_profile_btn_${game.packageName}")
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = stringResource(R.string.profile_btn_cd),
                    tint = colors.textSecondary
                )
            }

            // Bottom Content: Game Title, Today's Playtime, up to 2 Profile Tags + overflow count, and Play Button
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = dimens.md, vertical = dimens.sm),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = stringResource(
                        R.string.playtime_today_fmt,
                        "${game.todayPlaytimeMinutes}m"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(dimens.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        visibleTags.forEach { tag ->
                            ArenaChipTag(text = tag)
                        }
                        if (overflowCount > 0) {
                            ArenaChipTag(text = "+$overflowCount")
                        }
                    }

                    // Play / Resume Button (single accent used for Play button per Addendum 5B)
                    Button(
                        onClick = onPlay,
                        shape = ArenaTheme.shapes.buttonShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = colors.onAccent
                        ),
                        contentPadding = PaddingValues(horizontal = dimens.md, vertical = dimens.xs),
                        modifier = Modifier.testTag("play_button_${game.packageName}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(dimens.iconMd)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isRunning) stringResource(R.string.resume_btn) else stringResource(R.string.play_btn),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GameListViewRow(
    game: GameEntity,
    profile: ProfileEntity,
    isRunning: Boolean,
    onSelect: () -> Unit,
    onOpenProfile: () -> Unit,
    onPlay: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val tags = profile.summaryTags()

    FlatSurfaceCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        shape = ArenaTheme.shapes.cardShape
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = dimens.md, vertical = dimens.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimens.md),
                modifier = Modifier.weight(1f)
            ) {
                AppIconAvatar(
                    packageName = game.packageName,
                    contentDescription = game.title,
                    size = dimens.listAppIconSize
                )
                Column {
                    Text(text = game.title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                    Text(
                        text = stringResource(R.string.playtime_today_fmt, "${game.todayPlaytimeMinutes}m"),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimens.xs)
            ) {
                tags.take(2).forEach { ArenaChipTag(text = it) }
                IconButton(onClick = onOpenProfile) {
                    Icon(Icons.Default.Tune, contentDescription = stringResource(R.string.profile_btn_cd), tint = colors.textSecondary)
                }
                Button(
                    onClick = onPlay,
                    shape = ArenaTheme.shapes.buttonShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)
                ) {
                    Text(if (isRunning) stringResource(R.string.resume_btn) else stringResource(R.string.play_btn))
                }
            }
        }
    }
}

/**
 * Right-Side Glass Sheet for Per-Game Profile Overrides (Addendum 4.1 & 5):
 * Header shows the real full-res adaptive app icon next to the game title.
 * Every choice setting uses a fluid morphing `GlassDropdownSelectRow`.
 */
@Composable
fun PerGameProfileGlassSheet(
    game: GameEntity?,
    profile: ProfileEntity,
    globalProfile: ProfileEntity,
    capabilities: Map<FeatureKey, FeatureCapability>,
    onSaveProfile: (ProfileEntity) -> Unit,
    onPickCover: (String?) -> Unit,
    onClose: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    var draft by remember(profile) { mutableStateOf(profile) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickCover(uri.toString())
        }
    }

    GlassPanel(
        modifier = Modifier
            .width(dimens.sheetWidth)
            .fillMaxHeight()
            .padding(dimens.sm)
            .testTag("per_game_profile_sheet"),
        shape = ArenaTheme.shapes.sheetShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(dimens.md)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(dimens.xs)
        ) {
            // Sheet Header with Real App Icon (Addendum 4.1)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = dimens.sm, vertical = dimens.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(dimens.sm),
                    modifier = Modifier.weight(1f)
                ) {
                    if (game != null) {
                        AppIconAvatar(
                            packageName = game.packageName,
                            contentDescription = game.title,
                            size = dimens.listAppIconSize
                        )
                    }
                    Column {
                        Text(
                            text = game?.title ?: stringResource(R.string.profile_global_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = draft.packageName,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close profile", tint = colors.textSecondary)
                }
            }

            // Optional User-Picked Cover Image (replaces app icon on card only if set — Addendum 4.1)
            if (game != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = dimens.sm),
                    horizontalArrangement = Arrangement.spacedBy(dimens.xs)
                ) {
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = ArenaTheme.shapes.buttonShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(dimens.iconSm))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.profile_pick_cover), style = MaterialTheme.typography.labelSmall)
                    }
                    if (!game.customCoverUri.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = { onPickCover(null) },
                            shape = ArenaTheme.shapes.buttonShape
                        ) {
                            Text("Use App Icon", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            if (draft.packageName != "__GLOBAL__") {
                GlassDropdownToggleItem(
                    title = stringResource(R.string.profile_use_global),
                    subtitle = if (draft.useGlobalDefaults) {
                        "Using Global Defaults (changes below apply to all apps on Global)"
                    } else {
                        "Custom per-game override active for this app only"
                    },
                    checked = draft.useGlobalDefaults,
                    onCheckedChange = { useGlobal ->
                        draft = if (useGlobal) {
                            globalProfile.copy(packageName = draft.packageName, useGlobalDefaults = true)
                        } else {
                            draft.copy(useGlobalDefaults = false)
                        }
                        onSaveProfile(draft)
                    }
                )
            }

            GlassDivider()

            val wmCap = capabilities[FeatureKey.WM_RESOLUTION_DENSITY]
            GlassDropdownSelectRow(
                title = stringResource(R.string.profile_resolution_label),
                selectedValue = draft.resolutionPreset,
                options = listOf(
                    ArenaDropdownOption("OFF", stringResource(R.string.profile_res_off)),
                    ArenaDropdownOption("1440x3200@280", stringResource(R.string.profile_res_1440)),
                    ArenaDropdownOption("1080x2400@320", stringResource(R.string.profile_res_1080)),
                    ArenaDropdownOption("900x2000@260", stringResource(R.string.profile_res_900)),
                    ArenaDropdownOption("720x1600@240", stringResource(R.string.profile_res_720))
                ),
                enabled = wmCap?.available != false,
                disabledReason = wmCap?.reason,
                onValueSelected = { presetCode ->
                    draft = draft.copy(resolutionPreset = presetCode)
                    onSaveProfile(draft)
                }
            )
            GlassInsetDivider()

            val gameModeCap = capabilities[FeatureKey.ANDROID_GAME_MODE]
            GlassDropdownSelectRow(
                title = stringResource(R.string.profile_perf_mode_label),
                selectedValue = draft.gameMode,
                options = listOf(
                    ArenaDropdownOption(1, stringResource(R.string.perf_standard)),
                    ArenaDropdownOption(2, stringResource(R.string.perf_performance)),
                    ArenaDropdownOption(3, stringResource(R.string.perf_battery))
                ),
                enabled = gameModeCap?.available != false,
                disabledReason = gameModeCap?.reason,
                onValueSelected = { mode ->
                    draft = draft.copy(gameMode = mode)
                    onSaveProfile(draft)
                }
            )
            GlassInsetDivider()

            val downscaleCap = capabilities[FeatureKey.GAME_OVERLAY_DOWNSCALE]
            GlassDropdownSelectRow(
                title = stringResource(R.string.profile_downscale_label),
                selectedValue = draft.downscaleFactor,
                options = listOf(
                    ArenaDropdownOption(1.0f, "100% (Native)"),
                    ArenaDropdownOption(0.85f, "85% (Balanced)"),
                    ArenaDropdownOption(0.75f, "75% (High FPS)"),
                    ArenaDropdownOption(0.60f, "60% (Ultra Battery)")
                ),
                enabled = downscaleCap?.available != false,
                disabledReason = downscaleCap?.reason,
                onValueSelected = { factor ->
                    draft = draft.copy(downscaleFactor = factor)
                    onSaveProfile(draft)
                }
            )
            GlassInsetDivider()

            val fpsCapInfo = capabilities[FeatureKey.FPS_CAP_THROTTLING]
            GlassDropdownSelectRow(
                title = stringResource(R.string.profile_fps_cap_label),
                selectedValue = draft.fpsCap,
                options = listOf(
                    ArenaDropdownOption(0, "Uncapped (Max)"),
                    ArenaDropdownOption(60, "60 FPS"),
                    ArenaDropdownOption(90, "90 FPS"),
                    ArenaDropdownOption(120, "120 FPS")
                ),
                enabled = fpsCapInfo?.available != false,
                disabledReason = fpsCapInfo?.reason,
                onValueSelected = { fps ->
                    draft = draft.copy(fpsCap = fps)
                    onSaveProfile(draft)
                }
            )
            GlassInsetDivider()

            val refreshCap = capabilities[FeatureKey.REFRESH_RATE_LOCK]
            GlassDropdownSelectRow(
                title = stringResource(R.string.profile_refresh_rate_label),
                selectedValue = draft.refreshRateLockHz,
                options = listOf(
                    ArenaDropdownOption(0, "Auto Refresh Rate"),
                    ArenaDropdownOption(60, "60 Hz"),
                    ArenaDropdownOption(90, "90 Hz"),
                    ArenaDropdownOption(120, "120 Hz")
                ),
                enabled = refreshCap?.available != false,
                disabledReason = refreshCap?.reason,
                onValueSelected = { hz ->
                    draft = draft.copy(refreshRateLockHz = hz)
                    onSaveProfile(draft)
                }
            )

            GlassDivider()

            GlassDropdownToggleItem(
                title = stringResource(R.string.profile_dnd_toggle),
                checked = draft.dndEnabled,
                onCheckedChange = {
                    draft = draft.copy(dndEnabled = it)
                    onSaveProfile(draft)
                }
            )
            GlassInsetDivider()
            GlassDropdownToggleItem(
                title = stringResource(R.string.profile_headsup_toggle),
                checked = draft.suppressHeadsUp,
                onCheckedChange = {
                    draft = draft.copy(suppressHeadsUp = it)
                    onSaveProfile(draft)
                }
            )
            GlassInsetDivider()
            GlassDropdownToggleItem(
                title = stringResource(R.string.profile_rotation_toggle),
                checked = draft.rotationLockLandscape,
                onCheckedChange = {
                    draft = draft.copy(rotationLockLandscape = it)
                    onSaveProfile(draft)
                }
            )
            GlassInsetDivider()
            GlassDropdownToggleItem(
                title = stringResource(R.string.profile_brightness_toggle),
                checked = draft.brightnessLock,
                onCheckedChange = {
                    draft = draft.copy(brightnessLock = it)
                    onSaveProfile(draft)
                }
            )
            GlassInsetDivider()
            GlassDropdownToggleItem(
                title = stringResource(R.string.profile_memory_toggle),
                checked = draft.freeMemoryOnLaunch,
                onCheckedChange = {
                    draft = draft.copy(freeMemoryOnLaunch = it)
                    onSaveProfile(draft)
                }
            )
            GlassInsetDivider()
            GlassDropdownToggleItem(
                title = stringResource(R.string.profile_wifi_low_latency),
                checked = draft.wifiLowLatencyLock,
                onCheckedChange = {
                    draft = draft.copy(wifiLowLatencyLock = it)
                    onSaveProfile(draft)
                }
            )
            GlassInsetDivider()
            GlassDropdownToggleItem(
                title = stringResource(R.string.profile_hud_toggle),
                subtitle = "Shown in-game only when enabled (off by default)",
                checked = draft.hudEnabled,
                onCheckedChange = {
                    draft = draft.copy(hudEnabled = it)
                    onSaveProfile(draft)
                }
            )
            GlassInsetDivider()
            GlassDropdownToggleItem(
                title = "Allow floating windows",
                subtitle = "Disable if this game pauses when a floating window takes focus",
                checked = draft.allowFloatingWindows,
                onCheckedChange = {
                    draft = draft.copy(allowFloatingWindows = it)
                    onSaveProfile(draft)
                }
            )
        }
    }
}

/**
 * Taskbar-Style Floating Window Launcher Dropdown with Real App Icons (Addendum 4.1, 5A & 7):
 * - Games are excluded so only helper apps (browser, chat, notes, music) appear.
 * - Normal tap opens/focuses the floating window; long-press opens another window of the same app.
 * - Pin icon pins helper apps to the In-Game Sidebar vertical rail.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskbarWindowsDropdown(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onTriggerVisibilityChanged: (Boolean) -> Unit,
    candidates: List<InstalledAppCandidate>,
    allGames: List<GameEntity>,
    freeformEnabled: Boolean,
    onSetupFreeform: () -> Unit,
    onLaunchFloating: (String, String, Boolean) -> Unit,
    onTogglePin: (String, String) -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    var searchQuery by remember { mutableStateOf("") }

    GlassDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        onTriggerVisibilityChanged = onTriggerVisibilityChanged,
        scrollable = false
    ) {
        Column(
            modifier = Modifier
                .width(256.dp)
                .height(320.dp)
                .padding(horizontal = dimens.sm, vertical = dimens.xs),
            verticalArrangement = Arrangement.spacedBy(dimens.xs)
        ) {
            Text(
                text = stringResource(R.string.windows_tray_title),
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary
            )
            Text(
                text = if (freeformEnabled) {
                    "Tap to launch/focus • Long-press for new window"
                } else {
                    stringResource(R.string.windows_freeform_status_fallback)
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )

            OutlinedButton(
                onClick = onSetupFreeform,
                shape = ArenaTheme.shapes.buttonShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.windows_enable_freeform), style = MaterialTheme.typography.labelSmall)
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.windows_search_hint), style = MaterialTheme.typography.bodySmall) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(dimens.iconSm)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.textPrimary),
                modifier = Modifier.fillMaxWidth()
            )

            val pinnedSet = allGames.filter { it.isPinnedWindow }.map { it.packageName }.toSet()
            val libraryGameSet = allGames.filter { !it.isHidden }.map { it.packageName }.toSet()
            // Addendum 7.3: Games are never opened as floating windows. Only helper apps go in windows.
            val helperApps = candidates.filter { app ->
                !app.isGameCategory && app.packageName !in libraryGameSet &&
                    (searchQuery.isBlank() || app.title.contains(searchQuery, ignoreCase = true))
            }.sortedByDescending { it.packageName in pinnedSet }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(helperApps, key = { it.packageName }) { app ->
                    val isPinned = app.packageName in pinnedSet
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clip(ArenaTheme.shapes.dropdownRowShape)
                            .combinedClickable(
                                onClick = { onLaunchFloating(app.packageName, app.title, false) },
                                onLongClick = { onLaunchFloating(app.packageName, app.title, true) }
                            )
                            .padding(vertical = 4.dp, horizontal = dimens.xs),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(dimens.sm),
                            modifier = Modifier.weight(1f)
                        ) {
                            AppIconAvatar(
                                packageName = app.packageName,
                                contentDescription = app.title,
                                size = 28.dp
                            )
                            Column {
                                Text(
                                    text = app.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = app.packageName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(
                            onClick = { onTogglePin(app.packageName, app.title) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PushPin,
                                contentDescription = "Pin app to sidebar rail",
                                tint = if (isPinned) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(dimens.iconSm)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Add or Hide Installed Apps Modal with Real App Icons (Addendum 4.1).
 */
@Composable
private fun AddOrHideAppsModal(
    candidates: List<InstalledAppCandidate>,
    allGames: List<GameEntity>,
    onToggleApp: (InstalledAppCandidate, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    var filterQuery by remember { mutableStateOf("") }
    val visibleSet = allGames.filter { !it.isHidden }.map { it.packageName }.toSet()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.scrim)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        GlassPanel(
            modifier = Modifier
                .width(540.dp)
                .fillMaxHeight(0.88f)
                .clickable(enabled = false) {},
            shape = ArenaTheme.shapes.sheetShape
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(dimens.lg),
                verticalArrangement = Arrangement.spacedBy(dimens.sm)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.empty_add_apps_btn),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.textSecondary)
                    }
                }

                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    placeholder = { Text(stringResource(R.string.windows_search_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                val list = candidates.filter {
                    filterQuery.isBlank() ||
                        it.title.contains(filterQuery, ignoreCase = true) ||
                        it.packageName.contains(filterQuery, ignoreCase = true)
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(dimens.xs)
                ) {
                    items(list, key = { it.packageName }) { app ->
                        val checked = app.packageName in visibleSet
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ArenaTheme.shapes.dropdownRowShape)
                                .clickable { onToggleApp(app, !checked) }
                                .padding(vertical = dimens.xs, horizontal = dimens.xs),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(dimens.md),
                                modifier = Modifier.weight(1f)
                            ) {
                                AppIconAvatar(
                                    packageName = app.packageName,
                                    contentDescription = app.title,
                                    size = dimens.listAppIconSize
                                )
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(dimens.xs)
                                    ) {
                                        Text(app.title, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                        if (app.isGameCategory) {
                                            ArenaChipTag(text = "GAME")
                                        }
                                    }
                                    Text(app.packageName, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                }
                            }
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onToggleApp(app, it) }
                            )
                        }
                        GlassInsetDivider()
                    }
                }
            }
        }
    }
}

/**
 * Toolbox & Playtime Telemetry Modal (Part 1.11 & 1.12).
 */
@Composable
private fun ArenaToolboxModal(
    games: List<GameEntity>,
    recentSessions: List<SessionEntity>,
    noteText: String,
    onNoteTextChange: (String) -> Unit,
    stopwatchSeconds: Long,
    stopwatchRunning: Boolean,
    onToggleStopwatch: () -> Unit,
    onResetStopwatch: () -> Unit,
    lastMemoryReport: MemoryBoostReport?,
    onRunMemoryBoost: () -> Unit,
    latencyEndpoint: String,
    currentLatencyMs: Int?,
    onRunLatencyProbe: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    var selectedTab by remember { mutableStateOf(0) }
    var endpointDraft by remember(latencyEndpoint) { mutableStateOf(latencyEndpoint) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.scrim)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        GlassPanel(
            modifier = Modifier
                .width(640.dp)
                .fillMaxHeight(0.88f)
                .clickable(enabled = false) {},
            shape = ArenaTheme.shapes.sheetShape
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(dimens.lg),
                verticalArrangement = Arrangement.spacedBy(dimens.sm)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.tools_sheet_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close toolbox", tint = colors.textSecondary)
                    }
                }

                // Tab bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(dimens.xs)
                ) {
                    listOf(
                        R.string.tool_tab_stats,
                        R.string.tool_tab_notes,
                        R.string.tool_tab_timer,
                        R.string.tool_tab_memory,
                        R.string.tool_tab_latency
                    ).forEachIndexed { idx, resId ->
                        val active = selectedTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(ArenaTheme.shapes.buttonShape)
                                .background(if (active) colors.accent else colors.surfaceElevated)
                                .clickable { selectedTab = idx }
                                .padding(vertical = dimens.sm),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(resId),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) colors.onAccent else colors.textPrimary
                            )
                        }
                    }
                }

                GlassDivider()

                Box(modifier = Modifier.weight(1f)) {
                    when (selectedTab) {
                        0 -> {
                            val totalToday = games.sumOf { it.todayPlaytimeMinutes }
                            val total7d = games.sumOf { it.totalPlaytimeMinutes }
                            val maxMins = (games.maxOfOrNull { it.totalPlaytimeMinutes } ?: 1).coerceAtLeast(1)

                            LazyColumn(verticalArrangement = Arrangement.spacedBy(dimens.sm)) {
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(dimens.md)
                                    ) {
                                        FlatSurfaceCard(modifier = Modifier.weight(1f)) {
                                            Column(modifier = Modifier.padding(dimens.md)) {
                                                Text("TODAY PLAYTIME", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                                Text("${totalToday / 60}h ${totalToday % 60}m", style = MaterialTheme.typography.headlineSmall, color = colors.textPrimary)
                                            }
                                        }
                                        FlatSurfaceCard(modifier = Modifier.weight(1f)) {
                                            Column(modifier = Modifier.padding(dimens.md)) {
                                                Text("7-DAY / TOTAL", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                                Text("${total7d / 60}h ${total7d % 60}m", style = MaterialTheme.typography.headlineSmall, color = colors.textPrimary)
                                            }
                                        }
                                    }
                                }
                                items(games, key = { it.packageName }) { g ->
                                    val frac = (g.totalPlaytimeMinutes.toFloat() / maxMins.toFloat()).coerceIn(0.05f, 1f)
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(g.title, style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                                            Text("${g.totalPlaytimeMinutes} mins", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(8.dp)
                                                .clip(ArenaTheme.shapes.pillShape)
                                                .background(colors.gaugeTrack)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth(frac)
                                                    .fillMaxHeight()
                                                    .background(colors.gaugeFill)
                                            )
                                        }
                                    }
                                }
                                if (recentSessions.isNotEmpty()) {
                                    item {
                                        Spacer(modifier = Modifier.height(dimens.xs))
                                        Text("RECENT SESSIONS", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                    }
                                    items(recentSessions.take(8)) { s ->
                                        Text(
                                            text = "${s.gameTitle} • ${s.durationMinutes}m (${s.appliedProfileSummary})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.textSecondary
                                        )
                                    }
                                }
                            }
                        }
                        1 -> {
                            Column(verticalArrangement = Arrangement.spacedBy(dimens.sm)) {
                                Text(
                                    text = "Persistent in-game notes (also pinnable as a floating overlay from the sidebar):",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary
                                )
                                OutlinedTextField(
                                    value = noteText,
                                    onValueChange = onNoteTextChange,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        2 -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                val mins = stopwatchSeconds / 60
                                val secs = stopwatchSeconds % 60
                                Text(
                                    text = String.format(java.util.Locale.US, "%02d:%02d", mins, secs),
                                    style = MaterialTheme.typography.displaySmall,
                                    color = colors.textPrimary
                                )
                                Spacer(modifier = Modifier.height(dimens.md))
                                Row(horizontalArrangement = Arrangement.spacedBy(dimens.md)) {
                                    Button(
                                        onClick = onToggleStopwatch,
                                        shape = ArenaTheme.shapes.buttonShape,
                                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)
                                    ) {
                                        Text(if (stopwatchRunning) "Pause" else "Start")
                                    }
                                    OutlinedButton(
                                        onClick = onResetStopwatch,
                                        shape = ArenaTheme.shapes.buttonShape
                                    ) {
                                        Text("Reset")
                                    }
                                }
                            }
                        }
                        3 -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(dimens.md)
                            ) {
                                Text(
                                    text = "Force-stops cached background apps while protecting System UI, Shizuku, and your whitelisted packages.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textSecondary
                                )
                                Button(
                                    onClick = onRunMemoryBoost,
                                    shape = ArenaTheme.shapes.buttonShape,
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)
                                ) {
                                    Text(stringResource(R.string.memory_free_btn))
                                }
                                if (lastMemoryReport != null) {
                                    FlatSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                                        Column(
                                            modifier = Modifier.padding(dimens.md),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "Before Free-Up: ${lastMemoryReport.beforeAvailMb} MB available",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.textSecondary
                                            )
                                            Text(
                                                text = "After Free-Up: ${lastMemoryReport.afterAvailMb} MB available",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = colors.textPrimary
                                            )
                                            Text(
                                                text = "Background packages trimmed: ${lastMemoryReport.stoppedCount}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.textSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        4 -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(dimens.md)
                            ) {
                                Text(
                                    text = stringResource(R.string.latency_endpoint_label),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(dimens.sm),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = endpointDraft,
                                        onValueChange = { endpointDraft = it },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        onClick = { onRunLatencyProbe(endpointDraft) },
                                        shape = ArenaTheme.shapes.buttonShape,
                                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)
                                    ) {
                                        Text(stringResource(R.string.latency_probe_btn))
                                    }
                                }
                                Text(
                                    text = if (currentLatencyMs != null) {
                                        "Measured RTT to $endpointDraft: ${currentLatencyMs} ms"
                                    } else {
                                        "No probe run yet or host unreachable."
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
