package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.cast.DiagnosticReporter
import com.example.cast.NetworkUtils
import com.example.data.CastSettings
import com.example.data.StreamPreset
import com.example.ui.components.SectionHeader
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.io.File
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: CastSettings,
    onSave: (
        deviceName: String,
        preset: StreamPreset,
        fps: Int,
        bitrateMbps: Float,
        streamAudio: Boolean,
        requirePin: Boolean,
        pin: String,
        port: Int,
    ) -> Unit,
    onRegeneratePin: (onGenerated: (String) -> Unit) -> Unit,
    onSavedFeedback: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    var deviceName by remember(settings.deviceName) { mutableStateOf(settings.deviceName) }
    var preset by remember(settings.preset) { mutableStateOf(settings.preset) }
    var fps by remember(settings.fps) { mutableIntStateOf(settings.fps) }
    var bitrateMbps by remember(settings.bitrateMbps) { mutableFloatStateOf(settings.bitrateMbps) }
    var streamAudio by remember(settings.streamAudio) { mutableStateOf(settings.streamAudio) }
    var requirePin by remember(settings.requirePin) { mutableStateOf(settings.requirePin) }
    var pin by remember(settings.pin) { mutableStateOf(settings.pin) }
    var portText by remember(settings.port) { mutableStateOf(settings.port.toString()) }
    var savedReports by remember { mutableStateOf(DiagnosticReporter.listSavedReports(context)) }
    var viewingReport by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(settings.pin) {
        pin = settings.pin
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
            item {
                Column {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Identity card
            item {
                SettingsCard {
                    SectionHeader(
                        title = stringResource(R.string.settings_section_identity),
                        icon = Icons.Rounded.Devices,
                    )
                    OutlinedTextField(
                        value = deviceName,
                        onValueChange = { deviceName = it.take(28) },
                        label = { Text(stringResource(R.string.settings_device_name_label)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_device_name_input"),
                    )
                }
            }

            // Stream quality card
            item {
                SettingsCard {
                    SectionHeader(
                        title = stringResource(R.string.settings_section_stream),
                        icon = Icons.Rounded.Tune,
                    )

                    Text(
                        text = stringResource(R.string.settings_preset_label),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StreamPreset.entries.forEach { itemPreset ->
                            val selected = preset == itemPreset
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    preset = itemPreset
                                    fps = itemPreset.defaultFps
                                    bitrateMbps = itemPreset.defaultBitrateMbps
                                },
                                label = { Text(presetLabel(itemPreset)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                                ),
                                modifier = Modifier.testTag("settings_preset_${itemPreset.id}"),
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.settings_fps_label),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(24, 30, 60).forEach { candidateFps ->
                            val selected = fps == candidateFps
                            FilterChip(
                                selected = selected,
                                onClick = { fps = candidateFps },
                                label = {
                                    Text(
                                        text = "$candidateFps FPS",
                                        fontFamily = JetBrainsMonoFontFamily,
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                                ),
                                modifier = Modifier.testTag("settings_fps_$candidateFps"),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_bitrate_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(
                                R.string.settings_bitrate_value,
                                String.format(Locale.US, "%.1f", bitrateMbps),
                            ),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = bitrateMbps,
                        onValueChange = { bitrateMbps = it },
                        valueRange = 1.0f..12.0f,
                        steps = 21,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier.testTag("settings_bitrate_slider"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_audio_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.settings_audio_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = streamAudio,
                            onCheckedChange = { streamAudio = it },
                            modifier = Modifier.testTag("settings_stream_audio_switch"),
                        )
                    }
                }
            }

            // Security & receiver port
            item {
                SettingsCard {
                    SectionHeader(
                        title = stringResource(R.string.settings_section_security),
                        icon = Icons.Rounded.Lock,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_require_pin_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.settings_require_pin_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = requirePin,
                            onCheckedChange = { requirePin = it },
                            modifier = Modifier.testTag("settings_require_pin_switch"),
                        )
                    }

                    if (requirePin) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text(
                                    text = stringResource(R.string.settings_pin_label),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = pin,
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                            }
                            TextButton(
                                onClick = { onRegeneratePin { newPin -> pin = newPin } },
                                modifier = Modifier.testTag("settings_regenerate_pin_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.size(6.dp))
                                Text(stringResource(R.string.settings_pin_regenerate))
                            }
                        }
                    }

                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                        label = { Text(stringResource(R.string.settings_port_label)) },
                        supportingText = { Text(stringResource(R.string.settings_port_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_port_input"),
                    )
                }
            }

            // Save button
            item {
                Button(
                    onClick = {
                        val validPort = portText.toIntOrNull()?.takeIf { it in 1024..65535 }
                            ?: CastSettings.DEFAULT_PORT
                        portText = validPort.toString()
                        onSave(
                            deviceName,
                            preset,
                            fps,
                            bitrateMbps,
                            streamAudio,
                            requirePin,
                            pin,
                            validPort,
                        )
                        onSavedFeedback()
                    },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("settings_save_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.settings_save))
                }
            }

            // System compatibility links
            item {
                SettingsCard {
                    SectionHeader(
                        title = stringResource(R.string.settings_section_system),
                        icon = Icons.Rounded.Cast,
                    )
                    OutlinedButton(
                        onClick = { openSystemCastSettings(context) },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_open_cast_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cast,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.settings_open_cast))
                    }
                    OutlinedButton(
                        onClick = {
                            try {
                                context.startActivity(
                                    Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            } catch (_: Exception) {
                            }
                        },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_open_wifi_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Wifi,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.settings_open_wifi))
                    }
                }
            }

            // Diagnostics & Saved Reports History
            item {
                SettingsCard {
                    SectionHeader(
                        title = stringResource(R.string.diag_section_title),
                        icon = Icons.Rounded.BugReport,
                    )
                    Text(
                        text = stringResource(
                            R.string.diag_version_label,
                            BuildConfig.VERSION_NAME,
                            BuildConfig.VERSION_CODE,
                        ),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    OutlinedButton(
                        onClick = {
                            val localIp = NetworkUtils.getLocalIpv4Address() ?: "sin-ip"
                            val (report, _) = DiagnosticReporter.captureAndSave(
                                context = context,
                                appVersion = BuildConfig.VERSION_NAME,
                                role = "Manual",
                                targetInfo = "$localIp:$portText",
                                lastError = "Reporte manual de diagnóstico",
                            )
                            savedReports = DiagnosticReporter.listSavedReports(context)
                            DiagnosticReporter.copyToClipboard(context, report)
                        },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_generate_report_button"),
                    ) {
                        Text(stringResource(R.string.diag_generate_report))
                    }

                    if (savedReports.isEmpty()) {
                        Text(
                            text = stringResource(R.string.diag_empty_history),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        savedReports.forEach { file: File ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = file.name.removePrefix("mirracast_diag_").removeSuffix(".txt"),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                    )
                                    TextButton(
                                        onClick = {
                                            val content = try {
                                                file.readText()
                                            } catch (_: Exception) {
                                                ""
                                            }
                                            viewingReport = file.name to content
                                        },
                                    ) {
                                        Text(stringResource(R.string.diag_view_action))
                                    }
                                    TextButton(
                                        onClick = {
                                            val content = try {
                                                file.readText()
                                            } catch (_: Exception) {
                                                ""
                                            }
                                            DiagnosticReporter.copyToClipboard(context, content)
                                        },
                                    ) {
                                        Text(stringResource(R.string.diag_copy_report).substringBefore(" "))
                                    }
                                    TextButton(
                                        onClick = {
                                            val content = try {
                                                file.readText()
                                            } catch (_: Exception) {
                                                ""
                                            }
                                            DiagnosticReporter.openGitHubIssue(
                                                context = context,
                                                rawTitle = "Diagnóstico ${file.nameWithoutExtension}",
                                                report = content,
                                            )
                                        },
                                    ) {
                                        Text(stringResource(R.string.diag_open_github))
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    val activeReport = viewingReport
    if (activeReport != null) {
        AlertDialog(
            onDismissRequest = { viewingReport = null },
            title = {
                Text(
                    text = activeReport.first,
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = activeReport.second,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        DiagnosticReporter.copyToClipboard(context, activeReport.second)
                    },
                ) {
                    Text(stringResource(R.string.diag_copy_report))
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            DiagnosticReporter.openGitHubIssue(
                                context = context,
                                rawTitle = "Diagnóstico ${activeReport.first.removeSuffix(".txt")}",
                                report = activeReport.second,
                            )
                        },
                    ) {
                        Text(stringResource(R.string.diag_open_github))
                    }
                    TextButton(onClick = { viewingReport = null }) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            },
        )
    }
}

@Composable
private fun SettingsCard(
    content: @Composable () -> Unit,
) {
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
            content()
        }
    }
}
