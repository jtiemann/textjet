package com.textjet.editor.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK,
}

private val LightColorScheme = lightColorScheme(
    primary = AccentLight,
    onPrimary = Color.White,
    primaryContainer = AccentContainerLight,
    onPrimaryContainer = OnAccentContainerLight,
    secondary = InkMutedLight,
    onSecondary = Color.White,
    background = PaperLight,
    onBackground = InkLight,
    surface = ChromeLight,
    onSurface = InkLight,
    surfaceVariant = ChromeElevatedLight,
    onSurfaceVariant = InkMutedLight,
    outlineVariant = DividerLight,
    outline = DividerLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = AccentDark,
    onPrimary = Color(0xFF0A192F),
    primaryContainer = AccentContainerDark,
    onPrimaryContainer = OnAccentContainerDark,
    secondary = InkMutedDark,
    onSecondary = PaperDark,
    background = PaperDark,
    onBackground = InkDark,
    surface = ChromeDark,
    onSurface = InkDark,
    surfaceVariant = ChromeElevatedDark,
    onSurfaceVariant = InkMutedDark,
    outlineVariant = DividerDark,
    outline = DividerDark,
)

@Composable
fun TextJetTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }

    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = TextJetTypography,
        content = content,
    )
}
