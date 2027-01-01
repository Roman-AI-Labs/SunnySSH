package com.sunnyssh.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object SunnyColors {
    val Bg = Color(0xFF070B12)
    val BgElevated = Color(0xFF0B111B)
    val Surface = Color(0xFF0F1825)
    val SurfaceHigh = Color(0xFF152233)
    val SurfaceHighest = Color(0xFF1C2C42)
    val Border = Color(0xFF22344C)
    val BorderBright = Color(0xFF33506F)
    val Amber = Color(0xFFFFB224)
    val AmberDeep = Color(0xFF8A5A00)
    val Cyan = Color(0xFF45C8F5)
    val CyanDeep = Color(0xFF0B5E7A)
    val Green = Color(0xFF3DDC97)
    val GreenDeep = Color(0xFF0F4A33)
    val Red = Color(0xFFFF6060)
    val RedDeep = Color(0xFF5A1616)
    val Purple = Color(0xFFB39DFF)
    val Text = Color(0xFFF2F6FB)
    val TextDim = Color(0xFFB7C6D8)
    val Muted = Color(0xFF8498B0)
    val WarningBg = Color(0xFF2B2110)
    val DangerBg = Color(0xFF2A1418)
    val SuccessBg = Color(0xFF0F261F)
    val InfoBg = Color(0xFF102333)
}

private val SunnyScheme = darkColorScheme(
    primary = SunnyColors.Amber,
    onPrimary = Color(0xFF2A1A00),
    primaryContainer = SunnyColors.AmberDeep,
    onPrimaryContainer = Color(0xFFFFE4B5),
    secondary = SunnyColors.Cyan,
    onSecondary = Color(0xFF002333),
    secondaryContainer = SunnyColors.CyanDeep,
    onSecondaryContainer = Color(0xFFC9F1FF),
    tertiary = SunnyColors.Green,
    onTertiary = Color(0xFF003322),
    background = SunnyColors.Bg,
    onBackground = SunnyColors.Text,
    surface = SunnyColors.Surface,
    onSurface = SunnyColors.Text,
    surfaceVariant = SunnyColors.SurfaceHigh,
    onSurfaceVariant = SunnyColors.TextDim,
    surfaceTint = SunnyColors.Amber,
    error = SunnyColors.Red,
    onError = Color(0xFF3A0606),
    errorContainer = SunnyColors.RedDeep,
    onErrorContainer = Color(0xFFFFD9D9),
    outline = SunnyColors.Border,
    outlineVariant = SunnyColors.Border,
    scrim = Color(0xCC000000),
    surfaceBright = SunnyColors.SurfaceHighest,
    surfaceContainer = SunnyColors.BgElevated,
    surfaceContainerHigh = SunnyColors.Surface,
    surfaceContainerHighest = SunnyColors.SurfaceHigh,
    surfaceContainerLow = SunnyColors.BgElevated,
    surfaceContainerLowest = SunnyColors.Bg,
    surfaceDim = SunnyColors.Bg
)

private val SunnyTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 18.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 13.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 10.sp, letterSpacing = 0.3.sp)
)

@Composable
fun SunnySshTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = SunnyScheme, typography = SunnyTypography, content = content)
}
