package com.waplus.xposed.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.waplus.xposed.data.settings.ThemeMode

private val DarkScheme = darkColorScheme(
    primary = WAplusPalette.Accent,
    onPrimary = Color(0xFF1D1240),
    primaryContainer = WAplusPalette.AccentSoft,
    onPrimaryContainer = WAplusPalette.AccentOnSoft,
    secondary = WAplusPalette.AccentOnSoft,
    onSecondary = Color(0xFF1D1240),
    background = WAplusPalette.Background,
    onBackground = WAplusPalette.OnBackground,
    surface = WAplusPalette.Surface,
    onSurface = WAplusPalette.OnSurface,
    surfaceVariant = WAplusPalette.SurfaceVariant,
    onSurfaceVariant = WAplusPalette.OnSurfaceMuted,
    surfaceContainer = WAplusPalette.SurfaceContainer,
    outline = WAplusPalette.Outline,
    outlineVariant = Color(0xFF242932),
    error = WAplusPalette.Danger,
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF6749CF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE4FF),
    onPrimaryContainer = Color(0xFF2B1E63),
    background = Color(0xFFFBF9FF),
    onBackground = Color(0xFF1B1C22),
    surface = Color.White,
    onSurface = Color(0xFF1B1C22),
    surfaceVariant = Color(0xFFF2EDF7),
    onSurfaceVariant = Color(0xFF585A63),
)

@Composable
fun WAplusTheme(
    themeMode: ThemeMode = ThemeMode.System,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.System -> systemDark
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (useDark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        useDark -> DarkScheme
        else -> LightScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !useDark
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !useDark
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = WAplusTypography,
        content = content,
    )
}
