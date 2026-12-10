package com.stride.rpg.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Leaf = Color(0xFF58CC02)
val LeafDeep = Color(0xFF3B8F08)
val Ink = Color(0xFF303B34)
val Muted = Color(0xFF69766E)
val Canvas = Color(0xFFF4F8F0)
val Sky = Color(0xFF1CB0F6)
val Sun = Color(0xFFFFC928)
val Coral = Color(0xFFFF7A59)
val Lavender = Color(0xFF8B75D7)

private val Palette = lightColorScheme(
    primary = LeafDeep,
    onPrimary = Color.White,
    secondary = Sky,
    background = Canvas,
    surface = Color.White,
    onBackground = Ink,
    onSurface = Ink,
    error = Coral,
)

@Composable
fun StrideTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Palette, content = content)
}
