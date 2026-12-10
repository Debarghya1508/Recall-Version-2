package com.recall.app.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme =
    darkColorScheme(
        primary = Color(0xFF7C6CF6),
        onPrimary = Color(0xFFFFFFFF),
        secondary = Color(0xFF9E95F9),
        onSecondary = Color(0xFF111827),
        tertiary = Color(0xFF38BDF8),
        background = Color(0xFF0E1015),
        onBackground = Color(0xFFF1F3F9),
        surface = Color(0xFF161922),
        onSurface = Color(0xFFF1F3F9),
        surfaceVariant = Color(0xFF1F2430),
        onSurfaceVariant = Color(0xFF9CA3AF),
        outline = Color(0xFF2D3343),
        error = Color(0xFFF87171),
    )

private val LightColorScheme =
    lightColorScheme(
        primary = Color(0xFF5B4CE2),
        onPrimary = Color(0xFFFFFFFF),
        secondary = Color(0xFF7266E8),
        onSecondary = Color(0xFFFFFFFF),
        tertiary = Color(0xFF0284C7),
        background = Color(0xFFF8F9FC),
        onBackground = Color(0xFF111827),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF111827),
        surfaceVariant = Color(0xFFEEF1F7),
        onSurfaceVariant = Color(0xFF4B5563),
        outline = Color(0xFFD1D5DB),
        error = Color(0xFFDC2626),
    )

@Composable
fun RecallTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
