package com.drift.todo.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DriftColorRulesTest {
    @Test
    fun darkMistPaletteContrastFloorsMeetWcagTargets() {
        val lineOnBg = DriftColorRules.contrastRatio(DriftColorValues.LINE, DriftColorValues.BACKGROUND)
        val lineOnSurface = DriftColorRules.contrastRatio(DriftColorValues.LINE, DriftColorValues.SURFACE)
        val lineOnBubble = DriftColorRules.contrastRatio(DriftColorValues.LINE, DriftColorValues.BUBBLE_SURFACE)
        assertTrue("Dark Line on Background was $lineOnBg", lineOnBg >= 3.0)
        assertTrue("Dark Line on Surface was $lineOnSurface", lineOnSurface >= 3.0)
        assertTrue("Dark Line on BubbleSurface was $lineOnBubble", lineOnBubble >= 3.0)

        val focusRing = DriftColorRules.withAlpha(DriftColorValues.FOCUS, DriftColorValues.FOCUS_RING_ALPHA)
        val focusRingContrast = DriftColorRules.contrastRatio(focusRing, DriftColorValues.CANVAS_DEEP)
        assertTrue("Dark FocusRing on CanvasDeep was $focusRingContrast", focusRingContrast >= 3.0)

        val completedOnBubble = DriftColorRules.contrastRatio(
            DriftColorValues.COMPLETED_TEXT,
            DriftColorValues.BUBBLE_SURFACE,
        )
        assertTrue("Dark CompletedText on BubbleSurface was $completedOnBubble", completedOnBubble >= 4.5)

        val onFocusContrast = DriftColorRules.contrastRatio(DriftColorValues.ON_FOCUS, DriftColorValues.FOCUS)
        assertTrue("Dark OnFocus on Focus was $onFocusContrast", onFocusContrast >= 4.5)

        listOf(
            DriftColorValues.TEXT,
            DriftColorValues.MUTED,
            DriftColorValues.FOCUS,
            DriftColorValues.ALERT,
            DriftColorValues.INFO,
            DriftColorValues.VIOLET,
        ).forEach { ink ->
            val ratio = DriftColorRules.contrastRatio(ink, DriftColorValues.SURFACE)
            assertTrue("Dark ink 0x${ink.toString(16)} contrast on Surface was $ratio", ratio >= 4.5)
        }
    }

    @Test
    fun lightMistPaletteContrastFloorsMeetWcagTargets() {
        val lineOnBg = DriftColorRules.contrastRatio(DriftLightColorValues.LINE, DriftLightColorValues.BACKGROUND)
        val lineOnSurface = DriftColorRules.contrastRatio(DriftLightColorValues.LINE, DriftLightColorValues.SURFACE)
        val lineOnBubble = DriftColorRules.contrastRatio(DriftLightColorValues.LINE, DriftLightColorValues.BUBBLE_SURFACE)
        assertTrue("Light Line on Background was $lineOnBg", lineOnBg >= 3.0)
        assertTrue("Light Line on Surface was $lineOnSurface", lineOnSurface >= 3.0)
        assertTrue("Light Line on BubbleSurface was $lineOnBubble", lineOnBubble >= 3.0)

        val focusRing = DriftColorRules.withAlpha(DriftLightColorValues.FOCUS, DriftLightColorValues.FOCUS_RING_ALPHA)
        val focusRingContrast = DriftColorRules.contrastRatio(focusRing, DriftLightColorValues.BACKGROUND)
        assertTrue("Light FocusRing on Background was $focusRingContrast", focusRingContrast >= 3.0)

        val completedOnBubble = DriftColorRules.contrastRatio(
            DriftLightColorValues.COMPLETED_TEXT,
            DriftLightColorValues.BUBBLE_SURFACE,
        )
        assertTrue("Light CompletedText on BubbleSurface was $completedOnBubble", completedOnBubble >= 4.5)

        val onFocusContrast = DriftColorRules.contrastRatio(DriftLightColorValues.ON_FOCUS, DriftLightColorValues.FOCUS)
        assertTrue("Light OnFocus on Focus was $onFocusContrast", onFocusContrast >= 4.5)

        listOf(
            DriftLightColorValues.TEXT,
            DriftLightColorValues.MUTED,
            DriftLightColorValues.FOCUS,
            DriftLightColorValues.ALERT,
            DriftLightColorValues.INFO,
            DriftLightColorValues.VIOLET,
        ).forEach { ink ->
            val ratio = DriftColorRules.contrastRatio(ink, DriftLightColorValues.SURFACE)
            assertTrue("Light ink 0x${ink.toString(16)} contrast on Surface was $ratio", ratio >= 4.5)
        }
    }

    @Test
    fun categoryColorGuardrailProtectsBothDarkAndLightSurfaces() {
        val darkInputs = listOf(
            0xFF000000L,
            0xFF0D1422L,
            0xFF281216L,
            0xFF102418L,
            0x338587FFL,
            0x00000000L,
        )
        darkInputs.forEach { raw ->
            val guarded = DriftColorRules.guardCategoryColor(raw, DriftColorValues.BUBBLE_SURFACE)
            assertEquals("Dark guarded color must be opaque", 0xFFL, (guarded ushr 24) and 0xFF)
            val ratio = DriftColorRules.contrastRatio(guarded, DriftColorValues.BUBBLE_SURFACE)
            assertTrue("Dark guarded 0x${raw.toString(16)} -> 0x${guarded.toString(16)} ratio=$ratio", ratio >= 3.0)
        }

        val lightInputs = listOf(
            0xFFFFFFFFL,
            0xFFF0F4FAL,
            0xFFD7FF3FL, // legacy bright lime on white surface
            0xFFA8DFDCL, // pale celadon on white surface
            0x336BC6FFL, // translucent cyan
        )
        lightInputs.forEach { raw ->
            val guarded = DriftColorRules.guardCategoryColor(raw, DriftLightColorValues.BUBBLE_SURFACE)
            assertEquals("Light guarded color must be opaque", 0xFFL, (guarded ushr 24) and 0xFF)
            val ratio = DriftColorRules.contrastRatio(guarded, DriftLightColorValues.BUBBLE_SURFACE)
            assertTrue("Light guarded 0x${raw.toString(16)} -> 0x${guarded.toString(16)} ratio=$ratio", ratio >= 3.0)
        }
    }

    @Test
    fun mistCategoryPaletteClearsDarkGuardrailUnchanged() {
        val palette = listOf(0xFF8AB0EEL, 0xFFD6A69EL, 0xFF90D2C4L, 0xFFA8DFDCL, 0xFFB4B8E8L, 0xFF8CC4E8L)
        palette.forEach { color ->
            assertEquals(color, DriftColorRules.guardCategoryColor(color, DriftColorValues.BUBBLE_SURFACE))
            assertTrue(DriftColorRules.contrastRatio(color, DriftColorValues.BUBBLE_SURFACE) >= 3.0)
        }
    }

    @Test
    fun fogDisabledAndLightBackgroundMidContrastFloorsMeetWcagTargets() {
        // Light alert on darkest light background gradient stop must remain >= 4.5:1.
        val lightAlertOnMid = DriftColorRules.contrastRatio(
            DriftLightColorValues.ALERT,
            DriftLightColorValues.BACKGROUND_MID,
        )
        assertTrue("Light Alert on BackgroundMid was $lightAlertOnMid", lightAlertOnMid >= 4.5)

        // Disabled primary button tokens must stay readable in both dark and light modes.
        val darkDisabled = DriftColorRules.contrastRatio(
            DriftColorValues.DISABLED_TEXT,
            DriftColorValues.DISABLED_CONTAINER,
        )
        val lightDisabled = DriftColorRules.contrastRatio(
            DriftLightColorValues.DISABLED_TEXT,
            DriftLightColorValues.DISABLED_CONTAINER,
        )
        assertTrue("Dark disabled button contrast was $darkDisabled", darkDisabled >= 4.5)
        assertTrue("Light disabled button contrast was $lightDisabled", lightDisabled >= 4.5)

        // Dedicated fog ink tokens clear 4.5:1 without outer alpha multiplication.
        val darkFog = DriftColorRules.contrastRatio(DriftColorValues.FOG_TEXT, DriftColorValues.BUBBLE_SURFACE)
        val lightFog = DriftColorRules.contrastRatio(DriftLightColorValues.FOG_TEXT, DriftLightColorValues.BACKGROUND_MID)
        assertTrue("Dark fog text contrast was $darkFog", darkFog >= 4.5)
        assertTrue("Light fog text contrast was $lightFog", lightFog >= 4.5)

        val darkFogRing = DriftColorRules.contrastRatio(DriftColorValues.FOG_CHECK_RING, DriftColorValues.BUBBLE_SURFACE)
        val lightFogRing = DriftColorRules.contrastRatio(DriftLightColorValues.FOG_CHECK_RING, DriftLightColorValues.BACKGROUND_MID)
        assertTrue("Dark fog check ring contrast was $darkFogRing", darkFogRing >= 3.0)
        assertTrue("Light fog check ring contrast was $lightFogRing", lightFogRing >= 3.0)

        // Light category guardrail against BACKGROUND_MID stays >= 3.0:1 against both BACKGROUND_MID and ON_FOCUS.
        listOf(0xFF8AB0EEL, 0xFFD6A69EL, 0xFFA8DFDCL, 0xFFFFFFFFL).forEach { raw ->
            val guarded = DriftColorRules.guardCategoryColor(raw, DriftLightColorValues.BACKGROUND_MID)
            assertTrue(DriftColorRules.contrastRatio(guarded, DriftLightColorValues.BACKGROUND_MID) >= 3.0)
            assertTrue(DriftColorRules.contrastRatio(guarded, DriftLightColorValues.ON_FOCUS) >= 3.0)
        }
    }
}
