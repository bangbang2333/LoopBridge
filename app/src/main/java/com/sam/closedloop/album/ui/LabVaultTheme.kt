package com.sam.closedloop.album.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = Color(0xFF07894F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE1F5E9),
    onPrimaryContainer = Color(0xFF155D3A),
    secondary = Color(0xFF667487),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8ECF2),
    onSecondaryContainer = Color(0xFF3F4856),
    tertiary = Color(0xFF8A5A2B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF6EEE2),
    onTertiaryContainer = Color(0xFF5E3A19),
    error = Color(0xFFA84545),
    errorContainer = Color(0xFFFBE9E5),
    onErrorContainer = Color(0xFF672525),
    background = Color(0xFFFAFCFB),
    onBackground = Color(0xFF2A2E35),
    surface = Color(0xFFFAFCFB),
    onSurface = Color(0xFF2A2E35),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F7F5),
    surfaceContainerHigh = Color(0xFFECF2EE),
    surfaceVariant = Color(0xFFEAF0EC),
    onSurfaceVariant = Color(0xFF6E7680),
    outline = Color(0xFF98A0AB),
    outlineVariant = Color(0xFFDCE5DF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF82DCAB),
    onPrimary = Color(0xFF073E27),
    primaryContainer = Color(0xFF185638),
    onPrimaryContainer = Color(0xFFC3F4D8),
    secondary = Color(0xFFBBC7DA),
    secondaryContainer = Color(0xFF3B485B),
    background = Color(0xFF0F141C),
    surface = Color(0xFF0F141C),
    surfaceVariant = Color(0xFF414753),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun LabVaultTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = Typography(),
        shapes = AppShapes,
        content = content,
    )
}
