package com.example.findart_mobile

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFFB84A27),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBD0),
    onPrimaryContainer = Color(0xFF3E1204),
    secondary = Color(0xFF536350),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6E8D0),
    onSecondaryContainer = Color(0xFF111F10),
    background = Color(0xFFFAF8F5),
    onBackground = Color(0xFF1D1B18),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1D1B18),
    surfaceVariant = Color(0xFFF0EBE3),
    onSurfaceVariant = Color(0xFF524A42),
    outline = Color(0xFFD6CFC5)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB59D),
    onPrimary = Color(0xFF5E1D08),
    primaryContainer = Color(0xFF7D2E15),
    onPrimaryContainer = Color(0xFFFFDBD0),
    secondary = Color(0xFFBACCB5),
    onSecondary = Color(0xFF253424),
    secondaryContainer = Color(0xFF3B4B39),
    onSecondaryContainer = Color(0xFFD6E8D0),
    background = Color(0xFF141311),
    onBackground = Color(0xFFEDE8E1),
    surface = Color(0xFF1E1C19),
    onSurface = Color(0xFFEDE8E1),
    surfaceVariant = Color(0xFF2B2823),
    onSurfaceVariant = Color(0xFFCCC2B8),
    outline = Color(0xFF49433B)
)

@Composable
fun FindArtTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}