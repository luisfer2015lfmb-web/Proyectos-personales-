package com.example.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import com.example.R
import com.example.cast.LocalNetworkPermissions
import com.example.data.ReceiverState
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetryStrip
import com.example.ui.components.toSpanishMessage
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.delay

@Composable
fun ReceiverScreen(
    receiverState: ReceiverState,
    isFullscreen: Boolean,
    onToggleFullscreen: (Boolean) -> Unit,
    onStartReceiver: () -> Unit,
    onStopReceiver: () -> Unit,
    onAttachSurface: (Surface?) -> Unit,
    onRequestKeyframe: () -> Unit,
    onToggleMute: (Boolean) -> Unit,
    onDisconnectSender: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current

    var fillViewport by remember { mutableStateOf(false) }
    var extraRotation by remember { mutableFloatStateOf(0f) }
    var showHud by remember { mutableStateOf(true) }
    var isMuted by remember { mutableStateOf(false) }
    var hasLocalNetPerm by remember {
        mutableStateOf(LocalNetworkPermissions.hasLocalNetworkPermission(context))
    }

    val localNetLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasLocalNetPerm = granted || LocalNetworkPermissions.hasLocalNetworkPermission(context)
        if (hasLocalNetPerm) {
            onStartReceiver()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasLocalNetPerm = LocalNetworkPermissions.hasLocalNetworkPermission(context)
    }

    val startReceiverChecked = {
        if (LocalNetworkPermissions.hasLocalNetworkPermission(context)) {
            hasLocalNetPerm = true
            onStartReceiver()
        } else {
            localNetLauncher.launch(LocalNetworkPermissions.PERMISSION_ACCESS_LOCAL_NETWORK)
        }
    }

    val isActive = receiverState is ReceiverState.Listening || receiverState is ReceiverState.Connected
    val isConnected = receiverState is ReceiverState.Connected

    // Keep screen awake while listening or mirroring
    DisposableEffect(isActive, view) {
        val oldKeepScreenOn = view.keepScreenOn
        if (isActive) {
            view.keepScreenOn = true
        }
        onDispose {
            view.keepScreenOn = oldKeepScreenOn
        }
    }

    // Manage system bars when in fullscreen viewer mode
    DisposableEffect(isFullscreen, view) {
        val window = (context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (isFullscreen) {
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Auto-hide HUD after 4 seconds during active video playback
    LaunchedEffect(isConnected, showHud) {
        if (isConnected && showHud) {
            delay(4000L)
            showHud = false
        }
    }

    // Automatically exit fullscreen if sender disconnects
    LaunchedEffect(isConnected) {
        if (!isConnected && isFullscreen) {
            onToggleFullscreen(false)
        }
    }

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_standby_waves)
    } else {
        null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when (receiverState) {
            is ReceiverState.Connected -> {
                // Zero-copy hardware SurfaceView video renderer
                val rotated = ((extraRotation.toInt() % 180) != 0)
                val videoW = (if (rotated) receiverState.videoHeight else receiverState.videoWidth)
                    .coerceAtLeast(1)
                val videoH = (if (rotated) receiverState.videoWidth else receiverState.videoHeight)
                    .coerceAtLeast(1)
                val videoAspect = videoW.toFloat() / videoH.toFloat()

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { showHud = !showHud },
                    contentAlignment = Alignment.Center,
                ) {
                    val containerAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 1f
                    val targetWidth = if (fillViewport) {
                        if (videoAspect > containerAspect) maxHeight * videoAspect else maxWidth
                    } else {
                        if (videoAspect > containerAspect) maxWidth else maxHeight * videoAspect
                    }
                    val targetHeight = if (fillViewport) {
                        if (videoAspect > containerAspect) maxHeight else maxWidth / videoAspect
                    } else {
                        if (videoAspect > containerAspect) maxWidth / videoAspect else maxHeight
                    }

                    AndroidView(
                        factory = { ctx ->
                            SurfaceView(ctx).apply {
                                holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(holder: SurfaceHolder) {
                                        onAttachSurface(holder.surface)
                                    }

                                    override fun surfaceChanged(
                                        holder: SurfaceHolder,
                                        format: Int,
                                        width: Int,
                                        height: Int,
                                    ) {
                                        onAttachSurface(holder.surface)
                                    }

                                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                                        onAttachSurface(null)
                                    }
                                })
                            }
                        },
                        modifier = Modifier
                            .size(width = targetWidth, height = targetHeight)
                            .graphicsLayer {
                                rotationZ = extraRotation
                            },
                    )
                }

                // Floating translucent studio HUD
                AnimatedVisibility(
                    visible = showHud,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .safeDrawingPadding(),
                    ) {
                        // Top bar HUD
                        Surface(
                            color = MaterialTheme.colorScheme.background.copy(alpha = 0.80f),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .fillMaxWidth()
                                .widthIn(max = 600.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                StatusPill(
                                    label = "EN VIVO",
                                    accent = MaterialTheme.colorScheme.secondary,
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    isPulsing = true,
                                )
                                Text(
                                    text = receiverState.senderName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                )
                                IconButton(
                                    onClick = onDisconnectSender,
                                    modifier = Modifier.testTag("receiver_disconnect_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.receiver_disconnect_cd),
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }

                        // Bottom controls + telemetry HUD
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .widthIn(max = 600.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            TelemetryStrip(
                                telemetry = receiverState.telemetry,
                                accentColor = MaterialTheme.colorScheme.secondary,
                                showLatency = false,
                            )

                            Surface(
                                color = MaterialTheme.colorScheme.background.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(
                                        onClick = { fillViewport = !fillViewport },
                                        modifier = Modifier.testTag("receiver_fit_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AspectRatio,
                                            contentDescription = stringResource(R.string.receiver_fit_cd),
                                            tint = if (fillViewport) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                        )
                                    }
                                    IconButton(
                                        onClick = { extraRotation = (extraRotation + 90f) % 360f },
                                        modifier = Modifier.testTag("receiver_rotate_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Rotate90DegreesCw,
                                            contentDescription = stringResource(R.string.receiver_rotate_cd),
                                            tint = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            val next = !isMuted
                                            isMuted = next
                                            onToggleMute(next)
                                        },
                                        modifier = Modifier.testTag("receiver_mute_button"),
                                    ) {
                                        Icon(
                                            imageVector = if (isMuted) {
                                                Icons.Rounded.VolumeOff
                                            } else {
                                                Icons.Rounded.VolumeUp
                                            },
                                            contentDescription = stringResource(R.string.receiver_mute_cd),
                                            tint = if (isMuted) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else if (receiverState.audioActive) {
                                                MaterialTheme.colorScheme.secondary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                        )
                                    }
                                    IconButton(
                                        onClick = onRequestKeyframe,
                                        modifier = Modifier.testTag("receiver_keyframe_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = stringResource(R.string.receiver_keyframe_cd),
                                            tint = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    IconButton(
                                        onClick = { onToggleFullscreen(!isFullscreen) },
                                        modifier = Modifier.testTag("receiver_fullscreen_button"),
                                    ) {
                                        Icon(
                                            imageVector = if (isFullscreen) {
                                                Icons.Rounded.FullscreenExit
                                            } else {
                                                Icons.Rounded.Fullscreen
                                            },
                                            contentDescription = stringResource(R.string.receiver_fullscreen_cd),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            is ReceiverState.Listening -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = R.drawable.img_standby_waves,
                        contentDescription = stringResource(R.string.cd_standby_waves),
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(0.65f),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.7f),
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.88f),
                                    ),
                                ),
                            ),
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 520.dp)
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        StatusPill(
                            label = stringResource(R.string.receiver_listening_badge),
                            accent = MaterialTheme.colorScheme.secondary,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.9f),
                            isPulsing = true,
                        )

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = receiverState.deviceName,
                                style = MaterialTheme.typography.displaySmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = stringResource(R.string.receiver_waiting_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }

                        // Connection info card (IP:Port + optional PIN)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.90f),
                            shape = MaterialTheme.shapes.large,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column {
                                        Text(
                                            text = stringResource(R.string.receiver_ip_label).uppercase(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        val addressText = if (receiverState.localIp != null) {
                                            "${receiverState.localIp}:${receiverState.port}"
                                        } else {
                                            stringResource(R.string.receiver_no_wifi)
                                        }
                                        Text(
                                            text = addressText,
                                            style = MaterialTheme.typography.titleLarge.copy(
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = MaterialTheme.colorScheme.secondary,
                                        )
                                    }
                                    if (receiverState.localIp != null) {
                                        val copiedFmt = stringResource(R.string.receiver_copied)
                                        IconButton(
                                            onClick = {
                                                val address = "${receiverState.localIp}:${receiverState.port}"
                                                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                                    as? ClipboardManager
                                                cb?.setPrimaryClip(ClipData.newPlainText("MirraCast IP", address))
                                                Toast.makeText(
                                                    context,
                                                    String.format(copiedFmt, address),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            },
                                            modifier = Modifier.testTag("receiver_copy_ip_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ContentCopy,
                                                contentDescription = stringResource(R.string.receiver_copy_cd),
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }

                                if (receiverState.pin != null) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(MaterialTheme.colorScheme.outline),
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Lock,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = stringResource(R.string.receiver_pin_label),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = receiverState.pin,
                                            style = MaterialTheme.typography.headlineSmall.copy(
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = MaterialTheme.colorScheme.tertiary,
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(MaterialTheme.colorScheme.outline),
                                )
                                Text(
                                    text = when {
                                        receiverState.nsdRegistered -> stringResource(R.string.receiver_nsd_ok)
                                        receiverState.nsdErrorCode != null -> stringResource(
                                            R.string.receiver_nsd_failed,
                                            receiverState.nsdErrorCode,
                                        )
                                        else -> stringResource(R.string.receiver_nsd_pending)
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = when {
                                        receiverState.nsdRegistered -> MaterialTheme.colorScheme.secondary
                                        receiverState.nsdErrorCode != null -> MaterialTheme.colorScheme.tertiary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }

                        if (!hasLocalNetPerm) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.local_net_perm_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = stringResource(R.string.local_net_perm_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                localNetLauncher.launch(
                                                    LocalNetworkPermissions.PERMISSION_ACCESS_LOCAL_NETWORK
                                                )
                                            },
                                            modifier = Modifier.testTag("receiver_allow_local_net_button"),
                                        ) {
                                            Text(stringResource(R.string.local_net_perm_allow))
                                        }
                                        OutlinedButton(
                                            onClick = { LocalNetworkPermissions.openAppDetailsSettings(context) },
                                            modifier = Modifier.testTag("receiver_open_settings_button"),
                                        ) {
                                            Text(stringResource(R.string.local_net_perm_settings))
                                        }
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = onStopReceiver,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .height(50.dp)
                                .widthIn(min = 180.dp)
                                .testTag("receiver_stop_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.StopCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.receiver_stop_button),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            is ReceiverState.Error, ReceiverState.Stopped -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = R.drawable.img_standby_waves,
                        contentDescription = stringResource(R.string.cd_standby_waves),
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(0.32f),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 480.dp)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(22.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
                            modifier = Modifier.size(72.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Tv,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.receiver_offline_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = if (receiverState is ReceiverState.Error) {
                                receiverState.errorType.toSpanishMessage()
                            } else {
                                stringResource(R.string.receiver_offline_desc)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (receiverState is ReceiverState.Error) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            textAlign = TextAlign.Center,
                        )

                        Spacer(Modifier.height(4.dp))

                        if (!hasLocalNetPerm) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.local_net_perm_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = stringResource(R.string.local_net_perm_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                localNetLauncher.launch(
                                                    LocalNetworkPermissions.PERMISSION_ACCESS_LOCAL_NETWORK
                                                )
                                            },
                                            modifier = Modifier.testTag("receiver_allow_local_net_offline_button"),
                                        ) {
                                            Text(stringResource(R.string.local_net_perm_allow))
                                        }
                                        OutlinedButton(
                                            onClick = { LocalNetworkPermissions.openAppDetailsSettings(context) },
                                            modifier = Modifier.testTag("receiver_open_settings_offline_button"),
                                        ) {
                                            Text(stringResource(R.string.local_net_perm_settings))
                                        }
                                    }
                                }
                            }
                        }

                        Button(
                            onClick = startReceiverChecked,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary,
                            ),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("receiver_start_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.receiver_start_button))
                        }
                    }
                }
            }
        }
    }
}
