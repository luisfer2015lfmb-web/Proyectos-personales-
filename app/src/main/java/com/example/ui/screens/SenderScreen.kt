package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.BuildConfig
import com.example.R
import com.example.cast.DiagnosticReporter
import com.example.cast.LocalNetworkPermissions
import com.example.cast.NetworkUtils
import com.example.data.CastSettings
import com.example.data.DiscoveredReceiver
import com.example.data.RecentTarget
import com.example.data.SenderState
import com.example.data.StreamPreset
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetryStrip
import com.example.ui.components.formatUptime
import com.example.ui.components.toSpanishMessage
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun SenderScreen(
    settings: CastSettings,
    discoveredReceivers: List<DiscoveredReceiver>,
    isScanning: Boolean,
    senderState: SenderState,
    onStartDiscovery: () -> Unit,
    onStopDiscovery: () -> Unit,
    onSelectPreset: (StreamPreset) -> Unit,
    onToggleStreamAudio: (Boolean) -> Unit,
    onPrepareCast: (name: String, host: String, port: Int, pin: String) -> Unit,
    onProjectionResult: (resultCode: Int, data: android.content.Intent?) -> Unit,
    onCancelPermission: () -> Unit,
    onDismissError: () -> Unit,
    onStopSending: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    var manualIp by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf(settings.port.toString()) }
    var manualPin by remember { mutableStateOf("") }
    var manualError by remember { mutableStateOf<String?>(null) }
    var pinDialogReceiver by remember { mutableStateOf<DiscoveredReceiver?>(null) }
    var pinDialogValue by remember { mutableStateOf("") }
    var hasLocalNetPerm by remember {
        mutableStateOf(LocalNetworkPermissions.hasLocalNetworkPermission(context))
    }

    val invalidIpMsg = stringResource(R.string.sender_error_invalid_ip)
    val invalidPortMsg = stringResource(R.string.sender_error_invalid_port)

    val localNetLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasLocalNetPerm = granted || LocalNetworkPermissions.hasLocalNetworkPermission(context)
        if (hasLocalNetPerm) {
            onStartDiscovery()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val granted = LocalNetworkPermissions.hasLocalNetworkPermission(context)
        if (granted && !hasLocalNetPerm) {
            hasLocalNetPerm = true
            onStartDiscovery()
        } else {
            hasLocalNetPerm = granted
        }
    }

    DisposableEffect(Unit) {
        if (LocalNetworkPermissions.hasLocalNetworkPermission(context)) {
            onStartDiscovery()
        } else {
            localNetLauncher.launch(LocalNetworkPermissions.PERMISSION_ACCESS_LOCAL_NETWORK)
        }
        onDispose { onStopDiscovery() }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            onProjectionResult(result.resultCode, result.data)
        } else {
            onCancelPermission()
        }
    }

    val launchProjectionPrompt = remember(context) {
        {
            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
        }
    }

    val audioDeniedMsg = stringResource(R.string.sender_audio_permission_denied)
    val supportsInternalAudio = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        // Proceed with MediaProjection regardless; notification permission is optional for streaming itself
        launchProjectionPrompt()
    }

    val continueAfterAudioPermission = remember(context) {
        {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                launchProjectionPrompt()
            }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, audioDeniedMsg, Toast.LENGTH_SHORT).show()
        }
        continueAfterAudioPermission()
    }

    val initiateCast: (String, String, Int, String) -> Unit = { name, host, port, pin ->
        onPrepareCast(name, host, port, pin)
        if (supportsInternalAudio && settings.streamAudio &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            continueAfterAudioPermission()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.sender_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.sender_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (senderState is SenderState.Idle || senderState is SenderState.Error) {
                        IconButton(
                            onClick = onStartDiscovery,
                            modifier = Modifier.testTag("sender_refresh_button"),
                        ) {
                            if (isScanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.cd_refresh),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }

            // Android 17 Local Network permission banner
            item {
                AnimatedVisibility(visible = !hasLocalNetPerm) {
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
                                    modifier = Modifier.testTag("sender_allow_local_net_button"),
                                ) {
                                    Text(stringResource(R.string.local_net_perm_allow))
                                }
                                TextButton(
                                    onClick = { LocalNetworkPermissions.openAppDetailsSettings(context) },
                                    modifier = Modifier.testTag("sender_open_settings_button"),
                                ) {
                                    Text(stringResource(R.string.local_net_perm_settings))
                                }
                            }
                        }
                    }
                }
            }

            // Error Banner
            item {
                AnimatedVisibility(visible = senderState is SenderState.Error) {
                    val err = senderState as? SenderState.Error
                    if (err != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = err.errorType.toSpanishMessage(err.targetName),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        if (err.detail.isNotBlank()) {
                                            Text(
                                                text = err.detail,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    TextButton(
                                        onClick = onDismissError,
                                        modifier = Modifier.testTag("sender_dismiss_error_button"),
                                    ) {
                                        Text(stringResource(R.string.action_close))
                                    }
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(
                                        onClick = {
                                            val lastError = err.detail.ifBlank { err.errorType.name }
                                            val (report, _) = DiagnosticReporter.captureAndSave(
                                                context = context,
                                                appVersion = BuildConfig.VERSION_NAME,
                                                role = "Emisor",
                                                targetInfo = err.targetName.ifBlank { manualIp.ifBlank { "desconocido" } },
                                                lastError = lastError,
                                            )
                                            DiagnosticReporter.copyToClipboard(context, report)
                                        },
                                        modifier = Modifier.testTag("sender_copy_report_button"),
                                    ) {
                                        Text(stringResource(R.string.diag_copy_report))
                                    }
                                    TextButton(
                                        onClick = {
                                            val lastError = err.detail.ifBlank { err.errorType.name }
                                            val (report, _) = DiagnosticReporter.captureAndSave(
                                                context = context,
                                                appVersion = BuildConfig.VERSION_NAME,
                                                role = "Emisor",
                                                targetInfo = err.targetName.ifBlank { manualIp.ifBlank { "desconocido" } },
                                                lastError = lastError,
                                            )
                                            DiagnosticReporter.openGitHubIssue(
                                                context = context,
                                                rawTitle = "Error al transmitir (${BuildConfig.VERSION_NAME})",
                                                report = report,
                                            )
                                        },
                                        modifier = Modifier.testTag("sender_github_issue_button"),
                                    ) {
                                        Text(stringResource(R.string.diag_open_github))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Active live sending console
            when (senderState) {
                is SenderState.Streaming -> {
                    item {
                        LiveSendingPanel(
                            state = senderState,
                            onStop = onStopSending,
                        )
                    }
                }

                is SenderState.Connecting -> {
                    item {
                        ConnectingPanel(
                            label = stringResource(R.string.sender_state_connecting, senderState.targetName),
                            host = "${senderState.host}:${senderState.port}",
                            onCancel = onStopSending,
                        )
                    }
                }

                is SenderState.AwaitingPermission -> {
                    item {
                        ConnectingPanel(
                            label = stringResource(R.string.sender_state_awaiting_permission),
                            host = "${senderState.host}:${senderState.port}",
                            onCancel = onCancelPermission,
                        )
                    }
                }

                else -> {
                    // Video quality chips
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionHeader(
                                title = stringResource(R.string.sender_quality_title),
                                icon = Icons.Rounded.Speed,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                StreamPreset.entries.forEach { preset ->
                                    val selected = settings.preset == preset
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSelectPreset(preset) },
                                        label = {
                                            Column(modifier = Modifier.padding(vertical = 2.dp)) {
                                                Text(
                                                    text = presetLabel(preset),
                                                    style = MaterialTheme.typography.titleSmall,
                                                )
                                                Text(
                                                    text = presetDesc(preset),
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            }
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = selected,
                                            borderColor = MaterialTheme.colorScheme.outline,
                                            selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                        ),
                                        modifier = Modifier.testTag("preset_chip_${preset.id}"),
                                    )
                                }
                            }

                            // Internal audio quick toggle
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(
                                    1.dp,
                                    if (supportsInternalAudio && settings.streamAudio) {
                                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = if (supportsInternalAudio && settings.streamAudio) {
                                            Icons.Rounded.VolumeUp
                                        } else {
                                            Icons.Rounded.VolumeOff
                                        },
                                        contentDescription = null,
                                        tint = if (supportsInternalAudio && settings.streamAudio) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.sender_audio_toggle),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = if (supportsInternalAudio) {
                                                stringResource(R.string.settings_audio_desc)
                                            } else {
                                                stringResource(R.string.sender_audio_unavailable)
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Switch(
                                        checked = supportsInternalAudio && settings.streamAudio,
                                        enabled = supportsInternalAudio,
                                        onCheckedChange = onToggleStreamAudio,
                                        modifier = Modifier.testTag("sender_audio_switch"),
                                    )
                                }
                            }
                        }
                    }

                    // Discovered receivers section
                    item {
                        SectionHeader(
                            title = stringResource(R.string.sender_discovered_title),
                            icon = Icons.Rounded.Radar,
                        )
                    }

                    if (discoveredReceivers.isEmpty()) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = MaterialTheme.shapes.large,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (isScanning) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(24.dp),
                                                strokeWidth = 2.5.dp,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.Tv,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(26.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (isScanning) {
                                            stringResource(R.string.sender_scanning)
                                        } else {
                                            stringResource(R.string.sender_empty_title)
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = stringResource(R.string.sender_empty_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else {
                        items(
                            items = discoveredReceivers,
                            key = { "${it.host}:${it.port}" },
                        ) { receiver ->
                            DiscoveredReceiverCard(
                                receiver = receiver,
                                onClick = {
                                    if (receiver.requiresPin) {
                                        pinDialogValue = ""
                                        pinDialogReceiver = receiver
                                    } else {
                                        initiateCast(receiver.displayName, receiver.host, receiver.port, "")
                                    }
                                },
                            )
                        }
                    }

                    // Recent manual targets
                    if (settings.recentTargets.isNotEmpty()) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SectionHeader(title = stringResource(R.string.sender_recent_title))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    settings.recentTargets.forEach { target ->
                                        RecentTargetChip(
                                            target = target,
                                            onClick = {
                                                manualIp = target.host
                                                manualPort = target.port.toString()
                                                manualError = null
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Manual IP form
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = MaterialTheme.shapes.large,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SectionHeader(
                                    title = stringResource(R.string.sender_manual_title),
                                    icon = Icons.Rounded.Terminal,
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedTextField(
                                        value = manualIp,
                                        onValueChange = {
                                            manualIp = it
                                            manualError = null
                                        },
                                        label = { Text(stringResource(R.string.sender_manual_ip_label)) },
                                        placeholder = {
                                            Text(
                                                text = stringResource(R.string.sender_manual_ip_placeholder),
                                                fontFamily = JetBrainsMonoFontFamily,
                                            )
                                        },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                        ),
                                        modifier = Modifier
                                            .weight(1.7f)
                                            .testTag("manual_ip_input"),
                                    )
                                    OutlinedTextField(
                                        value = manualPort,
                                        onValueChange = {
                                            manualPort = it.filter { ch -> ch.isDigit() }.take(5)
                                            manualError = null
                                        },
                                        label = { Text(stringResource(R.string.sender_manual_port_label)) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("manual_port_input"),
                                    )
                                }

                                OutlinedTextField(
                                    value = manualPin,
                                    onValueChange = { manualPin = it.filter { ch -> ch.isDigit() }.take(4) },
                                    label = { Text(stringResource(R.string.sender_manual_pin_label)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Lock,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("manual_pin_input"),
                                )

                                if (manualError != null) {
                                    Text(
                                        text = manualError!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }

                                Button(
                                    onClick = {
                                        val cleanIp = manualIp.trim()
                                        val cleanPort = manualPort.trim()
                                        when {
                                            !NetworkUtils.isValidIpv4(cleanIp) -> {
                                                manualError = invalidIpMsg
                                            }
                                            !NetworkUtils.isValidPort(cleanPort) -> {
                                                manualError = invalidPortMsg
                                            }
                                            else -> {
                                                manualError = null
                                                initiateCast(cleanIp, cleanIp, cleanPort.toInt(), manualPin.trim())
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .testTag("manual_connect_button"),
                                    shape = MaterialTheme.shapes.medium,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ScreenShare,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.size(8.dp))
                                    Text(stringResource(R.string.sender_connect_button))
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    // PIN dialog for protected discovered receivers
    val activePinReceiver = pinDialogReceiver
    if (activePinReceiver != null) {
        AlertDialog(
            onDismissRequest = { pinDialogReceiver = null },
            title = { Text(stringResource(R.string.sender_pin_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.sender_pin_dialog_desc, activePinReceiver.displayName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = pinDialogValue,
                        onValueChange = { pinDialogValue = it.filter { ch -> ch.isDigit() }.take(4) },
                        label = { Text(stringResource(R.string.receiver_pin_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        textStyle = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dialog_pin_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = pinDialogValue.length == 4,
                    onClick = {
                        val target = activePinReceiver
                        pinDialogReceiver = null
                        initiateCast(target.displayName, target.host, target.port, pinDialogValue)
                    },
                    modifier = Modifier.testTag("dialog_pin_confirm_button"),
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pinDialogReceiver = null },
                    modifier = Modifier.testTag("dialog_pin_cancel_button"),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun DiscoveredReceiverCard(
    receiver: DiscoveredReceiver,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("receiver_item_${receiver.host}")
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tv,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = receiver.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${receiver.host}:${receiver.port}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (receiver.requiresPin) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = stringResource(R.string.receiver_pin_label),
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Icon(
                imageVector = Icons.Rounded.CastConnected,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun RecentTargetChip(
    target: RecentTarget,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .testTag("recent_target_${target.host}")
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Text(
            text = "${target.name} · ${target.host}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun LiveSendingPanel(
    state: SenderState.Streaming,
    onStop: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                StatusPill(
                    label = stringResource(R.string.sender_state_live, formatUptime(state.telemetry.uptimeSeconds)),
                    accent = MaterialTheme.colorScheme.error,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    isPulsing = true,
                )
                Text(
                    text = if (state.telemetry.width > 0) {
                        "${state.telemetry.width}×${state.telemetry.height}"
                    } else {
                        "H.264"
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = state.targetName,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${state.host}:${state.port}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            TelemetryStrip(
                telemetry = state.telemetry,
                accentColor = MaterialTheme.colorScheme.primary,
                showLatency = true,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (state.audioActive) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                    contentDescription = null,
                    tint = if (state.audioActive) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (state.audioActive) {
                        stringResource(R.string.sender_live_audio_on)
                    } else {
                        stringResource(R.string.sender_live_audio_off)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.audioActive) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            Text(
                text = stringResource(R.string.sender_live_tip),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("sender_stop_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.StopCircle,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.sender_stop_button))
            }
        }
    }
}

@Composable
private fun ConnectingPanel(
    label: String,
    host: String,
    onCancel: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 3.dp,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = host,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = onCancel,
                modifier = Modifier.testTag("sender_cancel_connect_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    }
}

@Composable
fun presetLabel(preset: StreamPreset): String = when (preset) {
    StreamPreset.ECO -> stringResource(R.string.preset_eco_title)
    StreamPreset.SMOOTH -> stringResource(R.string.preset_smooth_title)
    StreamPreset.BALANCED -> stringResource(R.string.preset_balanced_title)
    StreamPreset.HD -> stringResource(R.string.preset_hd_title)
}

@Composable
fun presetDesc(preset: StreamPreset): String = when (preset) {
    StreamPreset.ECO -> stringResource(R.string.preset_eco_desc)
    StreamPreset.SMOOTH -> stringResource(R.string.preset_smooth_desc)
    StreamPreset.BALANCED -> stringResource(R.string.preset_balanced_desc)
    StreamPreset.HD -> stringResource(R.string.preset_hd_desc)
}
