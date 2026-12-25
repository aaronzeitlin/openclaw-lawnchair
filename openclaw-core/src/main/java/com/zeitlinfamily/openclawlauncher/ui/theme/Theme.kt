package com.zeitlinfamily.openclawlauncher.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object LauncherColors {
    // Subtle translucent surfaces so the Android wallpaper shines through (Lawnchair / Pixel style)
    val WallpaperScrimTop = Color(0x55000000)
    val WallpaperScrimBottom = Color(0x88000000)
    val SecondaryPageScrim = Color(0xCC0A0E14)
    val Obsidian = Color(0xCC090D14)
    val SolidObsidian = Color(0xFF0B0F16)

    val GlassPill = Color(0x99141A24)
    val GlassPillActive = Color(0xCC1E293B)
    val Surface = Color(0xB8131923)
    val SurfaceElevated = Color(0xD91A2230)
    val Border = Color(0x2EFFFFFF)
    val BorderSubtle = Color(0x1AFFFFFF)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xCCCBD5E1)
    val TextMuted = Color(0x9994A3B8)

    val OpenClawCyan = Color(0xFF7DD3FC)
    val HomeEmerald = Color(0xFF6EE7B7)
    val WarmAmber = Color(0xFFFCD34D)
    val AlertCoral = Color(0xFFFDA4AF)
}

private val DarkLauncherColorScheme = darkColorScheme(
    primary = LauncherColors.OpenClawCyan,
    onPrimary = Color(0xFF07131D),
    secondary = LauncherColors.HomeEmerald,
    onSecondary = Color(0xFF051A13),
    tertiary = LauncherColors.WarmAmber,
    background = Color.Transparent,
    onBackground = LauncherColors.TextPrimary,
    surface = LauncherColors.Surface,
    onSurface = LauncherColors.TextPrimary,
    surfaceVariant = LauncherColors.SurfaceElevated,
    onSurfaceVariant = LauncherColors.TextSecondary,
    outline = LauncherColors.Border,
    error = LauncherColors.AlertCoral
)

private val LauncherTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Light,
        fontSize = 56.sp,
        letterSpacing = (-2.0).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        letterSpacing = 0.1.sp
    )
)

@Composable
fun OpenClawLauncherTheme(
    useDynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = if (useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dynamic = dynamicDarkColorScheme(context)
        dynamic.copy(
            background = Color.Transparent,
            surface = dynamic.surface.copy(alpha = 0.78f),
            surfaceVariant = dynamic.surfaceVariant.copy(alpha = 0.86f)
        )
    } else {
        DarkLauncherColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = LauncherTypography,
        content = content
    )
}
