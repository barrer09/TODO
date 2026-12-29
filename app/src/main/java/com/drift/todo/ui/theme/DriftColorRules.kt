package com.drift.todo.ui.theme

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure ARGB ink values and WCAG contrast math, kept free of Android UI types so JVM tests
 * can lock every contrast floor and category color guardrail without a device.
 */
object DriftColorValues {
    const val BACKGROUND: Long = 0xFF080F20L
    const val CANVAS_DEEP: Long = 0xFF050914L
    const val SURFACE: Long = 0xFF101B31L
    const val BUBBLE_SURFACE: Long = 0xFF10192DL
    const val TEXT: Long = 0xFFF0F4FAL
    const val MUTED: Long = 0xFFA8B6CDL
    // C7: lifted from #6E7D9C (4.30:1) to #8296B5 (5.82:1 on BubbleSurface) so completed
    // 13sp task titles stay above the 4.5:1 AA text floor.
    const val COMPLETED_TEXT: Long = 0xFF8296B5L
    // C7: lifted from #2C3C56 (1.72:1) to #566B8F (>= 3.1:1 on Surface and Background) so
    // non-text boundaries pass the 3:1 UI component contrast floor.
    const val LINE: Long = 0xFF566B8FL
    // C7 color roles:
    // - FOCUS: today ruler, center focus ring, primary active action.
    // - ALERT: overdue deadlines/appointments and errors only.
    // - INFO: neutral status/notices and default uncategorized accent.
    const val FOCUS: Long = 0xFFD7FF3FL
    const val ALERT: Long = 0xFFFFA58FL
    const val VIOLET: Long = 0xFFC2ACFFL
    const val INFO: Long = 0xFF89DDE2L

    // Focus ring alpha raised from 0.36 (2.94:1) to 0.56 (> 4.5:1 on CanvasDeep).
    const val FOCUS_RING_ALPHA: Float = 0.56f
    const val MIN_NON_TEXT_CONTRAST: Double = 3.0
    const val MIN_TEXT_CONTRAST: Double = 4.5
}

object DriftColorRules {
    private const val GUARDRAIL_TARGET_CONTRAST = 3.15
    private const val MIN_VISIBLE_ALPHA = 0.70

    /** WCAG 2.1 relative luminance for an opaque sRGB ARGB color. */
    fun relativeLuminance(argb: Long): Double {
        val r = linearize(((argb ushr 16) and 0xFF) / 255.0)
        val g = linearize(((argb ushr 8) and 0xFF) / 255.0)
        val b = linearize((argb and 0xFF) / 255.0)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** Alpha-composites [fgArgb] over an opaque [bgArgb] and returns an opaque ARGB color. */
    fun compositeOver(fgArgb: Long, bgArgb: Long): Long {
        val alpha = ((fgArgb ushr 24) and 0xFF) / 255.0
        val fgR = ((fgArgb ushr 16) and 0xFF) / 255.0
        val fgG = ((fgArgb ushr 8) and 0xFF) / 255.0
        val fgB = (fgArgb and 0xFF) / 255.0
        val bgR = ((bgArgb ushr 16) and 0xFF) / 255.0
        val bgG = ((bgArgb ushr 8) and 0xFF) / 255.0
        val bgB = (bgArgb and 0xFF) / 255.0
        val outR = (fgR * alpha + bgR * (1.0 - alpha)).coerceIn(0.0, 1.0)
        val outG = (fgG * alpha + bgG * (1.0 - alpha)).coerceIn(0.0, 1.0)
        val outB = (fgB * alpha + bgB * (1.0 - alpha)).coerceIn(0.0, 1.0)
        return packArgb(255, (outR * 255.0).roundToInt(), (outG * 255.0).roundToInt(), (outB * 255.0).roundToInt())
    }

    /** Applies [alpha] in 0..1 to an ARGB color. */
    fun withAlpha(argb: Long, alpha: Float): Long {
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        return (a.toLong() shl 24) or (argb and 0x00FFFFFFL)
    }

    /** WCAG 2.1 contrast ratio between [fgArgb] (composited over [bgArgb] if translucent) and [bgArgb]. */
    fun contrastRatio(fgArgb: Long, bgArgb: Long): Double {
        val fgOpaque = if (((fgArgb ushr 24) and 0xFF) < 255L) compositeOver(fgArgb, bgArgb) else fgArgb
        val l1 = relativeLuminance(fgOpaque)
        val l2 = relativeLuminance(bgArgb)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    /**
     * Category color guardrail (C7): ensures any user-supplied or legacy category color remains
     * visible on dark surfaces by enforcing opaque visibility and lifting dark tones toward
     * higher luminance until the boundary meets at least [minContrast] (default 3:1).
     */
    fun guardCategoryColor(
        argb: Long,
        surfaceArgb: Long = DriftColorValues.BUBBLE_SURFACE,
        minContrast: Double = DriftColorValues.MIN_NON_TEXT_CONTRAST,
    ): Long {
        val alpha = ((argb ushr 24) and 0xFF) / 255.0
        val opaque = if (alpha < MIN_VISIBLE_ALPHA) {
            if ((argb and 0x00FFFFFFL) == 0L) DriftColorValues.INFO else (0xFF000000L or (argb and 0x00FFFFFFL))
        } else {
            0xFF000000L or (argb and 0x00FFFFFFL)
        }
        if (contrastRatio(opaque, surfaceArgb) >= minContrast) return opaque

        val baseR = ((opaque ushr 16) and 0xFF)
        val baseG = ((opaque ushr 8) and 0xFF)
        val baseB = (opaque and 0xFF)
        // Pure near-black has no hue to preserve; fall back to Info cyan.
        if (max(baseR, max(baseG, baseB)) < 12) return DriftColorValues.INFO

        val target = max(minContrast, GUARDRAIL_TARGET_CONTRAST)
        var low = 0.0
        var high = 1.0
        var best = DriftColorValues.INFO
        repeat(16) {
            val mid = (low + high) / 2.0
            val candidate = blendWithWhite(baseR, baseG, baseB, mid)
            if (contrastRatio(candidate, surfaceArgb) >= target) {
                best = candidate
                high = mid
            } else {
                low = mid
            }
        }
        return best
    }

    private fun blendWithWhite(r: Long, g: Long, b: Long, t: Double): Long {
        val nr = (r + (255.0 - r) * t).roundToInt().coerceIn(0, 255)
        val ng = (g + (255.0 - g) * t).roundToInt().coerceIn(0, 255)
        val nb = (b + (255.0 - b) * t).roundToInt().coerceIn(0, 255)
        return packArgb(255, nr, ng, nb)
    }

    private fun linearize(channel: Double): Double =
        if (channel <= 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)

    private fun packArgb(a: Int, r: Int, g: Int, b: Int): Long =
        ((a.toLong() and 0xFF) shl 24) or
            ((r.toLong() and 0xFF) shl 16) or
            ((g.toLong() and 0xFF) shl 8) or
            (b.toLong() and 0xFF)
}
