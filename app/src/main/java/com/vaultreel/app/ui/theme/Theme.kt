package com.vaultreel.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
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

val VaultBgDark = Color(0xFF0A0B0F)
val VaultSurfaceDark = Color(0xFF141720)
val VaultSurfaceVariantDark = Color(0xFF1D2230)
val VaultOutlineDark = Color(0xFF2B3245)

val VaultAccentBlue = Color(0xFF4C8BF5)
val VaultAccentTeal = Color(0xFF2DD4BF)
val VaultRed = Color(0xFFE53935)
val VaultRedDarkContainer = Color(0xFF2A1216)
val VaultRedLightContainer = Color(0xFFFFE6E6)

private val DarkColors = darkColorScheme(
    primary = VaultAccentBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E3A6D),
    onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = VaultAccentTeal,
    onSecondary = Color(0xFF03231F),
    background = VaultBgDark,
    onBackground = Color(0xFFF2F4F8),
    surface = VaultSurfaceDark,
    onSurface = Color(0xFFF2F4F8),
    surfaceVariant = VaultSurfaceVariantDark,
    onSurfaceVariant = Color(0xFFA7B0C4),
    outline = VaultOutlineDark,
    error = VaultRed,
    onError = Color.White
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF0F295C),
    secondary = Color(0xFF0D9488),
    onSecondary = Color.White,
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF11141C),
    surface = Color.White,
    onSurface = Color(0xFF11141C),
    surfaceVariant = Color(0xFFE9EDF5),
    onSurfaceVariant = Color(0xFF4B5568),
    outline = Color(0xFFD0D7E3),
    error = VaultRed,
    onError = Color.White
)

private val VaultTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

private val VaultShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun VaultReelTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = VaultTypography,
        shapes = VaultShapes,
        content = content
    )
}
