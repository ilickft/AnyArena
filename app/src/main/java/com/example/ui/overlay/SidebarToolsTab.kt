package com.example.ui.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ArenaTheme

/** Live state and actions for the extra tools / widgets of the sidebar Tools tab (implemented by the controller). */
class SidebarExtras(
    val dndOn: Boolean = false,
    val torchOn: Boolean = false,
    val muted: Boolean = false,
    val showTouchesOn: Boolean = false,
    val batterySaverOn: Boolean = false,
    val brightness: Int = 128,
    val volume: Float = 0.5f,
    val onToggleDnd: () -> Unit = {},
    val onToggleTorch: () -> Unit = {},
    val onToggleMute: () -> Unit = {},
    val onToggleShowTouches: () -> Unit = {},
    val onToggleBatterySaver: () -> Unit = {},
    val onBrightness: (Int) -> Unit = {},
    val onVolume: (Float) -> Unit = {},
    val onMediaKey: (Int) -> Unit = {}
) {
    companion object {
        val EMPTY = SidebarExtras()
    }
}

/** Items the user can add to / remove from the Tools tab. Widgets render as full-width rows. */
private data class ToolCatalogItem(val id: String, val label: String, val icon: ImageVector, val isWidget: Boolean)

private val WIDGET_ITEMS = listOf(
    ToolCatalogItem("w_brightness", "Brightness", Icons.Default.BrightnessMedium, true),
    ToolCatalogItem("w_volume", "Volume", Icons.Default.VolumeUp, true),
    ToolCatalogItem("w_media", "Media controls", Icons.Default.MusicNote, true)
)

private val DEFAULT_LAYOUT = listOf(
    "add_to_arena", "network", "touch_guard", "windows", "notes", "stopwatch", "center_overlay",
    "rotation_lock", "dnd", "torch", "mute", "w_brightness", "w_volume"
)

private const val MIN_ITEMS = 7

/** Extra (non-profile) tool tiles: they act on the system through [SidebarExtras]. */
private fun extraTiles(extras: SidebarExtras): List<AssistantToolTileDef> = listOf(
    AssistantToolTileDef("dnd", "Do not disturb", Icons.Default.DoNotDisturbOn, true, extras.dndOn, onClick = extras.onToggleDnd),
    AssistantToolTileDef("torch", "Flashlight", Icons.Default.FlashlightOn, true, extras.torchOn, onClick = extras.onToggleTorch),
    AssistantToolTileDef("mute", "Mute", Icons.Default.VolumeOff, true, extras.muted, onClick = extras.onToggleMute),
    AssistantToolTileDef("show_touches", "Show touches", Icons.Default.TouchApp, true, extras.showTouchesOn, onClick = extras.onToggleShowTouches),
    AssistantToolTileDef("battery_saver", "Battery saver", Icons.Default.BatterySaver, true, extras.batterySaverOn, onClick = extras.onToggleBatterySaver)
)

/**
 * Tools tab: user-customisable tiles and widgets (brightness, volume, media controls).
 * "Customize" lets the user add / remove items (at least [MIN_ITEMS] stay active), like the Xiaomi / OPPO game bars.
 */
