package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import com.example.domain.model.AccentPreset
import com.example.domain.model.ThemeMode

private fun buildDarkScheme(
    accent: Color,
    background: Color,
    surface: Color,
    container: Color,
    containerHigh: Color,
    containerHighest: Color,
    outline: Color
): ColorScheme {
    val accentContainer = lerp(surface, accent, 0.24f)
    return darkColorScheme(
        primary = accent,
        onPrimary = Color.White,
        primaryContainer = accentContainer,
        onPrimaryContainer = Color.White,
        secondary = TextSecondaryDark,
        onSecondary = background,
        secondaryContainer = containerHigh,
        onSecondaryContainer = TextPrimaryDark,
        background = background,
        onBackground = TextPrimaryDark,
        surface = surface,
        onSurface = TextPrimaryDark,
        surfaceVariant = container,
        onSurfaceVariant = TextSecondaryDark,
        surfaceContainerLowest = background,
        surfaceContainerLow = surface,
        surfaceContainer = container,
        surfaceContainerHigh = containerHigh,
        surfaceContainerHighest = containerHighest,
        outline = outline,
        outlineVariant = outline.copy(alpha = 0.65f),
        error = Color(0xFFF26D6D),
        onError = Color.Black
    )
}

private fun buildLightScheme(accent: Color): ColorScheme {
    val accentContainer = lerp(Color.White, accent, 0.14f)
    return lightColorScheme(
        primary = accent,
        onPrimary = Color.White,
        primaryContainer = accentContainer,
        onPrimaryContainer = lerp(accent, Color.Black, 0.55f),
        secondary = TextSecondaryLight,
        onSecondary = Color.White,
        secondaryContainer = SurfaceContainerHighLight,
        onSecondaryContainer = TextPrimaryLight,
        background = BackgroundLight,
        onBackground = TextPrimaryLight,
        surface = SurfaceLight,
        onSurface = TextPrimaryLight,
        surfaceVariant = SurfaceContainerLight,
        onSurfaceVariant = TextSecondaryLight,
        surfaceContainerLowest = SurfaceLight,
        surfaceContainerLow = BackgroundLight,
        surfaceContainer = SurfaceContainerLight,
        surfaceContainerHigh = SurfaceContainerHighLight,
        surfaceContainerHighest = SurfaceContainerHighestLight,
        outline = OutlineLight,
        outlineVariant = Color(0xFFE6E9F0),
        error = Color(0xFFBA1A1A),
        onError = Color.White
    )
}

@Composable
fun PureTubeTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    accentPreset: AccentPreset = AccentPreset.CORAL,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val effectiveMode = if (themeMode == ThemeMode.SYSTEM) {
        if (systemDark) ThemeMode.DARK else ThemeMode.LIGHT
    } else themeMode
    val isDark = effectiveMode != ThemeMode.LIGHT

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        effectiveMode == ThemeMode.OLED -> buildDarkScheme(
            accent = Color(accentPreset.darkHex),
            background = BackgroundOled,
            surface = SurfaceOled,
            container = SurfaceContainerOled,
            containerHigh = SurfaceContainerHighOled,
            containerHighest = SurfaceContainerHighestOled,
            outline = OutlineOled
        )
        effectiveMode == ThemeMode.MIDNIGHT -> buildDarkScheme(
            accent = Color(accentPreset.darkHex),
            background = BackgroundMidnight,
            surface = SurfaceMidnight,
            container = SurfaceContainerMidnight,
            containerHigh = SurfaceContainerHighMidnight,
            containerHighest = SurfaceContainerHighestMidnight,
            outline = OutlineMidnight
        )
        effectiveMode == ThemeMode.DARK -> buildDarkScheme(
            accent = Color(accentPreset.darkHex),
            background = BackgroundDark,
            surface = SurfaceDark,
            container = SurfaceContainerDark,
            containerHigh = SurfaceContainerHighDark,
            containerHighest = SurfaceContainerHighestDark,
            outline = OutlineDark
        )
        else -> buildLightScheme(accent = Color(accentPreset.lightHex))
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PureTubeTypography,
        content = content
    )
}
