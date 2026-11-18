package com.north0n.ankender.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val colors = lightColorScheme(
    primary = Color(0xFF5034B6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE7FB),
    onPrimaryContainer = Color(0xFF271453),
    surface = Color(0xFFFAF8F3),
    onSurface = Color(0xFF222019),
    surfaceVariant = Color(0xFFF0EDE5),
    onSurfaceVariant = Color(0xFF5D584F),
    outline = Color(0xFF81796E),
    outlineVariant = Color(0xFFE0DAD0),
)

@Composable
fun AnkenderTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}
