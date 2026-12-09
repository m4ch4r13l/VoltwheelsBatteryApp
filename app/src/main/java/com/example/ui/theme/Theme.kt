package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

private val VoltWheelsLightColorScheme = lightColorScheme(
    primary = VoltBlue,
    onPrimary = InkOnBrand,
    primaryContainer = VoltBlueSoft,
    onPrimaryContainer = VoltBlueDeep,
    secondary = VoltOrange,
    onSecondary = InkOnBrand,
    secondaryContainer = VoltOrangeSoft,
    onSecondaryContainer = VoltOrange,
    tertiary = VoltGreen,
    onTertiary = InkOnBrand,
    tertiaryContainer = VoltGreenSoft,
    onTertiaryContainer = VoltGreen,
    error = VoltCrimson,
    onError = InkOnBrand,
    errorContainer = VoltCrimsonSoft,
    onErrorContainer = VoltCrimson,
    background = LightCanvas,
    onBackground = InkDark,
    surface = PureWhiteSurface,
    onSurface = InkDark,
    surfaceVariant = SoftIceSurface,
    onSurfaceVariant = InkSlate,
    surfaceContainerLowest = PureWhiteSurface,
    surfaceContainerLow = LightCanvas,
    surfaceContainer = SoftIceSurface,
    surfaceContainerHigh = SubtleSurfaceHigh,
    outline = CrispBorder,
    outlineVariant = CrispBorder
)

@Composable
fun DalyBmsTheme(
    content: @Composable () -> Unit
) {
    val telemetryColors = DalyTelemetryColors()
    CompositionLocalProvider(LocalDalyColors provides telemetryColors) {
        MaterialTheme(
            colorScheme = VoltWheelsLightColorScheme,
            typography = DalyTypography,
            content = content
        )
    }
}
