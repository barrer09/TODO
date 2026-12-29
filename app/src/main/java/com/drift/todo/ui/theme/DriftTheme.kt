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
    val Background = Color(DriftColorValues.BACKGROUND)
    val CanvasDeep = Color(DriftColorValues.CANVAS_DEEP)
    val Surface = Color(DriftColorValues.SURFACE)
    val BubbleSurface = Color(DriftColorValues.BUBBLE_SURFACE)
    val Text = Color(DriftColorValues.TEXT)
    val Muted = Color(DriftColorValues.MUTED)
    val CompletedText = Color(DriftColorValues.COMPLETED_TEXT)
    val Line = Color(DriftColorValues.LINE)

    // C7 color roles
    val Focus = Color(DriftColorValues.FOCUS)
    val FocusRing = Focus.copy(alpha = DriftColorValues.FOCUS_RING_ALPHA)
    val Alert = Color(DriftColorValues.ALERT)
    val Info = Color(DriftColorValues.INFO)

    // Legacy palette aliases kept for existing references
    val Lime = Focus
    val Coral = Alert
    val Violet = Color(DriftColorValues.VIOLET)
    val Cyan = Info

    fun guardCategoryColor(
        argb: Long,
        surfaceArgb: Long = DriftColorValues.BUBBLE_SURFACE,
    ): Color = Color(DriftColorRules.guardCategoryColor(argb, surfaceArgb))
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
            primary = DriftColors.Focus,
            onPrimary = DriftColors.Background,
            secondary = DriftColors.Info,
            onSecondary = DriftColors.Background,
            tertiary = DriftColors.Alert,
            onTertiary = DriftColors.Background,
            background = DriftColors.Background,
            onBackground = DriftColors.Text,
            surface = DriftColors.Surface,
            onSurface = DriftColors.Text,
            surfaceVariant = DriftColors.Surface,
            onSurfaceVariant = DriftColors.Muted,
            outline = DriftColors.Line,
            error = DriftColors.Alert,
        ),
        typography = DriftTypography,
        content = content,
    )
}
