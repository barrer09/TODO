package com.drift.todo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.drift.todo.R

/**
 * Bundled Noto Sans SC (思源黑体, SIL OFL 1.1) variable font covering Light through Bold
 * on API 26+, loaded asynchronously so startup frames are never blocked by font parsing,
 * paired with OpenType tabular numerals (`tnum`) for crisp date/count alignment.
 */
@OptIn(ExperimentalTextApi::class)
object DriftFonts {
    const val TABULAR_NUMBERS: String = "tnum"

    val Sans: FontFamily = FontFamily(
        Font(
            resId = R.font.noto_sans_sc_vf,
            weight = FontWeight.Light,
            style = FontStyle.Normal,
            loadingStrategy = FontLoadingStrategy.Async,
            variationSettings = FontVariation.Settings(FontVariation.weight(300)),
        ),
        Font(
            resId = R.font.noto_sans_sc_vf,
            weight = FontWeight.Normal,
            style = FontStyle.Normal,
            loadingStrategy = FontLoadingStrategy.Async,
            variationSettings = FontVariation.Settings(FontVariation.weight(400)),
        ),
        Font(
            resId = R.font.noto_sans_sc_vf,
            weight = FontWeight.Medium,
            style = FontStyle.Normal,
            loadingStrategy = FontLoadingStrategy.Async,
            variationSettings = FontVariation.Settings(FontVariation.weight(500)),
        ),
        Font(
            resId = R.font.noto_sans_sc_vf,
            weight = FontWeight.SemiBold,
            style = FontStyle.Normal,
            loadingStrategy = FontLoadingStrategy.Async,
            variationSettings = FontVariation.Settings(FontVariation.weight(600)),
        ),
        Font(
            resId = R.font.noto_sans_sc_vf,
            weight = FontWeight.Bold,
            style = FontStyle.Normal,
            loadingStrategy = FontLoadingStrategy.Async,
            variationSettings = FontVariation.Settings(FontVariation.weight(700)),
        ),
    )
}

/**
 * Complete color tokens for Style 03 "Mist & Glass" (幽蓝柔雾), supporting both Dark and Light modes.
 */
@Immutable
data class DriftPalette(
    val isDark: Boolean,
    val background: Color,
    val backgroundMid: Color,
    val canvasDeep: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val bubbleSurface: Color,
    val bubbleSurfaceArgb: Long,
    val guardSurfaceArgb: Long,
    val canvasDeepArgb: Long,
    val text: Color,
    val muted: Color,
    val completedText: Color,
    val fogText: Color,
    val fogCheckRing: Color,
    val disabledContainer: Color,
    val disabledText: Color,
    val line: Color,
    val focus: Color,
    val onFocus: Color,
    val focusRing: Color,
    val focusButtonTop: Color,
    val focusButtonBottom: Color,
    val alert: Color,
    val info: Color,
    val violet: Color,
    val mistGlowPrimary: Color,
    val mistGlowSecondary: Color,
    val orbitLine: Color,
    val orbGlassTop: Color,
    val orbGlassBottom: Color,
    val orbBorder: Color,
    val orbEmptyBorder: Color,
    val pillFill: Color,
    val pillBorder: Color,
    val pillHighFillTop: Color,
    val pillHighFillBottom: Color,
    val pillHighBorder: Color,
    val pillOverdueFill: Color,
    val pillFogFill: Color,
    val pillFogBorder: Color,
    val pillCheckRing: Color,
    val chipActiveFill: Color,
    val chipActiveBorder: Color,
    val switchOffTrack: Color,
    val switchOffThumb: Color,
) {
    fun guardCategoryColor(argb: Long, surfaceArgb: Long = guardSurfaceArgb): Color =
        Color(DriftColorRules.guardCategoryColor(argb, surfaceArgb, DriftColorValues.MIN_NON_TEXT_CONTRAST))

    fun guardCategoryTextColor(argb: Long, surfaceArgb: Long = guardSurfaceArgb): Color =
        Color(DriftColorRules.guardCategoryColor(argb, surfaceArgb, DriftColorValues.MIN_TEXT_CONTRAST))
}

