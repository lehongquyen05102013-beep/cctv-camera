package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val CctvDarkColorScheme = darkColorScheme(
    primary = TacticalCyan,
    onPrimary = SlateBg,
    primaryContainer = TacticalCyanDim,
    onPrimaryContainer = TacticalCyan,
    secondary = LiveEmerald,
    onSecondary = SlateBg,
    secondaryContainer = LiveEmeraldDim,
    onSecondaryContainer = LiveEmerald,
    tertiary = SignalAmber,
    onTertiary = SlateBg,
    error = RecCrimson,
    onError = SlateBg,
    background = SlateBg,
    onBackground = TextPrimary,
    surface = CarbonCard,
    onSurface = TextPrimary,
    surfaceVariant = CarbonCardElevated,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle,
    outlineVariant = DividerHairline,
)

private val CctvShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun CctvAppTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = CctvDarkColorScheme,
        typography = CctvTypography,
        shapes = CctvShapes,
        content = content,
    )
}
