package com.ankit.batterytwin.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Tw {
    val bg = Color(0xFF0B1220)
    val surface = Color(0xFF121A2B)
    val surface2 = Color(0xFF1A2438)
    val stroke = Color(0xFF26324A)
    val text = Color(0xFFE5E9F0)
    val muted = Color(0xFF8FA0BA)
    val green = Color(0xFF34D399)
    val cyan = Color(0xFF38BDF8)
    val amber = Color(0xFFFBBF24)
    val red = Color(0xFFF87171)
    val violet = Color(0xFFA78BFA)
}

private val scheme = darkColorScheme(
    primary = Tw.green,
    onPrimary = Color(0xFF052E1F),
    secondary = Tw.cyan,
    onSecondary = Color(0xFF062235),
    tertiary = Tw.amber,
    background = Tw.bg,
    onBackground = Tw.text,
    surface = Tw.surface,
    onSurface = Tw.text,
    surfaceVariant = Tw.surface2,
    onSurfaceVariant = Tw.muted,
    surfaceContainer = Tw.surface,
    surfaceContainerHigh = Tw.surface2,
    surfaceContainerHighest = Tw.surface2,
    surfaceContainerLow = Tw.surface,
    outline = Tw.stroke,
    outlineVariant = Tw.stroke,
    error = Tw.red,
)

private val type = Typography(
    headlineLarge = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
)

@Composable
fun BatteryTwinTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}
