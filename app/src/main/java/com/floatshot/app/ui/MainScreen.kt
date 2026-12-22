package com.floatshot.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.floatshot.app.ProjectionRequestActivity
import com.floatshot.app.R
import com.floatshot.app.data.CaptureMode
import com.floatshot.app.data.ImageFormat
import com.floatshot.app.data.Settings
import com.floatshot.app.data.ShotItem
import com.floatshot.app.service.FloatingService
import com.floatshot.app.ui.theme.FS
import kotlin.math.roundToInt

/** Acciones que la pantalla delega en la actividad (permisos, servicio, ajustes). */
class MainActions(
    val onPrimary: () -> Unit,
    val onGrantOverlay: () -> Unit,
    val onGrantNotifications: () -> Unit,
    val onGrantStorage: () -> Unit,
    val onUpdateSettings: ((Settings) -> Settings) -> Unit,
    val onOpenShot: (ShotItem) -> Unit,
)

/** Conecta el ViewModel, los permisos y el servicio con la pantalla. */
@Composable
fun MainRoute(viewModel: MainViewModel) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    // Al volver a la app (por ejemplo desde Ajustes tras dar un permiso) se vuelve a comprobar todo.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.onNotificationsAsked() }
    val storageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refresh() }

    val openOverlaySettings: () -> Unit = {
        val intent = Intent(
            android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        runCatching { context.startActivity(intent) }
    }
    val askNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val askStorage: () -> Unit = {
        storageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    val actions = MainActions(
        onPrimary = {
            when (primaryStep(state)) {
                PrimaryStep.Stop -> FloatingService.stop(context)
                PrimaryStep.Overlay -> openOverlaySettings()
                PrimaryStep.Notifications -> askNotifications()
                PrimaryStep.Storage -> askStorage()
                PrimaryStep.Start -> context.startActivity(
                    ProjectionRequestActivity.intent(context, goHome = true)
                )
            }
        },
        onGrantOverlay = openOverlaySettings,
        onGrantNotifications = askNotifications,
        onGrantStorage = askStorage,
        onUpdateSettings = { transform -> viewModel.updateSettings(transform) },
        onOpenShot = { item ->
            val view = Intent(Intent.ACTION_VIEW)
                .setDataAndType(item.uri, "image/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { context.startActivity(view) }
        },
    )

    MainScreen(state = state, settings = settings, actions = actions)
}

@Composable
fun MainScreen(state: MainUiState, settings: Settings, actions: MainActions) {
    val c = FS.colors
    val step = primaryStep(state)
    val running = state.running

    Box(
        Modifier
            .fillMaxSize()
            .background(c.bg)
    ) {
        // Resplandor de marca detrás del botón principal.
        Box(
            Modifier
                .fillMaxWidth()
                .height(480.dp)
                .drawBehind {
                    drawRect(
                        Brush.radialGradient(
                            colors = listOf(
                                c.accentA.copy(alpha = if (c.isDark) 0.30f else 0.16f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.30f),
                            radius = size.width * 0.95f
                        )
                    )
                }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            TopBar(running = running)
            Spacer(Modifier.height(12.dp))
            HeroButton(running = running, onClick = actions.onPrimary)
            Spacer(Modifier.height(4.dp))

            Crossfade(targetState = running, label = "heroText") { isRunning ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(
                            if (isRunning) R.string.hero_title_running else R.string.hero_title_idle
                        ),
                        color = c.textPrimary,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(
                            if (isRunning) R.string.hero_sub_running else R.string.hero_sub_idle
                        ),
                        color = c.textSecondary,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp, start = 8.dp, end = 8.dp)
                    )
                }
            }

            ActionButton(
                text = stringResource(
                    when (step) {
                        PrimaryStep.Stop -> R.string.cta_stop
                        PrimaryStep.Overlay -> R.string.cta_grant_overlay
                        PrimaryStep.Notifications -> R.string.cta_grant_notifications
                        PrimaryStep.Storage -> R.string.cta_grant_storage
                        PrimaryStep.Start -> R.string.cta_start
                    }
                ),
                onClick = actions.onPrimary,
                kind = if (step == PrimaryStep.Stop) ButtonKind.Danger else ButtonKind.Accent,
                modifier = Modifier.padding(top = 22.dp)
            )

            AnimatedVisibility(visible = step == PrimaryStep.Start) {
                TipRow(
                    text = stringResource(R.string.tip_projection),
                    modifier = Modifier.padding(top = 14.dp)
                )
            }

            val needsSetup = !state.overlayGranted ||
                (notificationsPermissionNeeded() && !state.notificationsGranted) ||
                (storagePermissionNeeded() && !state.storageGranted)
            AnimatedVisibility(visible = needsSetup && !running) {
                Column {
                    SectionHeader(stringResource(R.string.setup_title))
                    FSCard {
                        PermissionRow(
                            title = stringResource(R.string.setup_overlay_title),
                            description = stringResource(R.string.setup_overlay_desc),
                            granted = state.overlayGranted,
                            onAllow = actions.onGrantOverlay
                        )
                        if (notificationsPermissionNeeded()) {
                            PermissionRow(
                                title = stringResource(R.string.setup_notif_title),
                                description = stringResource(R.string.setup_notif_desc),
                                granted = state.notificationsGranted,
                                onAllow = actions.onGrantNotifications
                            )
                        }
                        if (storagePermissionNeeded()) {
                            PermissionRow(
                                title = stringResource(R.string.setup_storage_title),
                                description = stringResource(R.string.setup_storage_desc),
                                granted = state.storageGranted,
                                onAllow = actions.onGrantStorage
                            )
                        }
                    }
                }
            }

            SectionHeader(stringResource(R.string.modes_title))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ModeCard(
                    mode = CaptureMode.FULL,
                    title = stringResource(R.string.mode_full_title),
                    description = stringResource(R.string.mode_full_desc),
                    modifier = Modifier.weight(1f)
                )
                ModeCard(
                    mode = CaptureMode.SQUARE,
                    title = stringResource(R.string.mode_square_title),
                    description = stringResource(R.string.mode_square_desc),
                    modifier = Modifier.weight(1f)
                )
                ModeCard(
                    mode = CaptureMode.CIRCLE,
                    title = stringResource(R.string.mode_circle_title),
                    description = stringResource(R.string.mode_circle_desc),
                    modifier = Modifier.weight(1f)
                )
            }

            SectionHeader(stringResource(R.string.custom_title))
            CustomizeCard(settings = settings, onUpdate = actions.onUpdateSettings)

            SectionHeader(stringResource(R.string.recent_title))
            RecentShots(items = state.recent, onOpen = actions.onOpenShot)

            Footer(modifier = Modifier.padding(top = 32.dp, bottom = 28.dp))
        }
    }
}

