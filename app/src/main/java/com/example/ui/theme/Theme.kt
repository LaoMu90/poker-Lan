package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val PokerDarkColorScheme = darkColorScheme(
    primary = BrassGold,
    onPrimary = OnBrassGold,
    primaryContainer = BrassGoldContainer,
    onPrimaryContainer = BrassGold,
    secondary = MintTeal,
    onSecondary = OnMintTeal,
    secondaryContainer = MintTealContainer,
    onSecondaryContainer = MintTeal,
    tertiary = AmberTimer,
    onTertiary = OnBrassGold,
    background = ObsidianBg,
    onBackground = IvoryText,
    surface = ObsidianSurface,
    onSurface = IvoryText,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = MutedSlateText,
    surfaceContainerHigh = ObsidianSurfaceVariant,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    outline = OutlineSubtle,
    outlineVariant = OutlineSubtle,
    error = CrimsonBet,
    onError = IvoryText,
    errorContainer = CrimsonContainer,
    onErrorContainer = CrimsonBet
)

@Composable
fun LanPokerTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = PokerDarkColorScheme,
        typography = PokerTypography,
        content = content
    )
}
