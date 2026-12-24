package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.ViewSidebar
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.OwnHeaderMode
import com.example.data.RecordAudioSource
import com.example.data.RecorderMode
import com.example.data.ArenaAppSettings
import com.example.data.LibrarySortOrder
import com.example.data.LibraryViewMode
import com.example.data.ProfileEntity
import com.example.data.SystemRestoreSnapshot
import com.example.system.FeatureCapability
import com.example.system.FeatureKey
import com.example.system.ShizukuConnectionState
import com.example.ui.SettingsSubPage
import com.example.ui.components.AnyArenaLogoMark
import com.example.ui.components.ArenaChipTag
import com.example.ui.components.ArenaDropdownOption
import com.example.ui.components.FlatSurfaceCard
import com.example.ui.components.GlassAdvancedFlyoutTriggerRow
import com.example.ui.components.GlassDivider
import com.example.ui.components.GlassDropdownSelectRow
import com.example.ui.components.GlassDropdownToggleItem
import com.example.ui.components.GlassInsetDivider
import com.example.ui.overlay.SidebarStaticLayoutIllustration
import com.example.ui.theme.ArenaAccentSource
import com.example.ui.theme.ArenaBlurLevel
import com.example.ui.theme.ArenaCornerStep
import com.example.ui.theme.ArenaMotionSpeed
import com.example.ui.theme.ArenaPaletteSeeds
import com.example.ui.theme.ArenaTheme
import com.example.ui.theme.ArenaThemeMode

private data class SettingsTopicItem(
    val page: SettingsSubPage,
    val icon: ImageVector,
    val titleRes: Int,
    val subRes: Int
)

/**
 * Settings Root & 12 Dedicated Sub-Pages (Addendum 5A & 5B):
 * - Pure black (#000000) background in dark mode (or flat light in light mode).
 * - Grouped rows sit on the single flat neutral elevated surface (`FlatSurfaceCard`, #212121 in dark, #FFFFFF in light)
 *   with large radius (`sheetShape`) and inset dividers, nothing decorative, zero gradients, zero colored borders.
 * - Every choice row uses `GlassDropdownSelectRow` whose pill trigger fluidly stretches open into the 24dp glass platter.
 */
