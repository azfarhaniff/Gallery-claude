package com.azfar.gallery.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

val AppBarSlate = Color(0xFF2A3154)
val Accent = Color(0xFF9DB2FF)
val RowColor = Color(0xFF1D1F28)
val SecondaryText = Color(0xFFC9CCDA)
private val Background = Color(0xFF0E0F13)

private val Colors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF0D1433),
    secondary = Accent,
    background = Background,
    surface = Background,
    surfaceVariant = RowColor,
    surfaceContainer = AppBarSlate,
    surfaceContainerHigh = AppBarSlate,
    onSurface = Color.White,
    onSurfaceVariant = SecondaryText,
    onBackground = Color.White,
    outline = Color(0xFF8D91A6),
)

@Composable
fun GalleryTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Colors) {
    Surface(Modifier.fillMaxSize(), color = Background, contentColor = Color.White, content = content)
}
