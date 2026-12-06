package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.system.BootstrapProgressStep
import com.example.system.PermissionItemId
import com.example.system.PermissionItemStatus
import com.example.system.ShizukuConnectionState
import com.example.ui.components.AnyArenaLogoMark
import com.example.ui.components.ArenaChipTag
import com.example.ui.components.ArenaIllustrationType
import com.example.ui.components.ArenaVectorIllustration
import com.example.ui.components.FlatSurfaceCard
import com.example.ui.components.GlassDivider
import com.example.ui.components.GlassInsetDivider
import com.example.ui.theme.ArenaTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Cold-start Launch Animation (Part 3.4 & Addendum 5B):
 * Plays on flat pure black background (#000000 in dark, flat light in light).
 */
@Composable
fun ColdStartIntroScreen(
    launchAnimationEnabled: Boolean,
    reduceMotion: Boolean,
    verificationStatusText: String = "",
    onFinished: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    val ringProgress = remember { Animatable(if (!launchAnimationEnabled || reduceMotion) 1f else 0f) }
    val chevronProgress = remember { Animatable(if (!launchAnimationEnabled || reduceMotion) 1f else 0f) }
    val wordmarkAlpha = remember { Animatable(0f) }
    val letterSpacingEm = remember { Animatable(0.38f) }

    LaunchedEffect(launchAnimationEnabled, reduceMotion) {
        if (!launchAnimationEnabled || reduceMotion) {
            wordmarkAlpha.animateTo(1f, tween(200))
            delay(50L)
            onFinished()
            return@LaunchedEffect
        }

        ringProgress.animateTo(1f, tween(420, easing = FastOutSlowInEasing))

        val chevronJob = launch {
            chevronProgress.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
        }
        delay(220L)
        val wordAlphaJob = launch {
            wordmarkAlpha.animateTo(1f, tween(380))
        }
        val spacingJob = launch {
            letterSpacingEm.animateTo(0.06f, tween(420, easing = FastOutSlowInEasing))
        }
        chevronJob.join()
        wordAlphaJob.join()
        spacingJob.join()
        delay(180L)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onFinished
            )
            .testTag("cold_start_intro_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(dimens.md)
        ) {
            AnyArenaLogoMark(
                modifier = Modifier
                    .size(dimens.heroMarkSize)
                    .graphicsLayer {
                        val scale = 0.88f + 0.12f * chevronProgress.value
                        scaleX = scale
                        scaleY = scale
                    },
                ringProgress = ringProgress.value,
                chevronProgress = chevronProgress.value
            )

            Text(
                text = stringResource(R.string.app_name).uppercase(),
                style = MaterialTheme.typography.displaySmall.copy(
                    letterSpacing = (letterSpacingEm.value * 16f).sp
                ),
                color = colors.textPrimary.copy(alpha = wordmarkAlpha.value)
            )

            Text(
                text = stringResource(R.string.brand_tagline),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary.copy(alpha = wordmarkAlpha.value)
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
                    color = colors.accent.copy(alpha = 0.85f)
                )
            }
            Text(
                text = stringResource(R.string.intro_skip_hint),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary.copy(alpha = 0.65f)
            )
        }
    }
}

/**
 * "Setting up permissions" Loading Screen (Part 1.2 & Addendum 5B):
 * Pure black background with a flat neutral surface card.
 */
