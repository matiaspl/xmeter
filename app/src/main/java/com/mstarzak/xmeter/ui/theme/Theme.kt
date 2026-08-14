package com.mstarzak.xmeter.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val XMeterColors = darkColorScheme(
    primary = Mint,
    onPrimary = Ink,
    primaryContainer = ColorTokens.MintContainer,
    onPrimaryContainer = Mint,
    secondary = Sky,
    onSecondary = Ink,
    secondaryContainer = PanelRaised,
    onSecondaryContainer = TextPrimary,
    tertiary = Amber,
    onTertiary = Ink,
    error = Coral,
    onError = Ink,
    errorContainer = ColorTokens.CoralContainer,
    onErrorContainer = Coral,
    background = Ink,
    onBackground = TextPrimary,
    surface = DeepNavy,
    onSurface = TextPrimary,
    surfaceVariant = Panel,
    onSurfaceVariant = TextSecondary,
    outline = Divider,
    outlineVariant = Divider,
    scrim = Ink,
)

private object ColorTokens {
    val MintContainer = androidx.compose.ui.graphics.Color(0xFF113E36)
    val CoralContainer = androidx.compose.ui.graphics.Color(0xFF4D2427)
}

@Composable
fun XMeterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = XMeterColors,
        typography = XMeterTypography,
        content = content,
    )
}
