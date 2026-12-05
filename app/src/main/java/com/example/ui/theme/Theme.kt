package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LumTvColorScheme = darkColorScheme(
    primary = RubyCrimson,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = DeepBurgundy,
    onPrimaryContainer = PearlWhite,
    secondary = PearlescentSilver,
    onSecondary = ObsidianBlack,
    secondaryContainer = ElevatedSurface,
    onSecondaryContainer = PearlWhite,
    tertiary = PearlWhite,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = TextPrimary,
    surface = DeepSurface,
    onSurface = TextPrimary,
    surfaceVariant = CardSurface,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBlack,
    surfaceContainerLow = DeepSurface,
    surfaceContainer = CardSurface,
    surfaceContainerHigh = ElevatedSurface,
    surfaceContainerHighest = SubtleBorder,
    outline = SubtleBorder,
    outlineVariant = ColorTokens.Hairline,
    error = ErrorCrimson,
    onError = Color(0xFFFFFFFF)
)

object ColorTokens {
    val Hairline = Color(0xFF1E222D)
}

private val LumTvShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun LumTvTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = LumTvColorScheme,
        typography = LumTvTypography,
        shapes = LumTvShapes,
        content = content
    )
}