@Composable
fun PermissionBootstrapLoadingScreen(
    steps: List<BootstrapProgressStep>
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(dimens.xl)
            .testTag("permission_bootstrap_loading_screen"),
        contentAlignment = Alignment.Center
    ) {
        FlatSurfaceCard(
            modifier = Modifier.width(520.dp),
            shape = ArenaTheme.shapes.sheetShape
        ) {
            Column(
                modifier = Modifier.padding(dimens.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(dimens.md)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(dimens.md)
                ) {
                    AnyArenaLogoMark(modifier = Modifier.size(42.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.bootstrap_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.textPrimary
                        )
                        Text(
                            text = stringResource(R.string.bootstrap_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                }

                GlassDivider()

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(dimens.sm)
                ) {
                    steps.forEach { step ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = step.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary
                            )
                            if (!step.checked) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(dimens.iconSm),
                                    strokeWidth = 2.dp,
                                    color = colors.accent
                                )
                            } else if (step.passed) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Passed",
                                    tint = colors.accent,
                                    modifier = Modifier.size(dimens.iconMd)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = "Needs manual grant",
                                    tint = colors.warning,
                                    modifier = Modifier.size(dimens.iconMd)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Permissions & Shizuku Start Help Page (Part 1.2 & Addendum 5B):
 * Displays ONLY the permissions that were verified as NOT granted during the boot animation.
 * Pure black background with grouped neutral surface cards (#212121 in dark, #FFFFFF in light).
 */
@Composable
fun PermissionsPageScreen(
    shizukuState: ShizukuConnectionState,
    permissions: List<PermissionItemStatus>,
    onRequestRuntimeNotification: () -> Unit,
    onAutoGrantWithShizuku: () -> Unit,
    onRefresh: () -> Unit,
    onContinueToHome: () -> Unit
) {
    val context = LocalContext.current
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Filter to show ONLY permissions that are NOT granted
    val missingPermissions = remember(permissions) {
        permissions.filter { !it.isGranted }
    }
    val allRequiredGranted = remember(permissions) {
        permissions.filter { it.isRequired }.all { it.isGranted }
    }

    // If the user grants the remaining permission(s) and returns, auto-advance to Home
    LaunchedEffect(permissions.isNotEmpty(), missingPermissions.size) {
        if (permissions.isNotEmpty() && missingPermissions.isEmpty()) {
            delay(350L)
            onContinueToHome()
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = dimens.lg, vertical = dimens.md)
            .testTag("permissions_page_screen"),
        horizontalArrangement = Arrangement.spacedBy(dimens.lg)
    ) {
        // Left Column: Shizuku Start Help & Auto-Grant Card on Flat Neutral Surface
        FlatSurfaceCard(
            modifier = Modifier
                .weight(0.42f)
                .fillMaxHeight(),
            shape = ArenaTheme.shapes.sheetShape
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(dimens.lg),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(dimens.sm)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(dimens.sm)
                    ) {
                        ArenaVectorIllustration(
                            type = if (shizukuState == ShizukuConnectionState.READY_BOUND) {
                                ArenaIllustrationType.ONBOARD_READY
                            } else {
                                ArenaIllustrationType.ONBOARD_SHIZUKU
                            },
                            modifier = Modifier.size(44.dp)
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.perm_page_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary
                            )
                            Text(
                                text = stringResource(R.string.perm_page_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                    }

                    GlassDivider()

                    Text(
                        text = stringResource(R.string.perm_shizuku_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary
                    )
                    Text(
                        text = when (shizukuState) {
                            ShizukuConnectionState.NOT_INSTALLED -> stringResource(R.string.perm_shizuku_missing)
                            ShizukuConnectionState.INSTALLED_NOT_RUNNING -> stringResource(R.string.perm_shizuku_stopped)
                            ShizukuConnectionState.RUNNING_PERMISSION_NEEDED -> stringResource(R.string.perm_shizuku_unapproved)
                            ShizukuConnectionState.READY_BOUND -> stringResource(R.string.perm_shizuku_ready)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )

                    Text(
                        text = stringResource(R.string.perm_shizuku_reboot_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(dimens.sm)
                    ) {
                        OutlinedButton(
                            onClick = { openWirelessDebuggingSettings(context) },
                            shape = ArenaTheme.shapes.buttonShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WifiTethering,
                                contentDescription = null,
                                modifier = Modifier.size(dimens.iconSm)
                            )
                            Spacer(modifier = Modifier.width(dimens.xs))
                            Text(
                                text = stringResource(R.string.perm_wireless_debug_btn),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }

                        if (shizukuState == ShizukuConnectionState.RUNNING_PERMISSION_NEEDED ||
                            shizukuState == ShizukuConnectionState.READY_BOUND
                        ) {
                            Button(
                                onClick = onAutoGrantWithShizuku,
                                shape = ArenaTheme.shapes.buttonShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.accent,
                                    contentColor = colors.onAccent
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Terminal,
                                    contentDescription = null,
                                    modifier = Modifier.size(dimens.iconSm)
                                )
                                Spacer(modifier = Modifier.width(dimens.xs))
                                Text(
                                    text = stringResource(R.string.perm_auto_grant_now),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(dimens.xs)) {
                    Button(
                        onClick = onContinueToHome,
                        shape = ArenaTheme.shapes.buttonShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (allRequiredGranted) colors.accent else colors.surfaceElevated,
                            contentColor = if (allRequiredGranted) colors.onAccent else colors.textPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("permissions_continue_button")
                    ) {
                        Text(
                            text = if (missingPermissions.isEmpty() || allRequiredGranted) {
                                stringResource(R.string.perm_continue)
                            } else {
                                stringResource(R.string.perm_read_only_mode)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Right Column: Live Ungranted Permission Rows on Flat Neutral Surface
        FlatSurfaceCard(
            modifier = Modifier
                .weight(0.58f)
                .fillMaxHeight(),
            shape = ArenaTheme.shapes.sheetShape
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(dimens.md)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = dimens.xs),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (missingPermissions.isEmpty()) {
                            "ALL PERMISSIONS GRANTED"
                        } else {
                            "PERMISSIONS NOT GRANTED (${missingPermissions.size})"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textSecondary
                    )
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh permission status",
                            tint = colors.textSecondary
                        )
                    }
                }

                GlassDivider()

                if (missingPermissions.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(dimens.sm)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "All granted",
                                tint = colors.accent,
                                modifier = Modifier.size(dimens.iconLg)
                            )
                            Text(
                                text = "All permissions verified and granted.",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(dimens.xs)
                    ) {
                        items(missingPermissions, key = { it.id.name }) { item ->
                            PermissionItemRow(
                                item = item,
                                onGrantClick = {
                                    handlePermissionDeepLink(
                                        context = context,
                                        id = item.id,
                                        onRequestRuntimeNotification = onRequestRuntimeNotification,
                                        onRequestShizuku = onAutoGrantWithShizuku
                                    )
                                }
                            )
                            GlassInsetDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionItemRow(
    item: PermissionItemStatus,
    onGrantClick: () -> Unit
) {
    val colors = ArenaTheme.colors
    val dimens = ArenaTheme.dimens

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = dimens.sm, horizontal = dimens.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = dimens.md),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimens.sm)
            ) {
                Text(
                    text = stringResource(item.titleRes),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary
                )
                ArenaChipTag(
                    text = when {
                        item.isGranted -> stringResource(R.string.perm_granted)
                        item.isRequired -> stringResource(R.string.perm_needed_required)
                        else -> stringResource(R.string.perm_needed_optional)
                    }
                )
            }
            Text(
                text = stringResource(item.descRes),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }

        if (item.isGranted) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = stringResource(R.string.perm_granted),
                tint = colors.accent,
                modifier = Modifier.size(dimens.iconLg)
            )
        } else {
            Button(
                onClick = onGrantClick,
                shape = ArenaTheme.shapes.buttonShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.surfaceElevated,
                    contentColor = colors.textPrimary
                ),
                modifier = Modifier.testTag("grant_btn_${item.id.name}")
            ) {
                Text(
                    text = stringResource(R.string.perm_grant_btn),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

private fun openWirelessDebuggingSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }.onFailure {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

private fun handlePermissionDeepLink(
    context: Context,
    id: PermissionItemId,
    onRequestRuntimeNotification: () -> Unit,
    onRequestShizuku: () -> Unit
) {
    val pkgUri = Uri.parse("package:${context.packageName}")
    when (id) {
        PermissionItemId.SHIZUKU -> {
            val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            if (launch != null) {
                context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                onRequestShizuku()
            }
        }
        PermissionItemId.NOTIFICATIONS -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                onRequestRuntimeNotification()
            } else {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }
            }
        }
        PermissionItemId.OVERLAY -> {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
        PermissionItemId.USAGE_STATS -> {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
        PermissionItemId.WRITE_SETTINGS -> {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkgUri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
        PermissionItemId.WRITE_SECURE_SETTINGS -> {
            onRequestShizuku()
        }
        PermissionItemId.DND_POLICY -> {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
        PermissionItemId.UNRESTRICTED_BATTERY -> {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }.onFailure {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }
            }
        }
    }
}
