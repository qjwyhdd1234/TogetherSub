package com.togethersub.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF5B7CFA),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF233066),
    onPrimaryContainer = Color(0xFFDCE3FF),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF062536),
    secondaryContainer = Color(0xFF163850),
    onSecondaryContainer = Color(0xFFC9ECFF),
    background = Color(0xFF0C0F1D),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF14182B),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1D233D),
    onSurfaceVariant = Color(0xFFA3B0CC),
    outline = Color(0xFF333C5E),
    error = Color(0xFFF87171)
)

@Composable
fun TogetherSubTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        content = content
    )
}
