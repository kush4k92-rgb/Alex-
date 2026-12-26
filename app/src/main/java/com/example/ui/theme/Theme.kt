package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val VesperDarkColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = NavyBackground,
    primaryContainer = CyanGlowWash,
    onPrimaryContainer = CrispWhite,
    secondary = ElectricBlue,
    onSecondary = CrispWhite,
    secondaryContainer = SlateSurfaceAlt,
    onSecondaryContainer = CrispWhite,
    background = NavyBackground,
    onBackground = CrispWhite,
    surface = SlateSurface,
    onSurface = CrispWhite,
    surfaceVariant = SlateSurfaceAlt,
    onSurfaceVariant = CoolGrey,
    outline = SlateBorder,
    outlineVariant = CyanGlowBorder,
    error = CallRed,
    onError = CrispWhite
)

val VesperShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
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
