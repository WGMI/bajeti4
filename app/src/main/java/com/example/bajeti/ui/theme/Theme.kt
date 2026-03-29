package com.example.bajeti.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = BajetiGreen,
    secondary = BajetiGreenDark,
    tertiary = BajetiGreen,
    background = Color(0xFF131611),
    surface = Color(0xFF1B1F18),
    onPrimary = Color.White,
    onBackground = Color(0xFFF4F5F3),
    onSurface = Color(0xFFF4F5F3),
    onSurfaceVariant = Color(0xFFC0C6BC),
    error = BajetiError
)

private val LightColorScheme = lightColorScheme(
    primary = BajetiGreen,
    secondary = BajetiGreenDark,
    tertiary = BajetiGreen,
    background = Color.White,
    surface = BajetiSurface,
    onPrimary = Color.White,
    onBackground = BajetiText,
    onSurface = BajetiText,
    onSurfaceVariant = BajetiMuted,
    error = BajetiError
)

@Composable
fun BajetiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}