@Composable
fun ArenaSettingsScreen(
    currentSubPage: SettingsSubPage,
    onSelectSubPage: (SettingsSubPage) -> Unit,
    onNavigateBack: () -> Unit,
    settings: ArenaAppSettings,
    onUpdateSettings: ((ArenaAppSettings) -> ArenaAppSettings) -> Unit,
    globalProfile: ProfileEntity,
    onSaveGlobalProfile: (ProfileEntity) -> Unit,
    onResetAllGamesToGlobal: () -> Unit = {},
    shizukuState: ShizukuConnectionState,
    capabilities: Map<FeatureKey, FeatureCapability>,
    snapshot: SystemRestoreSnapshot,
    onReprobeCapabilities: () -> Unit,
    onOpenPermissionsBootstrap: () -> Unit,
    onRestoreNow: () -> Unit,
    onSetupFreeform: () -> Unit,
    backupJson: String,
    onExportJson: () -> Unit,
    onImportJson: (String) -> Unit
) {
    BackHandler {
        onNavigateBack()
    }

    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val motion = ArenaTheme.motion

    val topics = remember {
        listOf(
            SettingsTopicItem(SettingsSubPage.APPEARANCE, Icons.Default.Palette, R.string.set_appearance_title, R.string.set_appearance_sub),
            SettingsTopicItem(SettingsSubPage.LIBRARY, Icons.Default.SportsEsports, R.string.set_library_title, R.string.set_library_sub),
            SettingsTopicItem(SettingsSubPage.PERFORMANCE_DISPLAY, Icons.Default.Speed, R.string.set_perf_title, R.string.set_perf_sub),
            SettingsTopicItem(SettingsSubPage.SIDEBAR, Icons.Default.ViewSidebar, R.string.set_sidebar_title, R.string.set_sidebar_sub),
            SettingsTopicItem(SettingsSubPage.FLOATING_WINDOWS, Icons.Default.Window, R.string.set_windows_title, R.string.set_windows_sub),
            SettingsTopicItem(SettingsSubPage.HUD, Icons.Default.Speed, R.string.set_hud_title, R.string.set_hud_sub),
            SettingsTopicItem(SettingsSubPage.FOCUS, Icons.Default.CenterFocusStrong, R.string.set_focus_title, R.string.set_focus_sub),
            SettingsTopicItem(SettingsSubPage.CAPTURE, Icons.Default.CameraAlt, R.string.set_capture_title, R.string.set_capture_sub),
            SettingsTopicItem(SettingsSubPage.PRIVILEGED_ACCESS, Icons.Default.Terminal, R.string.set_privileged_title, R.string.set_privileged_sub),
            SettingsTopicItem(SettingsSubPage.ADVANCED, Icons.Default.Build, R.string.set_advanced_title, R.string.set_advanced_sub),
            SettingsTopicItem(SettingsSubPage.SAFETY_RESTORE, Icons.Default.Security, R.string.set_safety_title, R.string.set_safety_sub),
            SettingsTopicItem(SettingsSubPage.BACKUP, Icons.Default.Backup, R.string.set_backup_title, R.string.set_backup_sub),
            SettingsTopicItem(SettingsSubPage.ABOUT_LICENCES, Icons.Default.Info, R.string.set_about_title, R.string.set_about_sub)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = dimens.xl, vertical = dimens.sm)
            .testTag("arena_settings_screen")
    ) {
        // Slim Top Bar with Back Arrow on Pure Black Background
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimens.sm)
        ) {
            IconButton(
                onClick = onNavigateBack,
                modifier = Modifier.testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = colors.textPrimary
                )
            }
            val currentTitle = topics.firstOrNull { it.page == currentSubPage }?.let { stringResource(it.titleRes) }
                ?: stringResource(R.string.settings_title)
            Text(
                text = currentTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = colors.textPrimary
            )
        }

        Spacer(modifier = Modifier.height(dimens.xs))

        // Shared-Axis Horizontal Slide Transition between Root and Sub-Pages
        AnimatedContent(
            targetState = currentSubPage,
            transitionSpec = {
                val forward = targetState != SettingsSubPage.ROOT
                (slideInHorizontally(tween(motion.mediumMs)) { if (forward) it / 3 else -it / 3 } +
                    fadeIn(tween(motion.mediumMs))) togetherWith
                    (slideOutHorizontally(tween(motion.fastMs)) { if (forward) -it / 4 else it / 4 } +
                        fadeOut(tween(motion.fastMs)))
            },
            label = "settings_shared_axis",
            modifier = Modifier.fillMaxSize()
        ) { page ->
            when (page) {
                SettingsSubPage.ROOT -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(dimens.md)
                    ) {
                        item {
                            FlatSurfaceCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = ArenaTheme.shapes.sheetShape
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    topics.forEachIndexed { idx, topic ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .clickable { onSelectSubPage(topic.page) }
                                                .padding(horizontal = dimens.lg, vertical = dimens.md)
                                                .testTag("settings_topic_${topic.page.name}"),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(dimens.md),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(
                                                    imageVector = topic.icon,
                                                    contentDescription = null,
                                                    tint = colors.textPrimary,
                                                    modifier = Modifier.size(dimens.iconLg)
                                                )
                                                Column {
                                                    Text(
                                                        text = stringResource(topic.titleRes),
                                                        style = MaterialTheme.typography.titleMedium,
                                                        color = colors.textPrimary
                                                    )
                                                    Text(
                                                        text = stringResource(topic.subRes),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = colors.textSecondary
                                                    )
                                                }
                                            }
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                contentDescription = null,
                                                tint = colors.textSecondary
                                            )
                                        }
                                        if (idx < topics.lastIndex) {
                                            GlassInsetDivider()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsSubPage.APPEARANCE -> {
                    SettingsSubPageContainer {
                        GlassDropdownSelectRow(
                            title = "Theme Mode",
                            subtitle = "True black (#000000) in Dark mode, flat light in Light mode",
                            selectedValue = settings.themeMode,
                            options = listOf(
                                ArenaDropdownOption(ArenaThemeMode.DARK, "Dark (Pure Black)"),
                                ArenaDropdownOption(ArenaThemeMode.LIGHT, "Light"),
                                ArenaDropdownOption(ArenaThemeMode.SYSTEM, "System Default"),
                                ArenaDropdownOption(ArenaThemeMode.AMOLED, "AMOLED Black")
                            ),
                            onValueSelected = { mode -> onUpdateSettings { it.copy(themeMode = mode) } }
                        )
                        GlassInsetDivider()

                        GlassDropdownSelectRow(
                            title = "Accent Colour Source",
                            subtitle = "Used for switch on-state, Play button, selected item check & gauge fill",
                            selectedValue = settings.accentSource,
                            options = listOf(
                                ArenaDropdownOption(ArenaAccentSource.AMBIENT_COVER, "Default Cyan"),
                                ArenaDropdownOption(ArenaAccentSource.DYNAMIC_MATERIAL, "Material You Dynamic"),
                                ArenaDropdownOption(ArenaAccentSource.CUSTOM_SEED, "Custom Seed Palette")
                            ),
                            onValueSelected = { src -> onUpdateSettings { it.copy(accentSource = src) } }
                        )
                        GlassInsetDivider()

                        if (settings.accentSource == ArenaAccentSource.CUSTOM_SEED) {
                            GlassDropdownSelectRow(
                                title = "Custom Seed Palette",
                                selectedValue = settings.customSeedIndex,
                                options = ArenaPaletteSeeds.SeedNames.mapIndexed { idx, name ->
                                    ArenaDropdownOption(idx, name)
                                },
                                onValueSelected = { idx -> onUpdateSettings { it.copy(customSeedIndex = idx) } }
                            )
                            GlassInsetDivider()
                        }

                        GlassDropdownSelectRow(
                            title = "Dropdown & Sheet Glass Blur Level",
                            subtitle = "Applied to morphing dropdown platters, sheets, and sidebar panel",
                            selectedValue = settings.blurLevel,
                            options = listOf(
                                ArenaDropdownOption(ArenaBlurLevel.OFF, "Off (Opaque Surface)"),
                                ArenaDropdownOption(ArenaBlurLevel.LOW, "Low (8 dp)"),
                                ArenaDropdownOption(ArenaBlurLevel.MEDIUM, "Medium (16 dp)"),
                                ArenaDropdownOption(ArenaBlurLevel.HIGH, "High (26 dp)")
                            ),
                            onValueSelected = { lvl -> onUpdateSettings { it.copy(blurLevel = lvl) } }
                        )
                        GlassInsetDivider()
                        GlassDropdownToggleItem(
                            title = "Blur Behind All UI",
                            subtitle = "Frosted-glass blur underneath the launcher, settings and the always-on toolbox (Android 12+, uses the blur strength above). Off by default.",
                            checked = settings.blurEverywhere,
                            onCheckedChange = { on -> onUpdateSettings { it.copy(blurEverywhere = on) } }
                        )
                        GlassInsetDivider()

                        GlassAdvancedFlyoutTriggerRow(
                            title = stringResource(R.string.settings_advanced),
                            summary = "Corner roundness, animation speed & cold-start intro"
                        ) {
                            GlassDropdownSelectRow(
                                title = "Corner Roundness",
                                selectedValue = settings.cornerStep,
                                options = listOf(
                                    ArenaDropdownOption(ArenaCornerStep.SHARP, "Sharp"),
                                    ArenaDropdownOption(ArenaCornerStep.BALANCED, "Balanced"),
                                    ArenaDropdownOption(ArenaCornerStep.ROUNDED, "Rounded")
                                ),
                                onValueSelected = { step -> onUpdateSettings { it.copy(cornerStep = step) } }
                            )
                            GlassInsetDivider()
                            GlassDropdownSelectRow(
                                title = "Motion & Animation Speed",
                                selectedValue = settings.motionSpeed,
                                options = listOf(
                                    ArenaDropdownOption(ArenaMotionSpeed.OFF, "Off (Reduce Motion)"),
                                    ArenaDropdownOption(ArenaMotionSpeed.NORMAL, "Normal (Spring Morph)"),
                                    ArenaDropdownOption(ArenaMotionSpeed.RELAXED, "Relaxed")
                                ),
                                onValueSelected = { spd -> onUpdateSettings { it.copy(motionSpeed = spd) } }
                            )
                            GlassInsetDivider()
                            GlassDropdownToggleItem(
                                title = "Cold-Start Launch Animation",
                                checked = settings.launchAnimationEnabled,
                                onCheckedChange = { onUpdateSettings { s -> s.copy(launchAnimationEnabled = it) } }
                            )
                            GlassInsetDivider()
                            GlassDropdownToggleItem(
                                title = "Sound Effects",
                                checked = settings.soundEffectsEnabled,
                                onCheckedChange = { onUpdateSettings { s -> s.copy(soundEffectsEnabled = it) } }
                            )
                        }
                    }
                }

                SettingsSubPage.LIBRARY -> {
                    SettingsSubPageContainer {
                        GlassDropdownSelectRow(
                            title = "Default Library View",
                            subtitle = "3D perspective carousel, responsive grid, or compact list",
                            selectedValue = settings.viewMode,
                            options = listOf(
                                ArenaDropdownOption(LibraryViewMode.CAROUSEL, stringResource(R.string.view_carousel)),
                                ArenaDropdownOption(LibraryViewMode.GRID, stringResource(R.string.view_grid)),
                                ArenaDropdownOption(LibraryViewMode.LIST, stringResource(R.string.view_list))
                            ),
                            onValueSelected = { mode -> onUpdateSettings { it.copy(viewMode = mode) } }
                        )
                        GlassInsetDivider()

                        GlassDropdownSelectRow(
                            title = "Default Sort Order",
                            selectedValue = settings.sortOrder,
                            options = listOf(
                                ArenaDropdownOption(LibrarySortOrder.RECENT, stringResource(R.string.sort_recent)),
                                ArenaDropdownOption(LibrarySortOrder.PLAYTIME, stringResource(R.string.sort_playtime)),
                                ArenaDropdownOption(LibrarySortOrder.AZ, stringResource(R.string.sort_az)),
                                ArenaDropdownOption(LibrarySortOrder.MANUAL, stringResource(R.string.sort_manual))
                            ),
                            onValueSelected = { order -> onUpdateSettings { it.copy(sortOrder = order) } }
                        )
                    }
                }

                SettingsSubPage.PERFORMANCE_DISPLAY -> {
                    SettingsSubPageContainer {
                        val wmCap = capabilities[FeatureKey.WM_RESOLUTION_DENSITY]
                        GlassDropdownSelectRow(
                            title = "Global Resolution & Density",
                            subtitle = "Applied via Shizuku UserService (wm size / wm density) with crash-safe restore",
                            selectedValue = globalProfile.resolutionPreset,
                            options = listOf(
                                ArenaDropdownOption("OFF", stringResource(R.string.profile_res_off)),
                                ArenaDropdownOption("1440x3200@280", stringResource(R.string.profile_res_1440)),
                                ArenaDropdownOption("1080x2400@320", stringResource(R.string.profile_res_1080)),
                                ArenaDropdownOption("900x2000@260", stringResource(R.string.profile_res_900)),
                                ArenaDropdownOption("720x1600@240", stringResource(R.string.profile_res_720))
                            ),
                            enabled = wmCap?.available != false,
                            disabledReason = wmCap?.reason,
                            onValueSelected = { preset ->
                                onSaveGlobalProfile(globalProfile.copy(resolutionPreset = preset))
                            }
                        )
                        GlassInsetDivider()

                        val gameModeCap = capabilities[FeatureKey.ANDROID_GAME_MODE]
                        GlassDropdownSelectRow(
                            title = "Global Android Game Mode",
                            selectedValue = globalProfile.gameMode,
                            options = listOf(
                                ArenaDropdownOption(1, stringResource(R.string.perf_standard)),
                                ArenaDropdownOption(2, stringResource(R.string.perf_performance)),
                                ArenaDropdownOption(3, stringResource(R.string.perf_battery))
                            ),
                            enabled = gameModeCap?.available != false,
                            disabledReason = gameModeCap?.reason,
                            onValueSelected = { mode ->
                                onSaveGlobalProfile(globalProfile.copy(gameMode = mode))
                            }
                        )
                        GlassInsetDivider()

                        GlassAdvancedFlyoutTriggerRow(
                            title = stringResource(R.string.settings_advanced),
                            summary = "Global downscale factor, FPS cap & refresh-rate lock"
                        ) {
                            GlassDropdownSelectRow(
                                title = stringResource(R.string.profile_downscale_label),
                                selectedValue = globalProfile.downscaleFactor,
                                options = listOf(
                                    ArenaDropdownOption(1.0f, "100% (Native)"),
                                    ArenaDropdownOption(0.85f, "85%"),
                                    ArenaDropdownOption(0.75f, "75%"),
                                    ArenaDropdownOption(0.60f, "60%")
                                ),
                                onValueSelected = { f -> onSaveGlobalProfile(globalProfile.copy(downscaleFactor = f)) }
                            )
                            GlassInsetDivider()
                            GlassDropdownSelectRow(
                                title = stringResource(R.string.profile_fps_cap_label),
                                selectedValue = globalProfile.fpsCap,
                                options = listOf(
                                    ArenaDropdownOption(0, "Uncapped"),
                                    ArenaDropdownOption(60, "60 FPS"),
                                    ArenaDropdownOption(90, "90 FPS"),
                                    ArenaDropdownOption(120, "120 FPS")
                                ),
                                onValueSelected = { fps -> onSaveGlobalProfile(globalProfile.copy(fpsCap = fps)) }
                            )
                            GlassInsetDivider()
                            GlassDropdownSelectRow(
                                title = stringResource(R.string.profile_refresh_rate_label),
                                selectedValue = globalProfile.refreshRateLockHz,
                                options = listOf(
                                    ArenaDropdownOption(0, "Auto"),
                                    ArenaDropdownOption(60, "60 Hz"),
                                    ArenaDropdownOption(90, "90 Hz"),
                                    ArenaDropdownOption(120, "120 Hz")
                                ),
                                onValueSelected = { hz -> onSaveGlobalProfile(globalProfile.copy(refreshRateLockHz = hz)) }
                            )
                        }
                        GlassInsetDivider()

                        GlassDropdownToggleItem(
                            title = stringResource(R.string.profile_memory_toggle),
                            checked = globalProfile.freeMemoryOnLaunch,
                            onCheckedChange = { onSaveGlobalProfile(globalProfile.copy(freeMemoryOnLaunch = it)) }
                        )
                        GlassInsetDivider()

                        GlassDropdownToggleItem(
                            title = stringResource(R.string.profile_wifi_low_latency),
                            checked = globalProfile.wifiLowLatencyLock,
                            onCheckedChange = { onSaveGlobalProfile(globalProfile.copy(wifiLowLatencyLock = it)) }
                        )
                        GlassInsetDivider()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = dimens.lg, vertical = dimens.sm),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = dimens.sm)) {
                                Text(
                                    text = "Global Defaults Sync",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = "All apps use Global settings by default (Native resolution). Reset any app with custom overrides back to Global.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary
                                )
                            }
                            OutlinedButton(
                                onClick = onResetAllGamesToGlobal,
                                shape = ArenaTheme.shapes.buttonShape
                            ) {
                                Text("Use Global for All Apps")
                            }
                        }
                    }
                }

                SettingsSubPage.SIDEBAR -> {
                    SettingsSubPageContainer {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = dimens.lg, vertical = dimens.sm),
                            verticalArrangement = Arrangement.spacedBy(dimens.xs)
                        ) {
                            Text(
                                text = "In-Game Edge Handle & Game Assistant Layout",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "The sidebar handle exists only while a library game or its floating window is in the foreground. Swipe inward to open; long-press (~400ms) to drag and snap to either edge.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                            SidebarStaticLayoutIllustration(
                                rightSide = settings.sidebarRightSide,
                                handleYFraction = settings.sidebarHandleYFraction,
                                handleOpacity = settings.sidebarOpacity
                            )
                        }
                        GlassInsetDivider()

                        GlassDropdownToggleItem(
                            title = "Enable In-Game Edge Sidebar",
                            subtitle = "Show the edge handle while a library game is in the foreground",
                            checked = globalProfile.sidebarEnabled,
                            onCheckedChange = { onSaveGlobalProfile(globalProfile.copy(sidebarEnabled = it)) }
                        )
                        GlassInsetDivider()

                        GlassDropdownToggleItem(
                            title = "Always-on Sidebar",
                            subtitle = "Xiaomi-style toolbox handle over every non-game app and the home screen: quick tools plus a rail of floating-window apps.",
                            checked = settings.alwaysOnSidebarEnabled,
                            onCheckedChange = { on -> onUpdateSettings { it.copy(alwaysOnSidebarEnabled = on) } }
                        )
                        GlassInsetDivider()
                        GlassDropdownToggleItem(
                            title = "Video Toolbox for Streaming Apps",
                            subtitle = "Record, screenshot, cast, screen-off audio and sound effects while YouTube, Spotify and your Video Hub apps are open.",
                            checked = settings.alwaysOnVideoToolbox,
                            onCheckedChange = { on -> onUpdateSettings { it.copy(alwaysOnVideoToolbox = on) } }
                        )
                        GlassInsetDivider()

                        GlassDropdownToggleItem(
                            title = "Edge Gesture Guard",
                            subtitle = "Block the system back swipe over the sidebar handle and panel so swiping in does not go back. Off by default; applies the next time the handle or panel appears.",
                            checked = settings.edgeGestureGuard,
                            onCheckedChange = { on -> onUpdateSettings { it.copy(edgeGestureGuard = on) } }
                        )
                        GlassInsetDivider()
                        GlassDropdownSelectRow(
                            title = "Sidebar Screen Edge",
                            selectedValue = settings.sidebarRightSide,
                            options = listOf(
                                ArenaDropdownOption(true, "Right Edge"),
                                ArenaDropdownOption(false, "Left Edge")
                            ),
                            onValueSelected = { right ->
                                onUpdateSettings { it.copy(sidebarRightSide = right) }
                                onSaveGlobalProfile(globalProfile.copy(sidebarRightSide = right))
                            }
                        )
                        GlassInsetDivider()

                        Column(modifier = Modifier.padding(horizontal = dimens.lg, vertical = dimens.xs)) {
                            Text(
                                text = "Handle Vertical Position (${(settings.sidebarHandleYFraction * 100).toInt()}% of window height)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary
                            )
                            Slider(
                                value = settings.sidebarHandleYFraction,
                                onValueChange = { v ->
                                    onUpdateSettings { it.copy(sidebarHandleYFraction = v) }
                                    onSaveGlobalProfile(globalProfile.copy(sidebarHandleYFraction = v))
                                },
                                valueRange = 0.08f..0.85f
                            )
                        }
                        GlassInsetDivider()

                        Column(modifier = Modifier.padding(horizontal = dimens.lg, vertical = dimens.xs)) {
                            Text(
                                text = "Handle Height (${settings.sidebarHandleHeightDp} dp)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary
                            )
                            Slider(
                                value = settings.sidebarHandleHeightDp.toFloat(),
                                onValueChange = { v -> onUpdateSettings { it.copy(sidebarHandleHeightDp = v.toInt()) } },
                                valueRange = 56f..144f
                            )
                        }
                        GlassInsetDivider()

                        Column(modifier = Modifier.padding(horizontal = dimens.lg, vertical = dimens.xs)) {
                            Text(
                                text = "Handle Opacity (${(settings.sidebarOpacity * 100).toInt()}%)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary
                            )
                            Slider(
                                value = settings.sidebarOpacity,
                                onValueChange = { v -> onUpdateSettings { it.copy(sidebarOpacity = v) } },
                                valueRange = 0.25f..1.0f
                            )
                        }
                    }
                }

                SettingsSubPage.FLOATING_WINDOWS -> {
                    SettingsSubPageContainer {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = dimens.lg, vertical = dimens.sm),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = settings.floatingWindowMode.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                modifier = Modifier.weight(1f).padding(end = dimens.sm)
                            )
                            Button(
                                onClick = onSetupFreeform,
                                shape = ArenaTheme.shapes.buttonShape,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceElevated, contentColor = colors.textPrimary)
                            ) {
                                Text(stringResource(R.string.windows_enable_freeform))
                            }
                        }
                        GlassInsetDivider()

                        val context = LocalContext.current
                        val desktopModeOn = remember(context) {
                            com.example.system.DesktopModeDetector.isDesktopModeOn(context)
                        }
                        if (desktopModeOn) {
                            Text(
                                text = "Virtual display is unavailable while Force desktop mode is on. Turn off Force desktop mode in Developer options to use it.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.accent,
                                modifier = Modifier.padding(horizontal = dimens.lg, vertical = dimens.xs)
                            )
                        }
                        GlassDropdownSelectRow(
                            title = "Floating Window Mode",
                            subtitle = "Choose between farmerbb/Taskbar native freeform windows or an in-overlay Android VirtualDisplay container.",
                            selectedValue = settings.floatingWindowMode,
                            options = listOfNotNull(
                                ArenaDropdownOption(
                                    com.example.data.FloatingWindowMode.TASKBAR_FREEFORM,
                                    com.example.data.FloatingWindowMode.TASKBAR_FREEFORM.title,
                                    "Native Android Freeform (windowingMode=5) + saved bounds"
                                ),
                                if (desktopModeOn) null else ArenaDropdownOption(
                                    com.example.data.FloatingWindowMode.VIRTUAL_DISPLAY,
                                    com.example.data.FloatingWindowMode.VIRTUAL_DISPLAY.title,
                                    "In-overlay DisplayManager VirtualDisplay surface container"
                                )
                            ),
                            onValueSelected = { mode ->
                                onUpdateSettings { it.copy(floatingWindowMode = mode) }
                            }
                        )
                        GlassInsetDivider()

                        GlassDropdownSelectRow(
                            title = "Default Window Size Preset (Taskbar Sizes)",
                            subtitle = "Initial window geometry calculated from real display bounds minus status bar.",
                            selectedValue = settings.defaultWindowPresetName,
                            options = listOf(
                                ArenaDropdownOption("PORTRAIT_PANEL", "Left Portrait Panel (Default)"),
                                ArenaDropdownOption("STANDARD", "Standard (Centered 1/4 inset)"),
                                ArenaDropdownOption("LARGE", "Large (Centered 1/8 inset)"),
                                ArenaDropdownOption("MAXIMIZED", "Maximized"),
                                ArenaDropdownOption("LEFT_HALF", "Left half"),
                                ArenaDropdownOption("RIGHT_HALF", "Right half"),
                                ArenaDropdownOption("PHONE_SIZE", "Phone size (Auto orientation)")
                            ),
                            onValueSelected = { presetName ->
                                onUpdateSettings { it.copy(defaultWindowPresetName = presetName) }
                            }
                        )
                        GlassInsetDivider()

                        GlassDropdownSelectRow(
                            title = "AnyArena Window Header",
                            subtitle = "Slim header above freeform windows (size presets, move, minimize, close). Auto hides it when Android desktop mode already shows its own header.",
                            selectedValue = settings.ownHeaderMode,
                            options = listOf(
                                ArenaDropdownOption(OwnHeaderMode.AUTO, "Auto (hide in desktop mode)"),
                                ArenaDropdownOption(OwnHeaderMode.OFF, "Off (never show)"),
                                ArenaDropdownOption(OwnHeaderMode.ON, "On (always show)")
                            ),
                            onValueSelected = { mode ->
                                onUpdateSettings { it.copy(ownHeaderMode = mode) }
                            }
                        )
                        GlassInsetDivider()

                        GlassDropdownToggleItem(
                            title = "Remember Window Position",
                            subtitle = "Reopen each app's floating window where you left it.",
                            checked = settings.rememberWindowPosition,
                            onCheckedChange = { on -> onUpdateSettings { it.copy(rememberWindowPosition = on) } }
                        )
                        GlassInsetDivider()
                        GlassDropdownToggleItem(
                            title = "Remember Window Size",
                            subtitle = "Reopen each app's floating window at the size you left it. Independent of position.",
                            checked = settings.rememberWindowSize,
                            onCheckedChange = { on -> onUpdateSettings { it.copy(rememberWindowSize = on) } }
                        )
                        GlassInsetDivider()

                        GlassDropdownSelectRow(
                            title = "Maximum Open Floating Windows",
                            selectedValue = settings.maxFloatingWindows,
                            options = listOf(
                                ArenaDropdownOption(1, "1 Window"),
                                ArenaDropdownOption(2, "2 Windows"),
                                ArenaDropdownOption(3, "3 Windows (Default)"),
                                ArenaDropdownOption(4, "4 Windows")
                            ),
                            onValueSelected = { limit -> onUpdateSettings { it.copy(maxFloatingWindows = limit) } }
                        )
                        GlassInsetDivider()

                        GlassDropdownToggleItem(
                            title = "Close Floating Windows Automatically When Game Session Ends",
                            checked = settings.closeWindowsOnSessionEnd,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(closeWindowsOnSessionEnd = it) } }
                        )
                    }
                }

                SettingsSubPage.HUD -> {
                    SettingsSubPageContainer {
                        GlassDropdownToggleItem(
                            title = "Show In-Game Stats Overlay (HUD) by Default",
                            subtitle = "Off by default. Shown strictly in-game (never inside AnyArena); can also be toggled live from the In-Game Sidebar > Tools > System status.",
                            checked = globalProfile.hudEnabled,
                            onCheckedChange = { enabled ->
                                onSaveGlobalProfile(globalProfile.copy(hudEnabled = enabled))
                            }
                        )
                        GlassInsetDivider()

                        GlassDropdownSelectRow(
                            title = "In-Game Live HUD Layout",
                            selectedValue = settings.hudCompactLine,
                            options = listOf(
                                ArenaDropdownOption(true, "Single Compact Line"),
                                ArenaDropdownOption(false, "Detailed Telemetry Card")
                            ),
                            onValueSelected = { compact ->
                                onUpdateSettings { it.copy(hudCompactLine = compact) }
                                onSaveGlobalProfile(globalProfile.copy(hudCompactLine = compact))
                            }
                        )
                        GlassInsetDivider()

                        Column(modifier = Modifier.padding(horizontal = dimens.lg, vertical = dimens.xs)) {
                            Text(
                                text = "In-Game HUD Opacity (${(settings.hudOpacity * 100).toInt()}%)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary
                            )
                            Slider(
                                value = settings.hudOpacity,
                                onValueChange = { v -> onUpdateSettings { it.copy(hudOpacity = v) } },
                                valueRange = 0.25f..1.0f
                            )
                        }
                        GlassInsetDivider()

                        GlassDropdownSelectRow(
                            title = "Home Top Strip Gauge Style",
                            selectedValue = settings.gaugeBarStyle,
                            options = listOf(
                                ArenaDropdownOption(false, "Compact Rings"),
                                ArenaDropdownOption(true, "Horizontal Bars")
                            ),
                            onValueSelected = { bars -> onUpdateSettings { it.copy(gaugeBarStyle = bars) } }
                        )
                        GlassInsetDivider()

                        GlassDropdownSelectRow(
                            title = "Telemetry Sample Interval (<1% CPU)",
                            selectedValue = settings.hudSampleIntervalSec,
                            options = listOf(
                                ArenaDropdownOption(1, "Every 1 second"),
                                ArenaDropdownOption(2, "Every 2 seconds")
                            ),
                            onValueSelected = { sec -> onUpdateSettings { it.copy(hudSampleIntervalSec = sec) } }
                        )
                    }
                }

                SettingsSubPage.FOCUS -> {
                    SettingsSubPageContainer {
                        GlassDropdownToggleItem(
                            title = stringResource(R.string.profile_dnd_toggle),
                            checked = globalProfile.dndEnabled,
                            onCheckedChange = { onSaveGlobalProfile(globalProfile.copy(dndEnabled = it)) }
                        )
                        GlassInsetDivider()
                        GlassDropdownToggleItem(
                            title = stringResource(R.string.profile_headsup_toggle),
                            checked = globalProfile.suppressHeadsUp,
                            onCheckedChange = { onSaveGlobalProfile(globalProfile.copy(suppressHeadsUp = it)) }
                        )
                        GlassInsetDivider()
                        GlassDropdownSelectRow(
                            title = "Profile for apps without a choice",
                            subtitle = "Per-app: every app starts with its own profile. Global: apps follow the global profile until you change them. Saved across restarts.",
                            selectedValue = settings.defaultProfileGlobal,
                            options = listOf(
                                ArenaDropdownOption(false, "Per-app profile (default)"),
                                ArenaDropdownOption(true, "Global profile")
                            ),
                            onValueSelected = { v -> onUpdateSettings { it.copy(defaultProfileGlobal = v) } }
                        )
                        GlassInsetDivider()
                        GlassDropdownToggleItem(
                            title = stringResource(R.string.profile_rotation_toggle),
                            checked = globalProfile.rotationLockLandscape,
                            onCheckedChange = { onSaveGlobalProfile(globalProfile.copy(rotationLockLandscape = it)) }
                        )
                        GlassInsetDivider()
                        GlassDropdownToggleItem(
                            title = stringResource(R.string.profile_brightness_toggle),
                            checked = globalProfile.brightnessLock,
                            onCheckedChange = { onSaveGlobalProfile(globalProfile.copy(brightnessLock = it)) }
                        )
                        GlassInsetDivider()
                        GlassDropdownToggleItem(
                            title = stringResource(R.string.profile_touch_guard_toggle),
                            checked = globalProfile.touchGuardEdges,
                            onCheckedChange = { onSaveGlobalProfile(globalProfile.copy(touchGuardEdges = it)) }
                        )
                    }
                }

                SettingsSubPage.CAPTURE -> {
                    SettingsSubPageContainer {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = dimens.lg, vertical = dimens.sm),
                            verticalArrangement = Arrangement.spacedBy(dimens.xs)
                        ) {
                            Text("Capture Output Folder (videos go to Movies/AnyArena when this is the default)", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                            OutlinedTextField(
                                value = settings.captureFolderUri,
                                onValueChange = { v -> onUpdateSettings { it.copy(captureFolderUri = v) } },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        GlassInsetDivider()
                        Text(
                            text = "Screen recording",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(horizontal = dimens.lg, vertical = dimens.sm)
                        )
                        GlassDropdownSelectRow(
                            title = "Recorder engine",
                            subtitle = "Normal uses Android's screen capture (it can stop other recordings or screen shares). Scrcpy style records like adb does and never interrupts them; use it if Normal fails on your ROM.",
                            selectedValue = settings.recorderMode,
                            options = listOf(
                                ArenaDropdownOption(RecorderMode.NORMAL, "Normal"),
                                ArenaDropdownOption(RecorderMode.SCRCPY, "Scrcpy style (adb)")
                            ),
                            onValueSelected = { v -> onUpdateSettings { it.copy(recorderMode = v) } }
                        )
                        GlassInsetDivider()
                        GlassDropdownSelectRow(
                            title = "Frame rate",
                            selectedValue = settings.recFps,
                            options = listOf(30, 45, 60, 90, 120).map { ArenaDropdownOption(it, "$it fps") },
                            onValueSelected = { v -> onUpdateSettings { it.copy(recFps = v) } }
                        )
                        GlassInsetDivider()
                        GlassDropdownSelectRow(
                            title = "Bitrate",
                            selectedValue = settings.recBitrateMbps,
                            options = listOf(6, 10, 16, 24, 40).map { ArenaDropdownOption(it, "$it Mbps") },
                            onValueSelected = { v -> onUpdateSettings { it.copy(recBitrateMbps = v) } }
                        )
                        GlassInsetDivider()
                        GlassDropdownSelectRow(
                            title = "Resolution",
                            selectedValue = settings.recResolutionPercent,
                            options = listOf(
                                ArenaDropdownOption(100, "Native (100%)"),
                                ArenaDropdownOption(75, "75%"),
                                ArenaDropdownOption(50, "50%")
                            ),
                            onValueSelected = { v -> onUpdateSettings { it.copy(recResolutionPercent = v) } }
                        )
                        GlassInsetDivider()
                        GlassDropdownSelectRow(
                            title = "Sound source",
                            selectedValue = settings.recAudioSource,
                            options = listOf(
                                ArenaDropdownOption(RecordAudioSource.OFF, "No sound"),
                                ArenaDropdownOption(RecordAudioSource.SYSTEM, "System sound"),
                                ArenaDropdownOption(RecordAudioSource.MIC, "Microphone"),
                                ArenaDropdownOption(RecordAudioSource.BOTH, "System + microphone")
                            ),
                            onValueSelected = { v -> onUpdateSettings { it.copy(recAudioSource = v) } }
                        )
                        GlassInsetDivider()
                        GlassDropdownToggleItem(
                            title = "Include Capture Watermark Text",
                            checked = settings.captureWatermarkEnabled,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(captureWatermarkEnabled = it) } }
                        )
                        if (settings.captureWatermarkEnabled) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = dimens.lg, vertical = dimens.sm)
                            ) {
                                OutlinedTextField(
                                    value = settings.captureWatermark,
                                    onValueChange = { v -> onUpdateSettings { it.copy(captureWatermark = v) } },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                SettingsSubPage.PRIVILEGED_ACCESS -> {
                    SettingsSubPageContainer {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = dimens.lg, vertical = dimens.sm),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Shizuku UserService Status", style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                                Text(shizukuState.name, style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(dimens.sm)) {
                                OutlinedButton(onClick = onReprobeCapabilities, shape = ArenaTheme.shapes.buttonShape) {
                                    Text("Re-Probe Device")
                                }
                                Button(
                                    onClick = onOpenPermissionsBootstrap,
                                    shape = ArenaTheme.shapes.buttonShape,
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceElevated, contentColor = colors.textPrimary)
                                ) {
                                    Text("Permissions Page")
                                }
                            }
                        }

                        GlassDivider()
                        val capList = capabilities.values.toList()
                        capList.forEachIndexed { idx, cap ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = dimens.lg, vertical = dimens.sm),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = dimens.sm)) {
                                    Text(cap.key.title, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                    Text(
                                        text = cap.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                }
                                ArenaChipTag(
                                    text = if (cap.available) "READY" else "UNAVAILABLE"
                                )
                            }
                            if (idx < capList.lastIndex) {
                                GlassInsetDivider()
                            }
                        }
                    }
                }

                SettingsSubPage.ADVANCED -> {
                    SettingsSubPageContainer {
                        Text(
                            text = "Experimental",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(horizontal = dimens.lg, vertical = dimens.sm)
                        )
                        GlassDropdownToggleItem(
                            title = "Taskbar Freeform Workspace Hack (Transparent Trampoline)",
                            subtitle = "Uses Taskbar's invisible freeform trampoline activity so apps reliably spawn in floating freeform over games.",
                            checked = settings.taskbarFreeformHackEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateSettings { it.copy(taskbarFreeformHackEnabled = enabled) }
                            }
                        )
                        GlassInsetDivider()
                        Text(
                            text = "Virtual display windows stay disabled while Force desktop mode is on (Developer options).",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(horizontal = dimens.lg, vertical = dimens.sm)
                        )
                        GlassInsetDivider()
                        Text(
                            text = "Behaviors (previously always on)",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(horizontal = dimens.lg, vertical = dimens.sm)
                        )
                        GlassDropdownToggleItem(
                            title = "Apply Android Game Mode on launch",
                            subtitle = "Sends the profile's game mode, downscale factor and FPS cap to Android (device_config game_overlay / cmd game mode).",
                            checked = settings.applyGameModeOnLaunch,
                            onCheckedChange = { on -> onUpdateSettings { it.copy(applyGameModeOnLaunch = on) } }
                        )
                        GlassInsetDivider()
                        GlassDropdownToggleItem(
                            title = "Lock rotation to the game's orientation",
                            subtitle = "When auto-rotate is off, lock the display to the orientation the game asks for (fixes games rendering in the wrong rotation).",
                            checked = settings.lockRotationToGameOrientation,
                            onCheckedChange = { on -> onUpdateSettings { it.copy(lockRotationToGameOrientation = on) } }
                        )
                        GlassInsetDivider()
                        GlassDropdownToggleItem(
                            title = "Detect library games opened outside AnyArena",
                            subtitle = "Watches in the background and starts game mode and the sidebar when a library game is opened from another launcher.",
                            checked = settings.autoDetectLibraryGames,
                            onCheckedChange = { on -> onUpdateSettings { it.copy(autoDetectLibraryGames = on) } }
                        )
                        GlassInsetDivider()
                        if (settings.uiScaleUnlocked) {
                            Text(
                                text = "UI scale (power users)",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textSecondary,
                                modifier = Modifier.padding(horizontal = dimens.lg, vertical = dimens.sm)
                            )
                            GlassDropdownSelectRow(
                                title = "Overall UI scale",
                                subtitle = "Scales every AnyArena screen, overlay and floating window chrome. Normal is the default.",
                                selectedValue = settings.uiScale,
                                options = com.example.data.UiScaleMode.entries.map { ArenaDropdownOption(it, it.label) },
                                onValueSelected = { v -> onUpdateSettings { it.copy(uiScale = v) } }
                            )
                            GlassInsetDivider()
                            GlassDropdownToggleItem(
                                title = "Hide this section again",
                                subtitle = "Resets the scale to Normal and hides the section until unlocked again (tap the logo in About 7 times).",
                                checked = false,
                                onCheckedChange = { onUpdateSettings { it.copy(uiScaleUnlocked = false, uiScale = com.example.data.UiScaleMode.NORMAL) } }
                            )
                            GlassInsetDivider()
                        }
                        Text(
                            text = "Custom native display",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(horizontal = dimens.lg, vertical = dimens.sm)
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = dimens.lg, vertical = dimens.xs),
                            verticalArrangement = Arrangement.spacedBy(dimens.xs)
                        ) {
                            Text(
                                "What \"Native\" means for AnyArena. Leave 0 to let Android decide. Used when a game starts at native resolution and when the display is restored.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(dimens.sm)) {
                                OutlinedTextField(
                                    value = if (settings.nativeWidth > 0) settings.nativeWidth.toString() else "",
                                    onValueChange = { v -> onUpdateSettings { it.copy(nativeWidth = v.filter(Char::isDigit).take(5).toIntOrNull() ?: 0) } },
                                    label = { Text("Width px") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = if (settings.nativeHeight > 0) settings.nativeHeight.toString() else "",
                                    onValueChange = { v -> onUpdateSettings { it.copy(nativeHeight = v.filter(Char::isDigit).take(5).toIntOrNull() ?: 0) } },
                                    label = { Text("Height px") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = if (settings.nativeDensity > 0) settings.nativeDensity.toString() else "",
                                    onValueChange = { v -> onUpdateSettings { it.copy(nativeDensity = v.filter(Char::isDigit).take(4).toIntOrNull() ?: 0) } },
                                    label = { Text("Density dpi") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                SettingsSubPage.SAFETY_RESTORE -> {
                    SettingsSubPageContainer {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = dimens.lg, vertical = dimens.md),
                            verticalArrangement = Arrangement.spacedBy(dimens.sm)
                        ) {
                            Text(
                                text = "Crash-safe display & setting restoration. Before changing wm size, density, DND, or refresh rate, AnyArena records your original snapshot in DataStore.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = dimens.sm)) {
                                    Text(
                                        text = "Active Override Snapshot: ${if (snapshot.hasActiveOverride) "YES (${snapshot.activeGamePackage})" else "NONE (Clean)"}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = "Recorded wm size: ${snapshot.originalWmSizeOverride.ifBlank { "Physical native" }} • density: ${snapshot.originalWmDensityOverride.ifBlank { "Physical native" }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.textSecondary
                                    )
                                }
                                Button(
                                    onClick = onRestoreNow,
                                    shape = ArenaTheme.shapes.buttonShape,
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceElevated, contentColor = colors.textPrimary)
                                ) {
                                    Icon(Icons.Default.Restore, contentDescription = null)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.qs_restore_display))
                                }
                            }
                        }
                    }
                }

                SettingsSubPage.BACKUP -> {
                    var jsonInput by remember(backupJson) { mutableStateOf(backupJson) }
                    SettingsSubPageContainer {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = dimens.lg, vertical = dimens.md),
                            verticalArrangement = Arrangement.spacedBy(dimens.sm)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(dimens.sm)) {
                                Button(
                                    onClick = onExportJson,
                                    shape = ArenaTheme.shapes.buttonShape,
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceElevated, contentColor = colors.textPrimary)
                                ) {
                                    Text("Export Profiles to JSON")
                                }
                                OutlinedButton(
                                    onClick = { onImportJson(jsonInput) },
                                    shape = ArenaTheme.shapes.buttonShape
                                ) {
                                    Text("Import JSON")
                                }
                            }
                            OutlinedTextField(
                                value = jsonInput,
                                onValueChange = { jsonInput = it },
                                placeholder = { Text("Tap Export or paste profile backup JSON here...") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp)
                            )
                        }
                    }
                }

                SettingsSubPage.ABOUT_LICENCES -> {
                    SettingsSubPageContainer {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = dimens.lg, vertical = dimens.md),
                            verticalArrangement = Arrangement.spacedBy(dimens.sm)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(dimens.md)
                            ) {
                                var logoTaps by remember { mutableStateOf(0) }
                                val toastContext = androidx.compose.ui.platform.LocalContext.current
                                AnyArenaLogoMark(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(ArenaTheme.shapes.cardShape)
                                        .clickable {
                                            if (settings.uiScaleUnlocked) {
                                                android.widget.Toast.makeText(toastContext, "Developer options are already unlocked (Advanced)", android.widget.Toast.LENGTH_SHORT).show()
                                            } else {
                                                logoTaps++
                                                if (logoTaps >= 7) {
                                                    logoTaps = 0
                                                    onUpdateSettings { it.copy(uiScaleUnlocked = true) }
                                                    android.widget.Toast.makeText(toastContext, "Developer options unlocked: UI scale is now in Advanced", android.widget.Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }
                                )
                                Column {
                                    Text("AnyArena 1.6.1", style = MaterialTheme.typography.headlineSmall, color = colors.textPrimary)
                                    Text(
                                        "Landscape Game Hub, Shizuku UserService Display Engine & Floating Windows",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                            GlassDivider()
                            Text(
                                text = "Zero-Hook Guarantee: AnyArena never reads or writes game process memory, never injects input, and never draws crosshairs or gameplay filters. All privileges run strictly via Android shell commands through Shizuku UserService (AIDL) with reversible DataStore snapshots.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "Open Source Notices & Licences:",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "1. Taskbar (farmerbb/Taskbar) — Copyright 2016 Braden Farmer\n" +
                                    "Licensed under the Apache License, Version 2.0 (the \"License\"); you may not use this file except in compliance with the License. " +
                                    "You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0\n" +
                                    "Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an \"AS IS\" BASIS, " +
                                    "WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the specific language governing permissions and limitations under the License.\n" +
                                    "NOTICE & Modifications in AnyArena: Adapted freeform support check (hasFreeformSupport / canEnableFreeform), ActivityOptions freeform windowingMode=5 launch, and window preset bounds calculation into Kotlin/Coroutines for minSdk 30 with HiddenApiBypass reflection, Shizuku am task resize fallback, and custom window chrome.",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                            GlassInsetDivider()
                            Text(
                                text = "2. Shizuku API (Apache-2.0, RikkaApps) • 3. HiddenApiBypass (Apache-2.0, LSPosed) • 4. Bundled AOSP Roboto Font (Apache-2.0, Google) • 5. Jetpack Compose, Room, DataStore & Material 3 (Apache-2.0, Google) • Fluid trigger-to-platter dropdown morphing implemented independently in Jetpack Compose.",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Grouped Settings Container on the Flat Neutral Surface (`FlatSurfaceCard`, #212121 on pure black in dark,
 * #FFFFFF in light) with large radius (`sheetShape`) and inset dividers (Addendum 5B).
 */
@Composable
private fun SettingsSubPageContainer(
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        FlatSurfaceCard(
            modifier = Modifier.fillMaxWidth(),
            shape = ArenaTheme.shapes.sheetShape
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = ArenaTheme.dimens.xs),
                content = content
            )
        }
    }
}
