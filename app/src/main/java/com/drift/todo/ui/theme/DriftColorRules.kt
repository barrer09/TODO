package com.drift.todo.ui.theme

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure ARGB ink values for Style 03 "Mist & Glass" (幽蓝柔雾) in Dark mode,
 * kept free of Android UI types so JVM tests lock every WCAG contrast floor.
 */
object DriftColorValues {
    const val BACKGROUND: Long = 0xFF0D1422L
    const val BACKGROUND_MID: Long = 0xFF111A2BL
    const val CANVAS_DEEP: Long = 0xFF0B111DL
    const val SURFACE: Long = 0xFF141E30L
    const val SURFACE_ELEVATED: Long = 0xFF1A263CL
    const val BUBBLE_SURFACE: Long = 0xFF162235L
    const val TEXT: Long = 0xFFEEF4FCL
    const val MUTED: Long = 0xFF9AB0CEL
    const val COMPLETED_TEXT: Long = 0xFF8AA1C0L
    const val FOG_TEXT: Long = 0xFF8FA6C6L
    const val FOG_CHECK_RING: Long = 0xFF7B93B4L
    const val DISABLED_CONTAINER: Long = 0xFF1D2A40L
    const val DISABLED_TEXT: Long = 0xFF94AAC8L
    const val LINE: Long = 0xFF566E92L

    // C7 color roles (Mist & Glass · Dark):
    // - FOCUS: celadon mist ice for focus ring, today ruler, and primary CTA.
    // - ALERT: muted warm coral for overdue deadlines/appointments and errors only.
    // - INFO: soft mist blue for neutral notices and uncategorized accent.
    const val FOCUS: Long = 0xFFB5E4DFL
    const val ON_FOCUS: Long = 0xFF0B1520L
    const val ALERT: Long = 0xFFF29688L
    const val VIOLET: Long = 0xFFB4B8E8L
    const val INFO: Long = 0xFF9CC5ECL

    const val FOCUS_RING_ALPHA: Float = 0.50f
    const val MIN_NON_TEXT_CONTRAST: Double = 3.0
    const val MIN_TEXT_CONTRAST: Double = 4.5
}

/**
 * Pure ARGB ink values for Style 03 "Morning Mist & Glass" (晨雾琉璃) in Light mode.
 */
object DriftLightColorValues {
    const val BACKGROUND: Long = 0xFFEDF2F8L
    const val BACKGROUND_MID: Long = 0xFFE7EEF6L
    const val CANVAS_DEEP: Long = 0xFFF3F6FAL
    const val SURFACE: Long = 0xFFFAFCFFL
    const val SURFACE_ELEVATED: Long = 0xFFEBF1F8L
    const val BUBBLE_SURFACE: Long = 0xFFFFFFFFL
    const val TEXT: Long = 0xFF152236L
    const val MUTED: Long = 0xFF4D617BL
    const val COMPLETED_TEXT: Long = 0xFF556A84L
    const val FOG_TEXT: Long = 0xFF4F647EL
    const val FOG_CHECK_RING: Long = 0xFF5A7290L
    const val DISABLED_CONTAINER: Long = 0xFFD6E0ECL
    const val DISABLED_TEXT: Long = 0xFF3E526BL
    const val LINE: Long = 0xFF758AA4L

    const val FOCUS: Long = 0xFF1B696EL
    const val ON_FOCUS: Long = 0xFFF7FCFCL
    const val ALERT: Long = 0xFFB83929L
    const val VIOLET: Long = 0xFF555E9EL
    const val INFO: Long = 0xFF285F93L

    const val FOCUS_RING_ALPHA: Float = 0.72f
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
     * Bidirectional category color guardrail (C7): ensures any user-supplied or legacy category
     * color remains visible on both dark and light surfaces by enforcing opaque visibility and
     * lifting dark tones on dark surfaces or deepening bright tones on light surfaces until the
     * boundary meets at least [minContrast] (default 3:1).
     */
    fun guardCategoryColor(
        argb: Long,
        surfaceArgb: Long = DriftColorValues.BUBBLE_SURFACE,
        minContrast: Double = DriftColorValues.MIN_NON_TEXT_CONTRAST,
    ): Long {
        val lightSurface = relativeLuminance(surfaceArgb) > 0.5
        val fallback = if (lightSurface) DriftLightColorValues.INFO else DriftColorValues.INFO
        val alpha = ((argb ushr 24) and 0xFF) / 255.0
        val opaque = if (alpha < MIN_VISIBLE_ALPHA) {
            if ((argb and 0x00FFFFFFL) == 0L) fallback else (0xFF000000L or (argb and 0x00FFFFFFL))
        } else {
            0xFF000000L or (argb and 0x00FFFFFFL)
        }
        if (contrastRatio(opaque, surfaceArgb) >= minContrast) return opaque

        val baseR = ((opaque ushr 16) and 0xFF)
        val baseG = ((opaque ushr 8) and 0xFF)
        val baseB = (opaque and 0xFF)

        // Pure near-black on dark surface or near-white on light surface has no hue to preserve.
        if (!lightSurface && max(baseR, max(baseG, baseB)) < 12) return fallback
        if (lightSurface && min(baseR, min(baseG, baseB)) > 243) return fallback

        val target = max(minContrast, GUARDRAIL_TARGET_CONTRAST)
        val targetR = if (lightSurface) 18.0 else 255.0
        val targetG = if (lightSurface) 32.0 else 255.0
        val targetB = if (lightSurface) 52.0 else 255.0

        var low = 0.0
        var high = 1.0
        var best = fallback
        repeat(16) {
            val mid = (low + high) / 2.0
            val candidate = blendToward(baseR, baseG, baseB, targetR, targetG, targetB, mid)
            if (contrastRatio(candidate, surfaceArgb) >= target) {
                best = candidate
                high = mid
            } else {
                low = mid
            }
        }
        return best
    }

    private fun blendToward(
        r: Long,
        g: Long,
        b: Long,
        tr: Double,
        tg: Double,
        tb: Double,
        t: Double,
    ): Long {
        val nr = (r + (tr - r) * t).roundToInt().coerceIn(0, 255)
        val ng = (g + (tg - g) * t).roundToInt().coerceIn(0, 255)
        val nb = (b + (tb - b) * t).roundToInt().coerceIn(0, 255)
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
