package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val VmsDarkColorScheme = darkColorScheme(
    primary = TelemetryCyan,
    onPrimary = OnCyan,
    primaryContainer = CyanContainer,
    onPrimaryContainer = TelemetryCyan,
    secondary = SignalEmerald,
    onSecondary = OnEmerald,
    secondaryContainer = EmeraldContainer,
    onSecondaryContainer = SignalEmerald,
    tertiary = CautionAmber,
    onTertiary = OnAmber,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = CautionAmber,
    error = AlertCrimson,
    onError = OnCrimson,
    errorContainer = CrimsonContainer,
    onErrorContainer = AlertCrimson,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = ElevatedPanel,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = SlateSurface,
    surfaceContainer = ElevatedPanel,
    surfaceContainerHigh = ControlWell,
    surfaceContainerHighest = ControlWell,
    outline = BorderLine,
    outlineVariant = BorderSubtle
)

val VmsShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    // Dedicated Dark-Mode VMS Console Theme
    MaterialTheme(
        colorScheme = VmsDarkColorScheme,
        typography = Typography,
        shapes = VmsShapes,
        content = content
    )
}
