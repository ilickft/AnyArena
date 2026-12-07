package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.system.VideoAppItem
import com.example.ui.InstalledAppCandidate
import com.example.ui.components.AppIconAvatar
import com.example.ui.components.ArenaChipTag
import com.example.ui.components.FlatSurfaceCard
import com.example.ui.components.GlassInsetDivider
import com.example.ui.components.GlassPanel
import com.example.ui.theme.ArenaTheme
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/** Which launcher layout is on screen. Swipe up on the home screen for VIDEO, swipe down to return to GAME. */
enum class LauncherMode { GAME, VIDEO }

/** Header block that replaces the gauges in the top strip while the Video layout is shown. */
@Composable
internal fun VideoHubHeaderTitle(appCount: Int) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimens.sm)
    ) {
        Icon(
            imageVector = Icons.Default.SmartDisplay,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(dimens.iconMd)
        )
        Column {
            Text(
                text = "Video Hub",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            Text(
                text = if (appCount == 0) "Add your streaming apps" else "$appCount streaming apps • video toolbox",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary
            )
        }
    }
}

/** Carousel of streaming apps, same look as the game carousel. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VideoHubCarousel(
    apps: List<VideoAppItem>,
    onOpenApp: (VideoAppItem) -> Unit,
    onRemoveApp: (VideoAppItem) -> Unit,
    onAddApps: () -> Unit
) {
    val dimens = ArenaTheme.dimens
    if (apps.isEmpty()) {
        VideoHubEmptyCard(onClick = onAddApps)
        return
    }
    val pagerState = rememberPagerState(pageCount = { apps.size })
    val scope = rememberCoroutineScope()

    HorizontalPager(
        state = pagerState,
        pageSize = PageSize.Fixed(dimens.cardFocusedWidth),
        contentPadding = PaddingValues(horizontal = 160.dp),
        pageSpacing = dimens.lg,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("video_hub_carousel")
    ) { page ->
        val app = apps[page]
        val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
        val absOffset = pageOffset.absoluteValue.coerceIn(0f, 1.5f)
        val isFocused = page == pagerState.currentPage
        val scale by animateFloatAsState(
            targetValue = 1f - (absOffset * 0.14f).coerceAtMost(0.22f),
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "video_card_scale"
        )
        val alpha by animateFloatAsState(
            targetValue = 1f - (absOffset * 0.42f).coerceAtMost(0.60f),
            label = "video_card_alpha"
        )
        VideoAppCard(
            app = app,
            isFocused = isFocused,
            onSelect = { scope.launch { pagerState.animateScrollToPage(page) } },
            onOpen = { onOpenApp(app) },
            onRemove = { onRemoveApp(app) },
            modifier = Modifier
                .width(dimens.cardFocusedWidth)
                .height(dimens.cardFocusedHeight)
                .graphicsLayer {
                    cameraDistance = 16f * density
                    rotationY = (pageOffset * -14f).coerceIn(-22f, 22f)
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoAppCard(
    app: VideoAppItem,
    isFocused: Boolean,
    onSelect: () -> Unit,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    FlatSurfaceCard(
        modifier = modifier
            .combinedClickable(
                onClick = { if (isFocused) onOpen() else onSelect() },
                onLongClick = onRemove
            )
            .testTag("video_card_${app.packageName}"),
        shape = ArenaTheme.shapes.cardShape
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp),
                contentAlignment = Alignment.Center
            ) {
                AppIconAvatar(
                    packageName = app.packageName,
                    contentDescription = app.title,
                    size = dimens.cardAppIconSize
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(dimens.xs)
            ) {
                Icon(Icons.Default.Tune, contentDescription = "Remove from Video Hub", tint = colors.textSecondary)
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = dimens.md, vertical = dimens.sm),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = app.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Video toolbox on any screen",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(dimens.xs)) {
                        ArenaChipTag(text = "Record")
                        ArenaChipTag(text = "Cast")
                        ArenaChipTag(text = "+3")
                    }
                    Button(
                        onClick = onOpen,
                        shape = ArenaTheme.shapes.buttonShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = colors.onAccent
                        ),
                        contentPadding = PaddingValues(horizontal = dimens.md, vertical = dimens.xs),
                        modifier = Modifier.testTag("video_open_${app.packageName}")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(dimens.iconMd))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Open", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoHubEmptyCard(onClick: () -> Unit) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    FlatSurfaceCard(
        modifier = Modifier
            .width(dimens.cardFocusedWidth)
            .height(dimens.cardFocusedHeight)
            .clickable(onClick = onClick)
            .testTag("video_hub_empty_card"),
        shape = ArenaTheme.shapes.cardShape
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Default.Add, contentDescription = null, tint = colors.accent, modifier = Modifier.size(48.dp))
            Spacer(modifier = Modifier.height(dimens.sm))
            Text("Add video apps", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
            Text(
                "YouTube, Spotify, Netflix and more",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
    }
}

/** Picker that adds / removes streaming apps (same flow as adding games). */
@Composable
internal fun VideoAppsPickerModal(
    candidates: List<InstalledAppCandidate>,
    selectedPackages: Set<String>,
    onToggle: (InstalledAppCandidate, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    var query by remember { mutableStateOf("") }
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
                    Text("Video apps", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.textSecondary)
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search apps") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                val list = candidates
                    .filter { !it.isGameCategory }
                    .filter {
                        query.isBlank() ||
                            it.title.contains(query, ignoreCase = true) ||
                            it.packageName.contains(query, ignoreCase = true)
                    }
                    .sortedWith(compareByDescending<InstalledAppCandidate> { it.packageName in selectedPackages }.thenBy { it.title.lowercase() })
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(dimens.xs)
                ) {
                    items(list, key = { it.packageName }) { app ->
                        val checked = app.packageName in selectedPackages
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ArenaTheme.shapes.dropdownRowShape)
                                .clickable { onToggle(app, !checked) }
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
                                    Text(app.title, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                    Text(app.packageName, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                                }
                            }
                            Checkbox(checked = checked, onCheckedChange = { onToggle(app, it) })
                        }
                        GlassInsetDivider()
                    }
                }
            }
        }
    }
}
