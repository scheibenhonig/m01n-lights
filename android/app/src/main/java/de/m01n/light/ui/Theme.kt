package de.m01n.light.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

/** Light colours of the lamps themselves, used by the glow and the sliders. */
object LampColors {
    val Warm = Color(0xFFFFB347)   // ~2700 K
    val Cool = Color(0xFFDCEEFF)   // ~6500 K
    val Amber = Color(0xFFFFB938)
    val Honey = Color(0xFFFFD978)
    val Ember = Color(0xFFFF8A3D)
}

private val Dark = darkColorScheme(
    primary = LampColors.Amber,
    onPrimary = Color(0xFF2B1700),
    primaryContainer = Color(0xFF4A3100),
    onPrimaryContainer = Color(0xFFFFDDA6),
    secondary = LampColors.Honey,
    onSecondary = Color(0xFF2E2200),
    secondaryContainer = Color(0xFF3D3120),
    onSecondaryContainer = Color(0xFFF6E1BF),
    tertiary = Color(0xFFBFE3FF),
    onTertiary = Color(0xFF00344F),
    background = Color(0xFF14100B),
    onBackground = Color(0xFFF7EBDD),
    surface = Color(0xFF14100B),
    onSurface = Color(0xFFF7EBDD),
    surfaceVariant = Color(0xFF2B2219),
    onSurfaceVariant = Color(0xFFD4C2A8),
    surfaceContainerLowest = Color(0xFF0F0C08),
    surfaceContainerLow = Color(0xFF1C1610),
    surfaceContainer = Color(0xFF221B14),
    surfaceContainerHigh = Color(0xFF2B2219),
    surfaceContainerHighest = Color(0xFF362B20),
    outline = Color(0xFF9C8B74),
    outlineVariant = Color(0xFF4E4234),
    error = Color(0xFFFFB4A9),
)

private val Light = lightColorScheme(
    primary = Color(0xFF9A5B00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDA6),
    onPrimaryContainer = Color(0xFF301C00),
    secondary = Color(0xFF7A5C14),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE9B8),
    onSecondaryContainer = Color(0xFF261A00),
    tertiary = Color(0xFF2B6484),
    background = Color(0xFFFFF8EF),
    onBackground = Color(0xFF221A10),
    surface = Color(0xFFFFF8EF),
    onSurface = Color(0xFF221A10),
    surfaceVariant = Color(0xFFF3E3CC),
    onSurfaceVariant = Color(0xFF51453A),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFF3E2),
    surfaceContainer = Color(0xFFFCEDD8),
    surfaceContainerHigh = Color(0xFFF7E7CF),
    surfaceContainerHighest = Color(0xFFF1E0C6),
    outline = Color(0xFF84755F),
    outlineVariant = Color(0xFFD7C5AA),
)

private val type = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

val Mono = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)

@Composable
fun M01NTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = type,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(28.dp),
        ),
        content = content,
    )
}
