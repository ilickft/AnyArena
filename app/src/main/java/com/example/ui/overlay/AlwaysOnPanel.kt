package com.example.ui.overlay

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.GameEntity
import com.example.ui.InstalledAppCandidate
import com.example.ui.components.AppIconAvatar
import com.example.ui.components.GlassInsetDivider
import com.example.ui.components.GlassPanel
import com.example.ui.theme.ArenaTheme

/** What the always-on sidebar is showing for the current foreground app. */
enum class AlwaysOnMode { HIDDEN, GENERAL, VIDEO }

/** Everything the always-on panel can do; implemented by [AlwaysOnSidebarController]. */
class AlwaysOnActions(
    val onClose: () -> Unit,
    val onExited: () -> Unit,
    val onLaunchFloating: (pkg: String, title: String) -> Unit,
    val onTogglePin: (pkg: String, title: String, pin: Boolean) -> Unit,
    val onScreenshot: () -> Unit,
    val onToggleRecord: () -> Unit,
    val onCast: () -> Unit,
    val onScreenOffAudio: () -> Unit,
    val onSoundEffects: () -> Unit,
    val onFloatCurrent: () -> Unit,
    val onRotationLock: () -> Unit,
    val onFreeMemory: () -> Unit,
    val onOpenAnyArena: () -> Unit,
    val onBrightness: (Int) -> Unit,
    val onVolume: (Float) -> Unit
)

private data class ToolTile(
    val icon: ImageVector,
    val label: String,
    val active: Boolean = false,
    val onClick: () -> Unit
)

/**
 * Xiaomi-style Smart Toolbox: a tools card (generic Toolbox, or the Video toolbox for streaming apps)
 * next to a rail of quick floating-window apps. Used over every non-game app.
 */
