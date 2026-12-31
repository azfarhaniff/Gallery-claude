package com.azfar.gallery.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val AppBarSlate = Color(0xFF2B2F42)
val Accent = Color(0xFF7B90C9)
private val Background = Color(0xFF1C1C21)

private val Colors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF151A2E),
    secondary = Accent,
    background = Background,
    surface = Background,
    surfaceVariant = Color(0xFF26272E),
    surfaceContainer = AppBarSlate,
    surfaceContainerHigh = AppBarSlate,
    onSurface = Color.White,
    onBackground = Color.White,
)

@Composable
fun GalleryTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = Colors, content = content)
