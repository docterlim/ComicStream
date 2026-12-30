package com.comicstream.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val PrimaryBlue = Color(0xFF2563EB)
val AccentTeal = Color(0xFF0D9488)
val BgLight = Color(0xFFF8FAFC)
val BgDark = Color(0xFF0F172A)
val SurfaceDark = Color(0xFF1E293B)

private val LightColors = lightColorScheme(
    primary = PrimaryBlue,
    secondary = AccentTeal,
    background = BgLight,
    surface = Color.White,
    onPrimary = Color.White,
    onBackground = Color(0xFF1E293B),
    onSurface = Color(0xFF1E293B)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF3B82F6),
    secondary = Color(0xFF14B8A6),
    background = BgDark,
    surface = SurfaceDark,
    onPrimary = Color.White,
    onBackground = Color(0xFFF1F5F9),
    onSurface = Color(0xFFF1F5F9)
)

@Composable
fun ComicStreamTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