@Composable
private fun CustomizeCard(settings: Settings, onUpdate: ((Settings) -> Settings) -> Unit) {
    val c = FS.colors
    FSCard {
        BubblePreview(sizeDp = settings.bubbleSizeDp, opacity = settings.bubbleOpacity)
        Spacer(Modifier.height(16.dp))

        SettingSlider(
            label = stringResource(R.string.custom_bubble_size),
            valueLabel = "${settings.bubbleSizeDp} dp",
            value = settings.bubbleSizeDp.toFloat(),
            range = Settings.MIN_BUBBLE_DP.toFloat()..Settings.MAX_BUBBLE_DP.toFloat(),
            onChange = { v -> onUpdate { it.copy(bubbleSizeDp = v.roundToInt()) } }
        )
        SettingSlider(
            label = stringResource(R.string.custom_bubble_opacity),
            valueLabel = "${(settings.bubbleOpacity * 100).roundToInt()}%",
            value = settings.bubbleOpacity,
            range = Settings.MIN_OPACITY..1f,
            onChange = { v -> onUpdate { it.copy(bubbleOpacity = v) } }
        )

        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.custom_format),
            color = c.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(8.dp))
        Segmented(
            options = listOf(stringResource(R.string.format_png), stringResource(R.string.format_jpg)),
            selected = settings.format.ordinal,
            onSelect = { index -> onUpdate { it.copy(format = ImageFormat.entries[index]) } }
        )
        Text(
            text = stringResource(R.string.custom_format_hint),
            color = c.textTertiary,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(top = 8.dp)
        )

        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(c.line)
        )
        Spacer(Modifier.height(10.dp))

        SwitchRow(
            title = stringResource(R.string.custom_sound),
            checked = settings.sound,
            onChange = { v -> onUpdate { it.copy(sound = v) } }
        )
        SwitchRow(
            title = stringResource(R.string.custom_haptics),
            checked = settings.haptics,
            onChange = { v -> onUpdate { it.copy(haptics = v) } }
        )
        SwitchRow(
            title = stringResource(R.string.custom_preview),
            checked = settings.showPreview,
            onChange = { v -> onUpdate { it.copy(showPreview = v) } }
        )
    }
}

@Composable
private fun RecentShots(items: List<ShotItem>, onOpen: (ShotItem) -> Unit) {
    val c = FS.colors
    if (items.isEmpty()) {
        FSCard {
            Text(
                text = stringResource(R.string.recent_empty_title),
                color = c.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(R.string.recent_empty_desc),
                color = c.textSecondary,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    } else {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(items, key = { it.uri.toString() }) { item ->
                ShotThumb(item = item, onClick = { onOpen(item) })
            }
        }
    }
}

@Composable
private fun Footer(modifier: Modifier = Modifier) {
    val c = FS.colors
    val version = rememberVersionName()
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = stringResource(R.string.footer_saved_in),
            color = c.textTertiary,
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
        if (version.isNotEmpty()) {
            Text(
                text = stringResource(R.string.footer_version, version),
                color = c.textTertiary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun rememberVersionName(): String {
    val context = LocalContext.current
    return remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }
}
