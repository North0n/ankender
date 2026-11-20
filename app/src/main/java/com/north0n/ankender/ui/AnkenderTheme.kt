package com.north0n.ankender.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val lightColors = lightColorScheme(
    primary = Color(0xFF244FE5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6EDFF),
    onPrimaryContainer = Color(0xFF152A70),
    tertiary = Color(0xFFFFD978),
    onTertiary = Color(0xFF17213A),
    tertiaryContainer = Color(0xFFFFF3D9),
    onTertiaryContainer = Color(0xFF17213A),
    background = Color(0xFFF5F7FC),
    surface = Color.White,
    onSurface = Color(0xFF17213A),
    surfaceVariant = Color(0xFFE6EDFF),
    onSurfaceVariant = Color(0xFF596681),
    outline = Color(0xFFB7C2DE),
    outlineVariant = Color(0xFFDDE4F4),
)

private val darkColors = darkColorScheme(
    primary = Color(0xFFB5C6FF),
    onPrimary = Color(0xFF162D65),
    primaryContainer = Color(0xFF253B73),
    onPrimaryContainer = Color(0xFFE0E8FF),
    tertiary = Color(0xFF76581F),
    onTertiary = Color(0xFFFFF2D4),
    tertiaryContainer = Color(0xFF392C15),
    onTertiaryContainer = Color(0xFFF6E7C1),
    background = Color(0xFF111520),
    onBackground = Color(0xFFE5EAF7),
    surface = Color(0xFF1B2232),
    onSurface = Color(0xFFE5EAF7),
    surfaceVariant = Color(0xFF364155),
    onSurfaceVariant = Color(0xFFBCC7DF),
    outline = Color(0xFF8997B1),
    outlineVariant = Color(0xFF3B475F),
)

@Composable
fun AnkenderTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) darkColors else lightColors, content = content)
}
