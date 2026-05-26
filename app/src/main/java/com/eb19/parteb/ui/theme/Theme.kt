package com.eb19.parteb.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val EInkColorScheme = lightColorScheme(
    primary = InkBlack,
    onPrimary = InkWhite,
    primaryContainer = InkSelected,
    onPrimaryContainer = InkBlack,
    secondary = InkDark,
    onSecondary = InkWhite,
    secondaryContainer = InkSurfaceVariant,
    onSecondaryContainer = InkBlack,
    tertiary = InkDark,
    onTertiary = InkWhite,
    tertiaryContainer = InkSurfaceVariant,
    onTertiaryContainer = InkBlack,
    error = InkBlack,
    onError = InkWhite,
    errorContainer = InkSelected,
    onErrorContainer = InkBlack,
    background = InkSurface,
    onBackground = InkBlack,
    surface = InkSurface,
    onSurface = InkBlack,
    surfaceVariant = InkSurfaceVariant,
    onSurfaceVariant = InkDark,
    outline = InkMedium,
    outlineVariant = InkLine,
    inverseSurface = InkBlack,
    inverseOnSurface = InkWhite,
    inversePrimary = InkWhite,
    scrim = InkBlack,
)

@Composable
fun PartEBTheme(
    darkTheme: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = EInkColorScheme,
        typography = Typography,
        content = content
    )
}
