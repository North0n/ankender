package com.north0n.ankender.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val colors = lightColorScheme(
    primary = Color(0xFF244FE5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6EDFF),
    onPrimaryContainer = Color(0xFF152A70),
    background = Color(0xFFF5F7FC),
    surface = Color.White,
    onSurface = Color(0xFF17213A),
    surfaceVariant = Color(0xFFE6EDFF),
    onSurfaceVariant = Color(0xFF596681),
    outline = Color(0xFFB7C2DE),
    outlineVariant = Color(0xFFDDE4F4),
)

@Composable
fun AnkenderTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}