val DarkMistPalette = DriftPalette(
    isDark = true,
    background = Color(DriftColorValues.BACKGROUND),
    backgroundMid = Color(DriftColorValues.BACKGROUND_MID),
    canvasDeep = Color(DriftColorValues.CANVAS_DEEP),
    surface = Color(DriftColorValues.SURFACE),
    surfaceElevated = Color(DriftColorValues.SURFACE_ELEVATED),
    bubbleSurface = Color(DriftColorValues.BUBBLE_SURFACE),
    bubbleSurfaceArgb = DriftColorValues.BUBBLE_SURFACE,
    guardSurfaceArgb = DriftColorValues.BUBBLE_SURFACE,
    canvasDeepArgb = DriftColorValues.CANVAS_DEEP,
    text = Color(DriftColorValues.TEXT),
    muted = Color(DriftColorValues.MUTED),
    completedText = Color(DriftColorValues.COMPLETED_TEXT),
    fogText = Color(DriftColorValues.FOG_TEXT),
    fogCheckRing = Color(DriftColorValues.FOG_CHECK_RING),
    disabledContainer = Color(DriftColorValues.DISABLED_CONTAINER),
    disabledText = Color(DriftColorValues.DISABLED_TEXT),
    line = Color(DriftColorValues.LINE),
    focus = Color(DriftColorValues.FOCUS),
    onFocus = Color(DriftColorValues.ON_FOCUS),
    focusRing = Color(DriftColorValues.FOCUS).copy(alpha = DriftColorValues.FOCUS_RING_ALPHA),
    focusButtonTop = Color(0xFFCDECE8),
    focusButtonBottom = Color(0xFFA6D8DD),
    alert = Color(DriftColorValues.ALERT),
    info = Color(DriftColorValues.INFO),
    violet = Color(DriftColorValues.VIOLET),
    mistGlowPrimary = Color(0xFF6E98D4).copy(alpha = 0.16f),
    mistGlowSecondary = Color(0xFF7EB2C2).copy(alpha = 0.12f),
    orbitLine = Color(0xFFBAD6FF).copy(alpha = 0.10f),
    orbGlassTop = Color(0xFFD7E8FF).copy(alpha = 0.13f),
    orbGlassBottom = Color(0xFF96B4DC).copy(alpha = 0.045f),
    orbBorder = Color(0xFFCDE2FF).copy(alpha = 0.22f),
    orbEmptyBorder = Color(0xFFBAD6FF).copy(alpha = 0.12f),
    pillFill = Color(0xFFCDE0FA).copy(alpha = 0.09f),
    pillBorder = Color(0xFFCDE0FA).copy(alpha = 0.20f),
    pillHighFillTop = Color(0xFFB0E8E2).copy(alpha = 0.20f),
    pillHighFillBottom = Color(0xFF82C0D0).copy(alpha = 0.10f),
    pillHighBorder = Color(0xFFB0E8E2).copy(alpha = 0.56f),
    pillOverdueFill = Color(0xFFF08A7B).copy(alpha = 0.13f),
    pillFogFill = Color(0xFFA0B8D8).copy(alpha = 0.055f),
    pillFogBorder = Color(0xFFAAC2E0).copy(alpha = 0.24f),
    pillCheckRing = Color(0xFFBED6F4).copy(alpha = 0.58f),
    chipActiveFill = Color(0xFFBAD6FF).copy(alpha = 0.15f),
    chipActiveBorder = Color(0xFFC4DEFF).copy(alpha = 0.26f),
    switchOffTrack = Color(0xFF22314A),
    switchOffThumb = Color(0xFF9AB0CE),
)

