package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val GramToonDarkColorScheme = darkColorScheme(
    primary = MarigoldPrimary,
    onPrimary = OnMarigold,
    primaryContainer = MarigoldContainer,
    onPrimaryContainer = MarigoldPrimary,
    secondary = TerracottaSecondary,
    onSecondary = OnTerracotta,
    secondaryContainer = TerracottaContainer,
    onSecondaryContainer = TerracottaSecondary,
    tertiary = PeacockTeal,
    onTertiary = OnPeacock,
    tertiaryContainer = PeacockContainer,
    onTertiaryContainer = PeacockTeal,
    background = StudioObsidian,
    onBackground = CreamText,
    surface = StudioSurface,
    onSurface = CreamText,
    surfaceVariant = StudioSurfaceVariant,
    onSurfaceVariant = WarmMutedText,
    surfaceContainerLowest = StudioObsidian,
    surfaceContainerLow = StudioSurface,
    surfaceContainer = StudioSurfaceVariant,
    surfaceContainerHigh = StudioSurfaceElevated,
    outline = StudioOutline,
    outlineVariant = StudioOutlineSubtle,
    error = DangerRed,
    onError = CreamText
)

val StudioShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun GramToonStudioTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = GramToonDarkColorScheme,
        typography = Typography,
        shapes = StudioShapes,
        content = content
    )
}
