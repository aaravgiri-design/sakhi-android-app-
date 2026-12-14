package com.sakhi.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// SAKHI palette: near-black background, teal accents, one alarm colour.
val SakhiBackground = Color(0xFF0A0E10)
val SakhiSurface = Color(0xFF111A1D)
val SakhiSurfaceHigh = Color(0xFF162226)
val SakhiOutline = Color(0xFF23343A)
val SakhiTeal = Color(0xFF29D3C2)
val SakhiTealDeep = Color(0xFF0E3A36)
val SakhiTextPrimary = Color(0xFFE9F4F4)
val SakhiTextSecondary = Color(0xFF93A8AC)
val SakhiCrimson = Color(0xFFFF4D66)
val SakhiCrimsonDeep = Color(0xFF2A0A12)
val SakhiAmber = Color(0xFFF5B942)
val SakhiAmberDeep = Color(0xFF2A1E06)

private val SakhiColorScheme = darkColorScheme(
    primary = SakhiTeal,
    onPrimary = Color(0xFF00201C),
    primaryContainer = SakhiTealDeep,
    onPrimaryContainer = Color(0xFFA9FBF2),
    secondary = Color(0xFF7FD6CC),
    onSecondary = Color(0xFF003731),
    secondaryContainer = SakhiTealDeep,
    onSecondaryContainer = Color(0xFFA9FBF2),
    tertiary = SakhiAmber,
    onTertiary = Color(0xFF2A1D00),
    background = SakhiBackground,
    onBackground = SakhiTextPrimary,
    surface = SakhiSurface,
    onSurface = SakhiTextPrimary,
    surfaceVariant = SakhiSurfaceHigh,
    onSurfaceVariant = SakhiTextSecondary,
    outline = SakhiOutline,
    outlineVariant = Color(0xFF1A2629),
    error = SakhiCrimson,
    onError = Color(0xFF2A0008),
    errorContainer = Color(0xFF3A0A14),
    onErrorContainer = Color(0xFFFFD9DF),
    scrim = Color(0xCC000000),
)

private val SakhiTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.4f).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 25.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.2f).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp,
        lineHeight = 26.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 21.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 23.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 1.4.sp,
    ),
)

@Composable
fun SakhiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SakhiColorScheme,
        typography = SakhiTypography,
        content = content,
    )
}
