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

private val TempoLightColorScheme = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = Color.White,
    primaryContainer = CobaltContainer,
    onPrimaryContainer = OnCobaltContainer,
    secondary = EmeraldSecondary,
    onSecondary = Color.White,
    secondaryContainer = EmeraldContainer,
    onSecondaryContainer = OnEmeraldContainer,
    tertiary = AmberTertiary,
    onTertiary = Color.White,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = OnAmberContainer,
    error = CrimsonError,
    onError = Color.White,
    errorContainer = CrimsonContainer,
    onErrorContainer = CrimsonError,
    background = AlabasterCanvas,
    onBackground = ObsidianInk,
    surface = PaperWhite,
    onSurface = ObsidianInk,
    surfaceVariant = SoftStone,
    onSurfaceVariant = SlateBody,
    surfaceContainerLowest = PaperWhite,
    surfaceContainerLow = Color(0xFFFCFBFA),
    surfaceContainer = SoftStone,
    surfaceContainerHigh = Color(0xFFE8E5DE),
    surfaceContainerHighest = MistBorder,
    outline = Color(0xFF747D88),
    outlineVariant = MistBorder,
)

private val TempoDarkColorScheme = darkColorScheme(
    primary = CobaltDark,
    onPrimary = Color(0xFF071F56),
    primaryContainer = CobaltContainerDark,
    onPrimaryContainer = OnCobaltContainerDark,
    secondary = EmeraldDark,
    onSecondary = Color(0xFF042D1E),
    secondaryContainer = EmeraldContainerDark,
    onSecondaryContainer = OnEmeraldContainerDark,
    tertiary = AmberDark,
    onTertiary = Color(0xFF3E1E00),
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = OnAmberContainerDark,
    error = CrimsonDark,
    onError = Color(0xFF470808),
    background = CharcoalCanvas,
    onBackground = OffWhiteInk,
    surface = SlateSurface,
    onSurface = OffWhiteInk,
    surfaceVariant = SlateSurfaceHigh,
    onSurfaceVariant = CoolSilver,
    surfaceContainerLowest = CharcoalCanvas,
    surfaceContainerLow = Color(0xFF13181F),
    surfaceContainer = SlateSurface,
    surfaceContainerHigh = SlateSurfaceHigh,
    surfaceContainerHighest = SlateBorder,
    outline = Color(0xFF8893A0),
    outlineVariant = SlateBorder,
)

val TempoShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun TempoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) TempoDarkColorScheme else TempoLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = TempoTypography,
        shapes = TempoShapes,
        content = content,
    )
}
