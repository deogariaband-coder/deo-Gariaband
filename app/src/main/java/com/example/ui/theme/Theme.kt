package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = CivicNavyDark,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = Color.White,
    secondary = SkillAmberLight,
    onSecondary = Color(0xFF1F1200),
    secondaryContainer = Color(0xFF451A03),
    onSecondaryContainer = SkillAmberContainer,
    tertiary = VocationalEmeraldLight,
    onTertiary = Color(0xFF002116),
    tertiaryContainer = Color(0xFF064E3B),
    onTertiaryContainer = VocationalEmeraldContainer,
    error = Color(0xFFFCA5A5),
    errorContainer = Color(0xFF7F1D1D),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = Color(0xFF334155)
)

private val LightColorScheme = lightColorScheme(
    primary = CivicNavy,
    onPrimary = Color.White,
    primaryContainer = CivicNavyContainer,
    onPrimaryContainer = OnCivicNavyContainer,
    secondary = SkillAmber,
    onSecondary = Color.White,
    secondaryContainer = SkillAmberContainer,
    onSecondaryContainer = OnSkillAmberContainer,
    tertiary = VocationalEmerald,
    onTertiary = Color.White,
    tertiaryContainer = VocationalEmeraldContainer,
    onTertiaryContainer = OnVocationalEmeraldContainer,
    error = AlertCrimson,
    onError = Color.White,
    errorContainer = AlertCrimsonContainer,
    onErrorContainer = OnAlertCrimsonContainer,
    background = SurfaceIvory,
    onBackground = InkPrimary,
    surface = SurfaceCard,
    onSurface = InkPrimary,
    surfaceVariant = SurfaceMuted,
    onSurfaceVariant = InkSecondary,
    outline = BorderSlate
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun VocationalMisTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
