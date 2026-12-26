package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val VesperDarkColorScheme = darkColorScheme(
    primary = ChampagneGold,
    onPrimary = ObsidianVoid,
    primaryContainer = ChampagneWash,
    onPrimaryContainer = ChampagneBright,
    secondary = ListenCyan,
    onSecondary = ObsidianVoid,
    secondaryContainer = ObsidianElevated,
    onSecondaryContainer = IvoryPrimary,
    tertiary = ThinkViolet,
    onTertiary = ObsidianVoid,
    background = ObsidianBase,
    onBackground = IvoryPrimary,
    surface = ObsidianCard,
    onSurface = IvoryPrimary,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = SlateSecondary,
    outline = ObsidianHairline,
    outlineVariant = ObsidianHairlineGold,
    error = StatusCoral,
    onError = ObsidianVoid
)

val VesperShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun VesperTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VesperDarkColorScheme,
        typography = VesperTypography,
        shapes = VesperShapes,
        content = content
    )
}
