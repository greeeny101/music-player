package io.github.greeeny101.musicplayer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Dark by default: warm amber for controls, teal for secondary accents, red only for YouTube.
private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB547),
    onPrimary = Color(0xFF2A1A00),
    primaryContainer = Color(0xFF4A3200),
    onPrimaryContainer = Color(0xFFFFDDB0),
    secondary = Color(0xFF4FD1C5),
    onSecondary = Color(0xFF00201D),
    secondaryContainer = Color(0xFF0F3F3B),
    onSecondaryContainer = Color(0xFFB4F1EA),
    tertiary = Color(0xFFFF5A5F),
    onTertiary = Color(0xFF3A0006),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE6E8EE),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE6E8EE),
    surfaceVariant = Color(0xFF2A303B),
    onSurfaceVariant = Color(0xFFA4AAB8),
    surfaceContainerLowest = Color(0xFF0C0E12),
    surfaceContainerLow = Color(0xFF161920),
    surfaceContainer = Color(0xFF1B1F27),
    surfaceContainerHigh = Color(0xFF232832),
    surfaceContainerHighest = Color(0xFF2B313C),
    outline = Color(0xFF4A5160),
    outlineVariant = Color(0xFF2F3541),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF3A0006),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF8A5300),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDDB0),
    onPrimaryContainer = Color(0xFF2A1A00),
    secondary = Color(0xFF00695F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFB4F1EA),
    onSecondaryContainer = Color(0xFF00201D),
    tertiary = Color(0xFFC62828),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF5F6F8),
    onBackground = Color(0xFF15171C),
    surface = Color(0xFFF5F6F8),
    onSurface = Color(0xFF15171C),
    surfaceVariant = Color(0xFFDDE1E8),
    onSurfaceVariant = Color(0xFF555C6B),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBFBFC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF0F2F5),
    surfaceContainerHighest = Color(0xFFE8EBF0),
    outline = Color(0xFF8A90A0),
    outlineVariant = Color(0xFFD3D7DF),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
)

@Composable
fun MusicPlayerTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
}
