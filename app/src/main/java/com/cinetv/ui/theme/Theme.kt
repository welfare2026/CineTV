package com.cinetv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme

val CineRed = Color(0xFFE50914)
val CineBackground = Color(0xFF0B0B0F)
val CineSurface = Color(0xFF1A1A22)
val CineMuted = Color(0xFFB3B3B3)
val BadgeGold = Color(0xFFF5C518)

private val colors = darkColorScheme(
    primary = CineRed,
    onPrimary = Color.White,
    background = CineBackground,
    onBackground = Color.White,
    surface = CineSurface,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF26262E),
    onSurfaceVariant = CineMuted,
    border = Color.White,
)

// Sized for a 10-foot viewing distance.
private val typography = Typography(
    displaySmall = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 18.sp),
    bodyMedium = TextStyle(fontSize = 16.sp),
    labelLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold),
)

@Composable
fun CineTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, typography = typography, content = content)
