package com.eb19.parteb.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val EInkColorScheme = lightColorScheme(
    primary = InkBlack,
    onPrimary = InkWhite,
    primaryContainer = InkBlack,
    onPrimaryContainer = InkWhite,
    secondary = InkBlack,
    onSecondary = InkWhite,
    secondaryContainer = InkWhite,
    onSecondaryContainer = InkBlack,
    tertiary = InkBlack,
    onTertiary = InkWhite,
    tertiaryContainer = InkWhite,
    onTertiaryContainer = InkBlack,
    error = InkBlack,
    onError = InkWhite,
    errorContainer = InkBlack,
    onErrorContainer = InkWhite,
    background = InkSurface,
    onBackground = InkBlack,
    surface = InkSurface,
    onSurface = InkBlack,
    surfaceVariant = InkWhite,
    onSurfaceVariant = InkBlack,
    outline = InkBlack,
    outlineVariant = InkBlack,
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
