package dev.magnitude.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val MagnitudeBg = Color(0xFF090D16)
val MagnitudeSurface = Color(0xFF111827)
val MagnitudeSurfaceVariant = Color(0xFF1E293B)
val MagnitudePrimary = Color(0xFF38BDF8)
val MagnitudeSecondary = Color(0xFF818CF8)
val MagnitudeGreen = Color(0xFF22C55E)
val MagnitudeAmber = Color(0xFFF59E0B)
val MagnitudeRed = Color(0xFFEF4444)
val MagnitudeText = Color(0xFFF1F5F9)
val MagnitudeMuted = Color(0xFF94A3B8)

private val DarkColors = darkColorScheme(
    primary = MagnitudePrimary,
    onPrimary = Color(0xFF042F49),
    secondary = MagnitudeSecondary,
    background = MagnitudeBg,
    onBackground = MagnitudeText,
    surface = MagnitudeSurface,
    onSurface = MagnitudeText,
    surfaceVariant = MagnitudeSurfaceVariant,
    onSurfaceVariant = MagnitudeMuted,
    error = MagnitudeRed
)

@Composable
fun MagnitudeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
