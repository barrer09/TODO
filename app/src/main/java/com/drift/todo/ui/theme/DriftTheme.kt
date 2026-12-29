package com.drift.todo.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.drift.todo.R

/**
 * Bundled Noto Sans SC (思源黑体, SIL OFL 1.1) variable font covering Light through Bold
 * on API 26+, paired with OpenType tabular numerals (`tnum`) for crisp date/count alignment.
 */
@OptIn(ExperimentalTextApi::class)
object DriftFonts {
    const val TABULAR_NUMBERS: String = "tnum"

    val Sans: FontFamily = FontFamily(
        Font(
            resId = R.font.noto_sans_sc_vf,
            weight = FontWeight.Light,
            variationSettings = FontVariation.Settings(FontVariation.weight(300)),
        ),
        Font(
            resId = R.font.noto_sans_sc_vf,
            weight = FontWeight.Normal,
            variationSettings = FontVariation.Settings(FontVariation.weight(400)),
        ),
        Font(
            resId = R.font.noto_sans_sc_vf,
            weight = FontWeight.Medium,
            variationSettings = FontVariation.Settings(FontVariation.weight(500)),
        ),
        Font(
            resId = R.font.noto_sans_sc_vf,
            weight = FontWeight.SemiBold,
            variationSettings = FontVariation.Settings(FontVariation.weight(600)),
        ),
        Font(
            resId = R.font.noto_sans_sc_vf,
            weight = FontWeight.Bold,
            variationSettings = FontVariation.Settings(FontVariation.weight(700)),
        ),
    )
}

/** Shared ink, not a collection of Material widgets. */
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

private val BaseTypography = Typography()

internal val DriftTypography = Typography(
    displayLarge = BaseTypography.displayLarge.copy(
        fontFamily = DriftFonts.Sans,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    displayMedium = BaseTypography.displayMedium.copy(
        fontFamily = DriftFonts.Sans,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    displaySmall = BaseTypography.displaySmall.copy(
        fontFamily = DriftFonts.Sans,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    headlineLarge = TextStyle(
        fontFamily = DriftFonts.Sans,
        fontWeight = FontWeight.Medium,
        fontSize = 34.sp,
        lineHeight = 42.sp,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    headlineMedium = BaseTypography.headlineMedium.copy(
        fontFamily = DriftFonts.Sans,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    headlineSmall = BaseTypography.headlineSmall.copy(
        fontFamily = DriftFonts.Sans,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    titleLarge = TextStyle(
        fontFamily = DriftFonts.Sans,
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
        lineHeight = 30.sp,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    titleMedium = TextStyle(
        fontFamily = DriftFonts.Sans,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 24.sp,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    titleSmall = BaseTypography.titleSmall.copy(
        fontFamily = DriftFonts.Sans,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    bodyLarge = TextStyle(
        fontFamily = DriftFonts.Sans,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    bodyMedium = TextStyle(
        fontFamily = DriftFonts.Sans,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    bodySmall = TextStyle(
        fontFamily = DriftFonts.Sans,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    labelLarge = TextStyle(
        fontFamily = DriftFonts.Sans,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    labelMedium = BaseTypography.labelMedium.copy(
        fontFamily = DriftFonts.Sans,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
    ),
    labelSmall = BaseTypography.labelSmall.copy(
        fontFamily = DriftFonts.Sans,
        fontFeatureSettings = DriftFonts.TABULAR_NUMBERS,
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
