package com.drift.todo.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DriftColorRulesTest {
    @Test
    fun coreContrastFloorsMeetWcagTargets() {
        // Non-text boundary: Line must be >= 3:1 against Background, Surface, and BubbleSurface.
        val lineOnBg = DriftColorRules.contrastRatio(DriftColorValues.LINE, DriftColorValues.BACKGROUND)
        val lineOnSurface = DriftColorRules.contrastRatio(DriftColorValues.LINE, DriftColorValues.SURFACE)
        val lineOnBubble = DriftColorRules.contrastRatio(DriftColorValues.LINE, DriftColorValues.BUBBLE_SURFACE)
        assertTrue("Line on Background was $lineOnBg", lineOnBg >= 3.0)
        assertTrue("Line on Surface was $lineOnSurface", lineOnSurface >= 3.0)
        assertTrue("Line on BubbleSurface was $lineOnBubble", lineOnBubble >= 3.0)

        // Focus ring: semi-transparent Focus over CanvasDeep must be >= 3:1.
        val focusRing = DriftColorRules.withAlpha(DriftColorValues.FOCUS, DriftColorValues.FOCUS_RING_ALPHA)
        val focusRingContrast = DriftColorRules.contrastRatio(focusRing, DriftColorValues.CANVAS_DEEP)
        assertTrue("FocusRing on CanvasDeep was $focusRingContrast", focusRingContrast >= 3.0)

        // Completed task title text (#8296B5) on BubbleSurface must be >= 4.5:1 (AA for 13sp text).
        val completedOnBubble = DriftColorRules.contrastRatio(
            DriftColorValues.COMPLETED_TEXT,
            DriftColorValues.BUBBLE_SURFACE,
        )
        assertTrue("CompletedText on BubbleSurface was $completedOnBubble", completedOnBubble >= 4.5)

        // Core text and role accents on Surface/Background must stay well above 4.5:1.
        listOf(
            DriftColorValues.TEXT,
            DriftColorValues.MUTED,
            DriftColorValues.FOCUS,
            DriftColorValues.ALERT,
            DriftColorValues.INFO,
            DriftColorValues.VIOLET,
        ).forEach { ink ->
            val ratio = DriftColorRules.contrastRatio(ink, DriftColorValues.SURFACE)
            assertTrue("Ink 0x${ink.toString(16)} contrast on Surface was $ratio", ratio >= 4.5)
        }
    }

    @Test
    fun categoryColorGuardrailLiftsDarkAndTranslucentColorsAboveThreeToOne() {
        val trickyInputs = listOf(
            0xFF000000L, // pure black
            0xFF0D1422L, // nearly matching bubble surface
            0xFF281216L, // dark maroon
            0xFF102418L, // dark forest
            0x338587FFL, // translucent violet
            0x00000000L, // fully transparent black
        )
        trickyInputs.forEach { raw ->
            val guarded = DriftColorRules.guardCategoryColor(raw, DriftColorValues.BUBBLE_SURFACE)
            val alpha = (guarded ushr 24) and 0xFF
            assertEquals("Guarded color must be opaque", 0xFFL, alpha)
            val ratio = DriftColorRules.contrastRatio(guarded, DriftColorValues.BUBBLE_SURFACE)
            assertTrue("Guarded 0x${raw.toString(16)} -> 0x${guarded.toString(16)} contrast was $ratio", ratio >= 3.0)
        }
    }

    @Test
    fun defaultCategoryPaletteAlreadyClearsGuardrailUnchanged() {
        val palette = listOf(0xFF8587FFL, 0xFFFF987CL, 0xFF67DDC3L, 0xFFD7FF3FL, 0xFFC39BFFL, 0xFF6BC6FFL)
        palette.forEach { color ->
            assertEquals(color, DriftColorRules.guardCategoryColor(color, DriftColorValues.BUBBLE_SURFACE))
            assertTrue(DriftColorRules.contrastRatio(color, DriftColorValues.BUBBLE_SURFACE) >= 3.0)
        }
    }
}
