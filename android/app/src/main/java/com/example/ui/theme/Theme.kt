package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val JarvisHudColorScheme = darkColorScheme(
    primary = HolographicCyan,
    onPrimary = ObsidianInk,
    primaryContainer = DeepCyanContainer,
    onPrimaryContainer = ElectricIce,
    secondary = TelemetrySky,
    onSecondary = ObsidianInk,
    secondaryContainer = DeepSkyContainer,
    onSecondaryContainer = IceWhite,
    tertiary = TacticalAmber,
    onTertiary = ObsidianInk,
    tertiaryContainer = DeepAmberContainer,
    onTertiaryContainer = TacticalAmber,
    background = VoidObsidian,
    onBackground = IceWhite,
    surface = DarkTitanium,
    onSurface = IceWhite,
    surfaceVariant = SurfacePanel,
    onSurfaceVariant = SlateCyan,
    surfaceContainerLowest = VoidObsidian,
    surfaceContainerLow = DarkTitanium,
    surfaceContainer = SurfacePanel,
    surfaceContainerHigh = ElevatedHud,
    surfaceContainerHighest = ElevatedHud,
    outline = HudOutline,
    outlineVariant = HolographicCyan.copy(alpha = 0.22f),
    error = AlertCrimson,
    onError = ObsidianInk,
    errorContainer = DeepCrimsonContainer,
    onErrorContainer = AlertCrimson
)

private val JarvisShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun JarvisTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = JarvisHudColorScheme,
        typography = JarvisTypography,
        shapes = JarvisShapes,
        content = content
    )
}
