package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CastError
import com.example.data.StreamTelemetry
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale

@Composable
fun LiveSignalDot(
    color: Color,
    isPulsing: Boolean,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "signal_dot")
    val pulseAlpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.28f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_alpha",
    )
    Box(
        modifier = modifier
            .size(9.dp)
            .alpha(if (isPulsing) pulseAlpha else 1f)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
fun StatusPill(
    label: String,
    accent: Color,
    containerColor: Color,
    isPulsing: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            LiveSignalDot(color = accent, isPulsing = isPulsing)
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun TelemetryStrip(
    telemetry: StreamTelemetry,
    accentColor: Color,
    showLatency: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TelemetryCell(
                label = stringResource(R.string.metric_fps),
                value = "${telemetry.fps}",
                accent = accentColor,
            )
            TelemetryDivider()
            TelemetryCell(
                label = stringResource(R.string.metric_bitrate),
                value = String.format(Locale.US, "%.1f Mb", telemetry.bitrateMbps),
                accent = MaterialTheme.colorScheme.onSurface,
            )
            if (showLatency) {
                TelemetryDivider()
                TelemetryCell(
                    label = stringResource(R.string.metric_latency),
                    value = if (telemetry.latencyMs > 0) "${telemetry.latencyMs} ms" else "—",
                    accent = when {
                        telemetry.latencyMs in 1..40 -> MaterialTheme.colorScheme.secondary
                        telemetry.latencyMs > 40 -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
            } else {
                TelemetryDivider()
                TelemetryCell(
                    label = stringResource(R.string.metric_resolution),
                    value = if (telemetry.width > 0 && telemetry.height > 0) {
                        "${telemetry.width}×${telemetry.height}"
                    } else {
                        "—"
                    },
                    accent = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun TelemetryCell(
    label: String,
    value: String,
    accent: Color,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
            ),
            color = accent,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label.uppercase(Locale.getDefault()),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun TelemetryDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(26.dp)
            .background(MaterialTheme.colorScheme.outline),
    )
}

@Composable
fun SectionHeader(
    title: String,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = title.uppercase(Locale.getDefault()),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun CastError.toSpanishMessage(targetName: String = ""): String = when (this) {
    CastError.PERMISSION_DENIED -> stringResource(R.string.sender_error_permission_denied)
    CastError.BAD_PIN -> stringResource(R.string.sender_error_bad_pin)
    CastError.BUSY -> stringResource(R.string.sender_error_busy)
    CastError.REJECTED -> stringResource(R.string.sender_error_rejected)
    CastError.CONNECT_FAILED -> stringResource(
        R.string.sender_error_connect_failed,
        targetName.ifBlank { "receptor" },
    )
    CastError.STREAM_LOST -> stringResource(R.string.sender_error_stream_lost)
    CastError.PORT_UNAVAILABLE -> stringResource(R.string.receiver_error_port)
    CastError.DECODER_FAILED -> stringResource(R.string.receiver_error_decoder)
    CastError.ENCODER_FAILED -> stringResource(R.string.sender_error_encoder)
}

fun formatUptime(seconds: Long): String {
    val mins = seconds / 60
    val secs = seconds % 60
    val hrs = mins / 60
    return if (hrs > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hrs, mins % 60, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}
