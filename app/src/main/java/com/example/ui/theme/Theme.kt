package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val TacticalNavyColorScheme =
  darkColorScheme(
    primary = SkyBluePrimary,
    onPrimary = Navy950,
    primaryContainer = SkyBlueContainer,
    onPrimaryContainer = PureWhite,
    secondary = SkyBlueLight,
    onSecondary = Navy950,
    tertiary = PureWhite,
    onTertiary = Navy900,
    background = Navy900,
    onBackground = PureWhite,
    surface = Navy800,
    onSurface = PureWhite,
    surfaceVariant = Navy700,
    onSurfaceVariant = SkyBlueMuted,
    outline = Navy600,
    error = ErrorCoral,
    onError = Navy950,
  )

@Composable
fun TacticalPitchTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = TacticalNavyColorScheme,
    typography = TacticalTypography,
    content = content,
  )
}
