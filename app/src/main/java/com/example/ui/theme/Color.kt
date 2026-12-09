package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// VoltWheels Light Theme Palette (extracted from VoltWheels Logo)
val LightCanvas = Color(0xFFF4F7FB)
val PureWhiteSurface = Color(0xFFFFFFFF)
val SoftIceSurface = Color(0xFFEEF4FB)
val SubtleSurfaceHigh = Color(0xFFE4EEF8)
val CrispBorder = Color(0xFFD8E4F0)

// Brand Electric Blue (Logo Swoosh Ring)
val VoltBlue = Color(0xFF0088E6)
val VoltBlueDeep = Color(0xFF0052B4)
val VoltBlueSoft = Color(0xFFE5F3FF)

// Brand Blazing Orange & Gold (Logo Lightning Bolt)
val VoltOrange = Color(0xFFF26513)
val VoltGold = Color(0xFFFF9F1C)
val VoltOrangeSoft = Color(0xFFFFF1E6)

// Semantic Diagnostic Accents (High-contrast on Light)
val VoltGreen = Color(0xFF059669)
val VoltGreenSoft = Color(0xFFE6F8F1)
val VoltCrimson = Color(0xFFDC2626)
val VoltCrimsonSoft = Color(0xFFFEECEF)

// Crisp High-Contrast Light-Mode Inks
val InkDark = Color(0xFF0F172A)
val InkSlate = Color(0xFF475569)
val InkMuted = Color(0xFF7B8BA1)
val InkOnBrand = Color(0xFFFFFFFF)

// Dark Terminal Surface for Raw Hex Console readability
val HexTerminalBg = Color(0xFF0F172A)
val HexTerminalText = Color(0xFFE2E8F0)

@Immutable
data class DalyTelemetryColors(
    val canvas: Color = LightCanvas,
    val panel: Color = PureWhiteSurface,
    val panelElevated: Color = SoftIceSurface,
    val panelBorder: Color = CrispBorder,
    val brandBlue: Color = VoltBlue,
    val brandBlueDeep: Color = VoltBlueDeep,
    val brandBlueSoft: Color = VoltBlueSoft,
    val brandOrange: Color = VoltOrange,
    val brandGold: Color = VoltGold,
    val brandOrangeSoft: Color = VoltOrangeSoft,
    // Semantic aliases kept clean for diagnostic tiles
    val cyan: Color = VoltBlue,
    val cyanContainer: Color = VoltBlueSoft,
    val green: Color = VoltGreen,
    val greenContainer: Color = VoltGreenSoft,
    val amber: Color = VoltOrange,
    val amberContainer: Color = VoltOrangeSoft,
    val crimson: Color = VoltCrimson,
    val crimsonContainer: Color = VoltCrimsonSoft,
    val textPrimary: Color = InkDark,
    val textSecondary: Color = InkSlate,
    val textMuted: Color = InkMuted,
    val onBrand: Color = InkOnBrand,
    val terminalBg: Color = HexTerminalBg,
    val terminalText: Color = HexTerminalText
)

val LocalDalyColors = staticCompositionLocalOf { DalyTelemetryColors() }
