package com.fanmeng.codexquota.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val WarmScheme = lightColorScheme(
    primary = Color(0xFF103B30),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE1EBE0),
    onPrimaryContainer = Color(0xFF103B30),
    secondary = Color(0xFF9E4B0B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF9E7D2),
    onSecondaryContainer = Color(0xFF744013),
    tertiary = Color(0xFF506126),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE9EDD7),
    onTertiaryContainer = Color(0xFF3F511B),
    background = Color(0xFFF4EEE6),
    onBackground = Color(0xFF15231E),
    surface = Color(0xFFFFFBF6),
    onSurface = Color(0xFF16241F),
    surfaceVariant = Color(0xFFF1EBE2),
    onSurfaceVariant = Color(0xFF615952),
    surfaceContainerLowest = Color(0xFFFFFDF9),
    surfaceContainerLow = Color(0xFFFCF8F2),
    surfaceContainer = Color(0xFFFAF6EF),
    surfaceContainerHigh = Color(0xFFF5EFE7),
    surfaceContainerHighest = Color(0xFFEBE3D9),
    outline = Color(0xFF8A7B70),
    outlineVariant = Color(0xFFE2D8CC),
    error = Color(0xFF9F3026),
    onError = Color.White,
    errorContainer = Color(0xFFF8DED8),
    onErrorContainer = Color(0xFF84291E)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(17.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

private val AppTypography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp)
)

@Composable
fun CodexQuotaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = WarmScheme, shapes = AppShapes, typography = AppTypography, content = content)
}