@Composable
internal fun SidebarToolsTab(
    baseTiles: List<AssistantToolTileDef>,
    extras: SidebarExtras,
    layoutCsv: String?,
    onSaveLayout: (String) -> Unit,
    onUnavailable: (String) -> Unit,
    onRequestCustomize: () -> Unit = {}
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    val tileById = (baseTiles + extraTiles(extras)).associateBy { it.id }
    val widgetById = WIDGET_ITEMS.associateBy { it.id }
    val enabledIds = (layoutCsv?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: DEFAULT_LAYOUT)
        .filter { it in tileById || it in widgetById }
        .distinct()

    run {
        val widgets = enabledIds.mapNotNull { widgetById[it] }
        val tiles = enabledIds.mapNotNull { tileById[it] } + AssistantToolTileDef(
            id = "customize",
            label = "Customize",
            icon = Icons.Default.Tune,
            isToggle = false,
            onClick = onRequestCustomize
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(dimens.xs)
        ) {
            items(widgets, key = { it.id }) { widget ->
                when (widget.id) {
                    "w_brightness" -> SliderWidget(Icons.Default.BrightnessMedium, "Brightness", extras.brightness / 255f) {
                        extras.onBrightness((it * 255f).toInt().coerceIn(10, 255))
                    }
                    "w_volume" -> SliderWidget(Icons.Default.VolumeUp, "Volume", extras.volume) { extras.onVolume(it) }
                    "w_media" -> MediaWidget(extras.onMediaKey)
                }
            }
            items(tiles.chunked(3), key = { row -> row.joinToString("|") { it.id } }) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(dimens.xs)
                ) {
                    row.forEach { tile ->
                        Box(modifier = Modifier.weight(1f)) {
                            AssistantGridTile(tile = tile, onUnavailableTap = onUnavailable)
                        }
                    }
                    repeat(3 - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = ArenaTheme.colors.textSecondary,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun CustomizeRow(
    ids: List<String>,
    tiles: Map<String, AssistantToolTileDef>,
    widgets: Map<String, ToolCatalogItem>,
    badgeAdd: Boolean,
    onTap: (String) -> Unit
) {
    val dimens = ArenaTheme.dimens
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(dimens.xs)) {
        ids.forEach { id ->
            val tile = tiles[id]?.copy(onClick = { onTap(id) })
                ?: widgets[id]?.let { w ->
                    AssistantToolTileDef(w.id, w.label, w.icon, isToggle = false, onClick = { onTap(id) })
                }
            Box(modifier = Modifier.weight(1f)) {
                if (tile != null) {
                    AssistantGridTile(tile = tile.copy(isOn = false), onUnavailableTap = {})
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(2.dp)
                            .size(20.dp)
                            .clip(ArenaTheme.shapes.pillShape)
                            .background(if (badgeAdd) Color(0xFF34C759) else Color(0xFFFF5A5F)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (badgeAdd) Icons.Default.Add else Icons.Default.Remove,
                            contentDescription = if (badgeAdd) "Add" else "Remove",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
        repeat(3 - ids.size) { Spacer(modifier = Modifier.weight(1f)) }
    }
}

@Composable
private fun SliderWidget(icon: ImageVector, label: String, initial: Float, onChange: (Float) -> Unit) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    var value by remember { mutableFloatStateOf(initial.coerceIn(0f, 1f)) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ArenaTheme.shapes.buttonShape)
            .background(colors.surface)
            .padding(horizontal = dimens.sm, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimens.sm)
    ) {
        Icon(icon, contentDescription = label, tint = colors.accent, modifier = Modifier.size(22.dp))
        Slider(
            value = value,
            onValueChange = {
                value = it
                onChange(it)
            },
            modifier = Modifier
                .weight(1f)
                .height(32.dp)
        )
    }
}

@Composable
private fun MediaWidget(onKey: (Int) -> Unit) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ArenaTheme.shapes.buttonShape)
            .background(colors.surface)
            .padding(horizontal = dimens.sm, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        IconButton(onClick = { onKey(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS) }) {
            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = colors.textPrimary)
        }
        IconButton(onClick = { onKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }) {
            Icon(Icons.Default.PlayArrow, contentDescription = "Play or pause", tint = colors.accent, modifier = Modifier.size(30.dp))
        }
        IconButton(onClick = { onKey(android.view.KeyEvent.KEYCODE_MEDIA_NEXT) }) {
            Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = colors.textPrimary)
        }
    }
}

/**
 * Full-screen Customize interface (like the OEM game bars): the current tools on the left, and on the right the
 * list of music controller, brightness, volume and basic tools to add. Needs at least [MIN_ITEMS] active items.
 */
@Composable
internal fun SidebarCustomizeScreen(
    baseTiles: List<AssistantToolTileDef>,
    extras: SidebarExtras,
    layoutCsv: String?,
    onSaveLayout: (String) -> Unit,
    onUnavailable: (String) -> Unit,
    onDone: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val tileById = (baseTiles + extraTiles(extras)).associateBy { it.id }
    val widgetById = WIDGET_ITEMS.associateBy { it.id }
    val enabledIds = (layoutCsv?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: DEFAULT_LAYOUT)
        .filter { it in tileById || it in widgetById }
        .distinct()
    val disabledIds = (tileById.keys + widgetById.keys).filter { it !in enabledIds }
    fun save(ids: List<String>) = onSaveLayout(ids.joinToString(","))

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(enabled = true, onClick = {})
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(dimens.lg),
            horizontalArrangement = Arrangement.spacedBy(dimens.lg)
        ) {
            // Left: current layout preview with remove badges
            Column(
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxHeight()
                    .clip(ArenaTheme.shapes.sheetShape)
                    .background(colors.surfaceGlass)
                    .padding(dimens.md),
                verticalArrangement = Arrangement.spacedBy(dimens.xs)
            ) {
                Text("Your toolbox (${enabledIds.size})", style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(dimens.xs)
                ) {
                    items(enabledIds.chunked(3), key = { "on_" + it.joinToString("|") }) { row ->
                        CustomizeRow(row, tileById, widgetById, badgeAdd = false) { id ->
                            if (enabledIds.size > MIN_ITEMS) save(enabledIds - id) else onUnavailable("Keep at least $MIN_ITEMS items")
                        }
                    }
                }
            }
            // Right: Customize page
            Column(
                modifier = Modifier
                    .weight(0.58f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(dimens.sm)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Customize", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
                        Text(
                            "Tap to add tools and widgets. You need at least $MIN_ITEMS items.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.7f)
                        )
                    }
                    Text(
                        text = "Done",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.onAccent,
                        modifier = Modifier
                            .clip(ArenaTheme.shapes.pillShape)
                            .background(colors.accent)
                            .clickable(onClick = onDone)
                            .padding(horizontal = dimens.xl, vertical = dimens.sm)
                    )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(dimens.xs)
                ) {
                    val widgetsToAdd = disabledIds.filter { it in widgetById }
                    val toolsToAdd = disabledIds.filter { it in tileById }
                    if (widgetsToAdd.isNotEmpty()) {
                        item { SectionLabel("Widgets") }
                        items(widgetsToAdd.chunked(3), key = { "w_" + it.joinToString("|") }) { row ->
                            CustomizeRow(row, tileById, widgetById, badgeAdd = true) { id -> save(enabledIds + id) }
                        }
                    }
                    if (toolsToAdd.isNotEmpty()) {
                        item { SectionLabel("Basic settings") }
                        items(toolsToAdd.chunked(3), key = { "t_" + it.joinToString("|") }) { row ->
                            CustomizeRow(row, tileById, widgetById, badgeAdd = true) { id -> save(enabledIds + id) }
                        }
                    }
                    if (widgetsToAdd.isEmpty() && toolsToAdd.isEmpty()) {
                        item { Text("Everything is already added.", color = Color.White.copy(alpha = 0.7f)) }
                    }
                }
            }
        }
    }
}