val LightMistPalette = DriftPalette(
    isDark = false,
    background = Color(DriftLightColorValues.BACKGROUND),
    backgroundMid = Color(DriftLightColorValues.BACKGROUND_MID),
    canvasDeep = Color(DriftLightColorValues.CANVAS_DEEP),
    surface = Color(DriftLightColorValues.SURFACE),
    surfaceElevated = Color(DriftLightColorValues.SURFACE_ELEVATED),
    bubbleSurface = Color(DriftLightColorValues.BUBBLE_SURFACE),
    bubbleSurfaceArgb = DriftLightColorValues.BUBBLE_SURFACE,
    guardSurfaceArgb = DriftLightColorValues.BACKGROUND_MID,
    canvasDeepArgb = DriftLightColorValues.CANVAS_DEEP,
    text = Color(DriftLightColorValues.TEXT),
    muted = Color(DriftLightColorValues.MUTED),
    completedText = Color(DriftLightColorValues.COMPLETED_TEXT),
    fogText = Color(DriftLightColorValues.FOG_TEXT),
    fogCheckRing = Color(DriftLightColorValues.FOG_CHECK_RING),
    disabledContainer = Color(DriftLightColorValues.DISABLED_CONTAINER),
    disabledText = Color(DriftLightColorValues.DISABLED_TEXT),
    line = Color(DriftLightColorValues.LINE),
    focus = Color(DriftLightColorValues.FOCUS),
    onFocus = Color(DriftLightColorValues.ON_FOCUS),
    focusRing = Color(DriftLightColorValues.FOCUS).copy(alpha = DriftLightColorValues.FOCUS_RING_ALPHA),
    focusButtonTop = Color(0xFF227B80),
    focusButtonBottom = Color(0xFF196166),
    alert = Color(DriftLightColorValues.ALERT),
    info = Color(DriftLightColorValues.INFO),
    violet = Color(DriftLightColorValues.VIOLET),
    mistGlowPrimary = Color(0xFF7CA8DE).copy(alpha = 0.16f),
    mistGlowSecondary = Color(0xFF6DB8BC).copy(alpha = 0.13f),
    orbitLine = Color(0xFF2C4D75).copy(alpha = 0.10f),
    orbGlassTop = Color(0xFFFFFFFF).copy(alpha = 0.92f),
    orbGlassBottom = Color(0xFFE7EFF9).copy(alpha = 0.78f),
    orbBorder = Color(0xFF426791).copy(alpha = 0.18f),
    orbEmptyBorder = Color(0xFF426791).copy(alpha = 0.16f),
    pillFill = Color(0xFFFFFFFF).copy(alpha = 0.92f),
    pillBorder = Color(0xFF3E6088).copy(alpha = 0.18f),
    pillHighFillTop = Color(0xFFE2F3F2),
    pillHighFillBottom = Color(0xFFD5ECEC),
    pillHighBorder = Color(0xFF1B696E).copy(alpha = 0.65f),
    pillOverdueFill = Color(0xFFFFF3F1),
    pillFogFill = Color(0xFFF3F6FA).copy(alpha = 0.88f),
    pillFogBorder = Color(0xFF556A84).copy(alpha = 0.34f),
    pillCheckRing = Color(0xFF5B7392),
    chipActiveFill = Color(0xFF1B696E).copy(alpha = 0.12f),
    chipActiveBorder = Color(0xFF1B696E).copy(alpha = 0.32f),
    switchOffTrack = Color(0xFFD1DCE9),
    switchOffThumb = Color(0xFF536680),
)

val LocalDriftPalette = staticCompositionLocalOf { DarkMistPalette }

/** Static default ink references kept for non-composable callers and backwards compatibility. */
object DriftColors {
    val Background = DarkMistPalette.background
    val CanvasDeep = DarkMistPalette.canvasDeep
    val Surface = DarkMistPalette.surface
    val BubbleSurface = DarkMistPalette.bubbleSurface
    val Text = DarkMistPalette.text
    val Muted = DarkMistPalette.muted
    val CompletedText = DarkMistPalette.completedText
    val Line = DarkMistPalette.line

    val Focus = DarkMistPalette.focus
    val FocusRing = DarkMistPalette.focusRing
    val Alert = DarkMistPalette.alert
    val Info = DarkMistPalette.info

    val Lime = Focus
    val Coral = Alert
    val Violet = DarkMistPalette.violet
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
fun DriftTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkMistPalette else LightMistPalette
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.focus,
            onPrimary = palette.onFocus,
            secondary = palette.info,
            onSecondary = palette.onFocus,
            tertiary = palette.alert,
            onTertiary = palette.onFocus,
            background = palette.background,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.muted,
            outline = palette.line,
            error = palette.alert,
        )
    } else {
        lightColorScheme(
            primary = palette.focus,
            onPrimary = palette.onFocus,
            secondary = palette.info,
            onSecondary = palette.onFocus,
            tertiary = palette.alert,
            onTertiary = palette.onFocus,
            background = palette.background,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.muted,
            outline = palette.line,
            error = palette.alert,
        )
    }

    CompositionLocalProvider(LocalDriftPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = DriftTypography,
            content = content,
        )
    }
}
