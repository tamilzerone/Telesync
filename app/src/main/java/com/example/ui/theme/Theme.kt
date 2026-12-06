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

private val TelePulseLightColorScheme = lightColorScheme(
    primary = TelegramAzure,
    onPrimary = Color.White,
    primaryContainer = IceCyanContainer,
    onPrimaryContainer = DeepOceanNavy,
    secondary = ElectricCyan,
    onSecondary = DeepOceanNavy,
    secondaryContainer = CoolSurfaceVariant,
    onSecondaryContainer = InkNavy,
    tertiary = PulseEmerald,
    onTertiary = Color.White,
    tertiaryContainer = PulseEmeraldContainer,
    onTertiaryContainer = PulseEmeraldDarkContainer,
    error = AlertCoral,
    onError = Color.White,
    errorContainer = AlertCoralContainer,
    onErrorContainer = AlertCoralDarkContainer,
    background = AlabasterCanvas,
    onBackground = InkNavy,
    surface = PureSurface,
    onSurface = InkNavy,
    surfaceVariant = CoolSurfaceVariant,
    onSurfaceVariant = SlateSecondary,
    outline = SubtleOutline,
    outlineVariant = Color(0xFFDEE7F0)
)

private val TelePulseDarkColorScheme = darkColorScheme(
    primary = TelegramAzureLight,
    onPrimary = DeepOceanNavy,
    primaryContainer = DeepCyanContainer,
    onPrimaryContainer = IceCyanContainer,
    secondary = ElectricCyan,
    onSecondary = MidnightCanvas,
    secondaryContainer = NavalSurfaceHigh,
    onSecondaryContainer = Color(0xFFDCEAF8),
    tertiary = PulseEmeraldLight,
    onTertiary = MidnightCanvas,
    tertiaryContainer = PulseEmeraldDarkContainer,
    onTertiaryContainer = PulseEmeraldContainer,
    error = AlertCoralLight,
    onError = MidnightCanvas,
    errorContainer = AlertCoralDarkContainer,
    onErrorContainer = AlertCoralContainer,
    background = MidnightCanvas,
    onBackground = Color(0xFFF0F6FC),
    surface = NavalSurface,
    onSurface = Color(0xFFF0F6FC),
    surfaceVariant = NavalSurfaceHigh,
    onSurfaceVariant = Color(0xFF9BB2C8),
    outline = DarkOutline,
    outlineVariant = Color(0xFF1F3044)
)

val TelePulseShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun TelePulseTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) TelePulseDarkColorScheme else TelePulseLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = TelePulseTypography,
        shapes = TelePulseShapes,
        content = content
    )
}
