package com.scaller.premium.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val ElectricBlue = Color(0xFF246BE8)
val EmeraldGreen = Color(0xFF00C896)
val AcceptGreen = Color(0xFF087F5B)
val DeclineRed = Color(0xFFCF314B)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9DC3FF), onPrimary = Color(0xFF092E62),
    primaryContainer = Color(0xFF123564), onPrimaryContainer = Color(0xFFD5E5FF),
    secondary = Color(0xFF81D4CB), onSecondary = Color(0xFF003731),
    secondaryContainer = Color(0xFF163B39), onSecondaryContainer = Color(0xFFB6F1E7),
    background = Color(0xFF03060C), onBackground = Color(0xFFF1F5FD),
    surface = Color(0xFF101722), onSurface = Color(0xFFF1F5FD),
    surfaceVariant = Color(0xFF192332), onSurfaceVariant = Color(0xFFA9B7CC),
    outline = Color(0xFF55657C), outlineVariant = Color(0xFF293649),
    error = Color(0xFFFFB2BB), onError = Color(0xFF65091D),
    errorContainer = Color(0xFF501A26), onErrorContainer = Color(0xFFFFD9DE),
)
private val LightColors = lightColorScheme(
    primary = Color(0xFF0057BA), onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E7FF), onPrimaryContainer = Color(0xFF0B2B57),
    secondary = Color(0xFF006B5E), onSecondary = Color.White,
    secondaryContainer = Color(0xFFBFEEE3), onSecondaryContainer = Color(0xFF00382F),
    background = Color(0xFFF5F8FF), onBackground = Color(0xFF0D1A2D),
    surface = Color.White, onSurface = Color(0xFF0D1A2D),
    surfaceVariant = Color(0xFFE7EDF7), onSurfaceVariant = Color(0xFF48586E),
    outline = Color(0xFF65768D), outlineVariant = Color(0xFFCED8E8),
)

private val EmeraldColors = darkColorScheme(
    primary = Color(0xFF43E6B0), onPrimary = Color(0xFF002C20),
    primaryContainer = Color(0xFF073B2C), onPrimaryContainer = Color(0xFFC0FFE4),
    secondary = Color(0xFF9ADBC5), onSecondary = Color(0xFF00382A),
    secondaryContainer = Color(0xFF163C30), onSecondaryContainer = Color(0xFFC1EFDC),
    background = Color.Black, onBackground = Color(0xFFF0F9F5),
    surface = Color(0xFF0B1510), onSurface = Color(0xFFF0F9F5),
    surfaceVariant = Color(0xFF17271F), onSurfaceVariant = Color(0xFFA7BDB0),
    outline = Color(0xFF5B7567), outlineVariant = Color(0xFF253A2F),
    error = Color(0xFFFFB2BB), onError = Color(0xFF65091D),
    errorContainer = Color(0xFF501A26), onErrorContainer = Color(0xFFFFD9DE),
)

@Composable
fun SCallerTheme(appearance: String = "dark", content: @Composable () -> Unit) {
    val dark = when (appearance) { "light" -> false; "system" -> isSystemInDarkTheme(); else -> true }
    MaterialTheme(
        colorScheme = if (appearance == "emerald") EmeraldColors else if (dark) DarkColors else LightColors,
        typography = Typography(
            displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Light, fontSize = 48.sp, lineHeight = 56.sp),
            headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 38.sp),
            headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 33.sp),
            titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 28.sp),
            titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 23.sp),
            bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
            bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
            labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
            labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = .6.sp),
        ), content = content,
    )
}
