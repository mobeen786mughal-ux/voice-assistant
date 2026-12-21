package com.mobeen786mughal.voiceassistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val MyraCosmicScheme = darkColorScheme(
    primary = Color(0xFF8B5CF6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF4C1D95),
    onPrimaryContainer = Color(0xFFEDE9FE),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF082F49),
    secondaryContainer = Color(0xFF0C4A6E),
    onSecondaryContainer = Color(0xFFE0F2FE),
    tertiary = Color(0xFFC084FC),
    background = Color(0xFF070610),
    onBackground = Color(0xFFF5F3FF),
    surface = Color(0xFF120F24),
    onSurface = Color(0xFFEDE9FE),
    surfaceVariant = Color(0xFF1E1938),
    onSurfaceVariant = Color(0xFFC4B5FD),
    error = Color(0xFFFB7185)
)

@Composable
fun VoiceAssistantTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = MyraCosmicScheme,
        content = content
    )
}