@Composable
fun AlwaysOnSidebarOverlay(
    isOpen: Boolean,
    rightSide: Boolean,
    mode: AlwaysOnMode,
    currentAppTitle: String,
    pinned: List<GameEntity>,
    candidates: List<InstalledAppCandidate>,
    isRecording: Boolean,
    banner: String?,
    initialBrightness: Int,
    initialVolume: Float,
    actions: AlwaysOnActions
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val visibleState = remember { MutableTransitionState(false).apply { targetState = true } }
    visibleState.targetState = isOpen
    LaunchedEffect(visibleState.currentState, visibleState.isIdle, isOpen) {
        if (!isOpen && visibleState.isIdle && !visibleState.currentState) actions.onExited()
    }

    var showPicker by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.scrim.copy(alpha = 0.12f)) // light dim only: no blur outside games
            .clickable(onClick = actions.onClose)
            .testTag("always_on_sidebar_root")
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .align(if (rightSide) Alignment.CenterEnd else Alignment.CenterStart)
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(dimens.sm)
        ) {
            val portrait = maxHeight > maxWidth
            val railWidth = 68.dp
            val panelWidth = (maxWidth - railWidth - dimens.sm * 2 - 16.dp).coerceIn(240.dp, 360.dp)
            val heightFraction = if (portrait) 0.62f else 0.92f

            AnimatedVisibility(
                visibleState = visibleState,
                enter = slideInHorizontally(tween(260)) { if (rightSide) it else -it } + fadeIn(tween(200)),
                exit = slideOutHorizontally(tween(220)) { if (rightSide) it else -it } + fadeOut(tween(180))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxHeight(heightFraction)
                        .clickable(enabled = false) {},
                    horizontalArrangement = Arrangement.spacedBy(dimens.sm)
                ) {
                    val rail: @Composable () -> Unit = {
                        AppRail(
                            pinned = pinned,
                            onLaunch = { app -> actions.onLaunchFloating(app.packageName, app.title) },
                            onAdd = { showPicker = !showPicker },
                            pickerOpen = showPicker
                        )
                    }
                    val panel: @Composable () -> Unit = {
                        GlassPanel(
                            modifier = Modifier
                                .width(panelWidth)
                                .fillMaxHeight(),
                            shape = ArenaTheme.shapes.sheetShape
                        ) {
                            if (showPicker) {
                                FloatingAppsPicker(
                                    candidates = candidates,
                                    pinnedPackages = pinned.map { it.packageName }.toSet(),
                                    onToggle = actions.onTogglePin,
                                    onDone = { showPicker = false }
                                )
                            } else {
                                ToolsContent(
                                    mode = mode,
                                    currentAppTitle = currentAppTitle,
                                    isRecording = isRecording,
                                    banner = banner,
                                    initialBrightness = initialBrightness,
                                    initialVolume = initialVolume,
                                    actions = actions
                                )
                            }
                        }
                    }
                    // Non-video apps only get the floating-app rail; the tools card is for streaming apps.
                    val showTools = mode == AlwaysOnMode.VIDEO || showPicker
                    if (rightSide) {
                        if (showTools) panel()
                        rail()
                    } else {
                        rail()
                        if (showTools) panel()
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRail(
    pinned: List<GameEntity>,
    onLaunch: (GameEntity) -> Unit,
    onAdd: () -> Unit,
    pickerOpen: Boolean
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    GlassPanel(
        modifier = Modifier
            .width(68.dp)
            .fillMaxHeight(),
        shape = ArenaTheme.shapes.sheetShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = dimens.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(dimens.sm)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(dimens.sm)
            ) {
                pinned.forEach { app ->
                    Box(
                        modifier = Modifier
                            .clip(ArenaTheme.shapes.cardShape)
                            .clickable { onLaunch(app) }
                            .padding(2.dp)
                            .testTag("always_on_app_${app.packageName}")
                    ) {
                        AppIconAvatar(
                            packageName = app.packageName,
                            contentDescription = app.title,
                            size = 44.dp
                        )
                    }
                }
            }
            IconButton(
                onClick = onAdd,
                modifier = Modifier
                    .clip(ArenaTheme.shapes.pillShape)
                    .background(if (pickerOpen) colors.accent else colors.surfaceElevated)
                    .size(40.dp)
                    .testTag("always_on_add_apps")
            ) {
                Icon(
                    imageVector = if (pickerOpen) Icons.Default.Check else Icons.Default.Add,
                    contentDescription = "Edit floating apps",
                    tint = if (pickerOpen) colors.onAccent else colors.textPrimary
                )
            }
        }
    }
}

@Composable
private fun ToolsContent(
    mode: AlwaysOnMode,
    currentAppTitle: String,
    isRecording: Boolean,
    banner: String?,
    initialBrightness: Int,
    initialVolume: Float,
    actions: AlwaysOnActions
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val video = mode == AlwaysOnMode.VIDEO
    val tiles = if (video) {
        listOf(
            ToolTile(if (isRecording) Icons.Default.Stop else Icons.Default.FiberManualRecord, if (isRecording) "Stop" else "Record", isRecording, actions.onToggleRecord),
            ToolTile(Icons.Default.PhotoCamera, "Screenshot", false, actions.onScreenshot),
            ToolTile(Icons.Default.Cast, "Cast", false, actions.onCast),
            ToolTile(Icons.Default.Hearing, "Screen-off audio", false, actions.onScreenOffAudio),
            ToolTile(Icons.Default.PictureInPicture, "Floating", false, actions.onFloatCurrent),
            ToolTile(Icons.Default.ScreenRotation, "Rotation", false, actions.onRotationLock),
            ToolTile(Icons.Default.Memory, "Free memory", false, actions.onFreeMemory)
        )
    } else {
        listOf(
            ToolTile(Icons.Default.PhotoCamera, "Screenshot", false, actions.onScreenshot),
            ToolTile(if (isRecording) Icons.Default.Stop else Icons.Default.FiberManualRecord, if (isRecording) "Stop" else "Record", isRecording, actions.onToggleRecord),
            ToolTile(Icons.Default.Memory, "Free memory", false, actions.onFreeMemory),
            ToolTile(Icons.Default.PictureInPicture, "Floating", false, actions.onFloatCurrent),
            ToolTile(Icons.Default.ScreenRotation, "Rotation", false, actions.onRotationLock),
            ToolTile(Icons.Default.Cast, "Cast", false, actions.onCast)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(dimens.md),
        verticalArrangement = Arrangement.spacedBy(dimens.sm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (video) "Video toolbox" else "Toolbox",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                if (currentAppTitle.isNotBlank()) {
                    Text(
                        text = currentAppTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = actions.onOpenAnyArena) {
                Icon(Icons.Default.Settings, contentDescription = "Open AnyArena", tint = colors.textSecondary)
            }
        }

        tiles.chunked(3).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(dimens.sm)
            ) {
                row.forEach { tile -> ToolTileView(tile, Modifier.weight(1f)) }
                repeat(3 - row.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
        }

        if (video) {
            GlassInsetDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(dimens.sm)
            ) {
                ToolTileView(
                    ToolTile(Icons.Default.GraphicEq, "Sound effects", true, actions.onSoundEffects),
                    Modifier.weight(1f)
                )
                ToolTileView(
                    ToolTile(Icons.Default.SportsEsports, "AnyArena", false, actions.onOpenAnyArena),
                    Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.weight(1f))
            }

            var brightness by remember { mutableFloatStateOf(initialBrightness / 255f) }
            var volume by remember { mutableFloatStateOf(initialVolume) }
            SliderRow(
                icon = Icons.Default.BrightnessMedium,
                value = brightness,
                onChange = { brightness = it },
                onFinished = { actions.onBrightness((brightness * 255f).toInt().coerceIn(10, 255)) }
            )
            SliderRow(
                icon = Icons.Default.VolumeUp,
                value = volume,
                onChange = {
                    volume = it
                    actions.onVolume(it)
                },
                onFinished = {}
            )
        }

        if (!banner.isNullOrBlank()) {
            Text(
                text = banner,
                style = MaterialTheme.typography.labelMedium,
                color = colors.accent,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ToolTileView(tile: ToolTile, modifier: Modifier = Modifier) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    Column(
        modifier = modifier
            .clip(ArenaTheme.shapes.cardShape)
            .background(colors.surfaceElevated)
            .clickable(onClick = tile.onClick)
            .padding(vertical = dimens.sm, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = tile.icon,
            contentDescription = null,
            tint = if (tile.active) colors.accent else colors.textPrimary,
            modifier = Modifier.size(dimens.iconMd)
        )
        Text(
            text = tile.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (tile.active) colors.accent else colors.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SliderRow(
    icon: ImageVector,
    value: Float,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit
) {
    val colors = ArenaTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(20.dp))
        Slider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            modifier = Modifier
                .weight(1f)
                .height(28.dp)
        )
    }
}

@Composable
private fun FloatingAppsPicker(
    candidates: List<InstalledAppCandidate>,
    pinnedPackages: Set<String>,
    onToggle: (String, String, Boolean) -> Unit,
    onDone: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(dimens.md),
        verticalArrangement = Arrangement.spacedBy(dimens.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Floating apps", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                Text("Add as many apps as you like", style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            }
            IconButton(onClick = {
                searching = !searching
                if (!searching) query = ""
            }) {
                Icon(Icons.Default.Search, contentDescription = "Search apps", tint = if (searching) colors.accent else colors.textSecondary)
            }
            IconButton(onClick = onDone) {
                Icon(Icons.Default.Check, contentDescription = "Done", tint = colors.accent)
            }
        }
        if (searching) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search apps") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        val list = candidates
            .filter { !it.isGameCategory }
            .filter { query.isBlank() || it.title.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true) }
            .sortedWith(compareByDescending<InstalledAppCandidate> { it.packageName in pinnedPackages }.thenBy { it.title.lowercase() })
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(list, key = { it.packageName }) { app ->
                val checked = app.packageName in pinnedPackages
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ArenaTheme.shapes.dropdownRowShape)
                        .clickable { onToggle(app.packageName, app.title, !checked) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(dimens.sm)
                ) {
                    AppIconAvatar(packageName = app.packageName, contentDescription = app.title, size = 34.dp)
                    Text(
                        text = app.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Checkbox(checked = checked, onCheckedChange = { onToggle(app.packageName, app.title, it) })
                }
            }
        }
    }
}
