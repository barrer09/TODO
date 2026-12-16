package com.drift.todo.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Shared ink, not a collection of Material widgets. System fonts retain Chinese fallbacks. */
object DriftColors {
    val Background = Color(0xFF080F20)
    val Surface = Color(0xFF101B31)
    val Text = Color(0xFFF0F4FA)
    val Muted = Color(0xFFA8B6CD)
    val Lime = Color(0xFFD7FF3F)
    val Line = Color(0xFF2C3C56)
    val Coral = Color(0xFFFFA58F)
    val Violet = Color(0xFFC2ACFF)
    val Cyan = Color(0xFF89DDE2)
}

private val DriftTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 34.sp,
        lineHeight = 42.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
        lineHeight = 30.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 24.sp,
    ),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
)

@Composable
fun DriftTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = DriftColors.Lime,
            onPrimary = DriftColors.Background,
            secondary = DriftColors.Cyan,
            onSecondary = DriftColors.Background,
            tertiary = DriftColors.Coral,
            onTertiary = DriftColors.Background,
            background = DriftColors.Background,
            onBackground = DriftColors.Text,
            surface = DriftColors.Surface,
            onSurface = DriftColors.Text,
            surfaceVariant = DriftColors.Surface,
            onSurfaceVariant = DriftColors.Muted,
            outline = DriftColors.Line,
            error = DriftColors.Coral,
        ),
        typography = DriftTypography,
        content = content,
    )
}
