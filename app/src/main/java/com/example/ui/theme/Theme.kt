package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val MirraDarkColorScheme = darkColorScheme(
    primary = SignalCyan,
    onPrimary = OnSignalCyan,
    primaryContainer = SignalCyanDim,
    onPrimaryContainer = SignalCyan,
    secondary = ReceiverEmerald,
    onSecondary = OnReceiverEmerald,
    secondaryContainer = ReceiverEmeraldDim,
    onSecondaryContainer = ReceiverEmerald,
    tertiary = WarningAmber,
    onTertiary = ObsidianBg,
    error = BroadcastCoral,
    onError = OnBroadcastCoral,
    errorContainer = BroadcastCoralDim,
    onErrorContainer = BroadcastCoral,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateContainerHigh,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = SlateCard,
    surfaceContainerHigh = SlateContainerHigh,
    surfaceContainerHighest = SlateContainerHighest,
    outline = HairlineBorder,
    outlineVariant = HairlineBorder.copy(alpha = 0.55f),
)

val MirraShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MirraCastTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = MirraDarkColorScheme,
        typography = MirraTypography,
        shapes = MirraShapes,
        content = content,
    )
}
