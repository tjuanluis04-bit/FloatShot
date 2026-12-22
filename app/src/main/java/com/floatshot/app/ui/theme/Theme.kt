package com.floatshot.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Paleta propia de FloatShot (más completa que la de Material: degradado de marca, estados…). */
@Immutable
data class FSColors(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val line: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accentA: Color,
    val accentB: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
) {
    /** Degradado de marca (violeta → cian). */
    val accent: Brush get() = Brush.linearGradient(listOf(accentA, accentB))
}

private val DarkFS = FSColors(
    isDark = true,
    bg = Color(0xFF0A0E1A),
    surface = Color(0xFF121A2E),
    surfaceHigh = Color(0xFF1A2440),
    line = Color(0xFF26324F),
    textPrimary = Color(0xFFEAF0FF),
    textSecondary = Color(0xFF9AA7C7),
    textTertiary = Color(0xFF6B7899),
    accentA = Color(0xFF7C5CFF),
    accentB = Color(0xFF22D3EE),
    success = Color(0xFF34D399),
    warning = Color(0xFFFBBF24),
    danger = Color(0xFFFB7185),
)

private val LightFS = FSColors(
    isDark = false,
    bg = Color(0xFFF4F6FC),
    surface = Color(0xFFFFFFFF),
    surfaceHigh = Color(0xFFEEF1FA),
    line = Color(0xFFDCE2F2),
    textPrimary = Color(0xFF0E1530),
    textSecondary = Color(0xFF4B5878),
    textTertiary = Color(0xFF7A86A5),
    accentA = Color(0xFF6A48F5),
    accentB = Color(0xFF0EA5C6),
    success = Color(0xFF10B981),
    warning = Color(0xFFD97706),
    danger = Color(0xFFE11D48),
)

private val LocalFSColors = staticCompositionLocalOf { DarkFS }

/** Acceso corto: `FS.colors.accentA` dentro de cualquier @Composable. */
object FS {
    val colors: FSColors
        @Composable
        @ReadOnlyComposable
        get() = LocalFSColors.current
}

private val FSTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.6).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp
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
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp
    ),
)

@Composable
fun FloatShotTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val fs = if (darkTheme) DarkFS else LightFS
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = fs.accentA,
            onPrimary = Color.White,
            secondary = fs.accentB,
            background = fs.bg,
            onBackground = fs.textPrimary,
            surface = fs.surface,
            onSurface = fs.textPrimary,
            outline = fs.line,
            error = fs.danger,
        )
    } else {
        lightColorScheme(
            primary = fs.accentA,
            onPrimary = Color.White,
            secondary = fs.accentB,
            background = fs.bg,
            onBackground = fs.textPrimary,
            surface = fs.surface,
            onSurface = fs.textPrimary,
            outline = fs.line,
            error = fs.danger,
        )
    }
    CompositionLocalProvider(LocalFSColors provides fs) {
        MaterialTheme(colorScheme = scheme, typography = FSTypography, content = content)
    }
}
