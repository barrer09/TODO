package com.drift.todo.ui.field

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriftMotionTest {
    @Test
    fun shouldAnimateFreezesOnReduceMotionStopAnimatorZeroOrPowerSave() {
        assertTrue(
            DriftMotion.shouldAnimate(
                globalEnabled = true,
                animateMotion = true,
                isStarted = true,
                systemAnimatorScale = 1f,
                isPowerSaveMode = false,
            ),
        )
        assertFalse(DriftMotion.shouldAnimate(false, true, true, 1f, false))
        assertFalse(DriftMotion.shouldAnimate(true, false, true, 1f, false))
        assertFalse(DriftMotion.shouldAnimate(true, true, false, 1f, false))
        assertFalse(DriftMotion.shouldAnimate(true, true, true, 0f, false))
        assertFalse(DriftMotion.shouldAnimate(true, true, true, -1f, false))
        assertFalse(DriftMotion.shouldAnimate(true, true, true, 1f, true))
    }

    @Test
    fun continuousAnimatorBudgetNeverExceedsThree() {
        assertEquals(3, DriftMotion.MAX_CONCURRENT_CONTINUOUS_ANIMATORS)
        assertEquals(emptySet<Int>(), DriftMotion.selectContinuousIndices(0))
        assertEquals(setOf(0), DriftMotion.selectContinuousIndices(1))
        assertEquals(setOf(0, 1, 2), DriftMotion.selectContinuousIndices(3))

        listOf(4, 10, 50, 200).forEach { total ->
            val picked = DriftMotion.selectContinuousIndices(total)
            assertTrue("Expected <= 3 continuous animators for $total items, got ${picked.size}", picked.size <= 3)
            assertEquals(3, picked.size)
            assertTrue(picked.all { it in 0 until total })
        }

        // Requesting a higher budget is still clamped to the hard ceiling of 3.
        assertEquals(3, DriftMotion.selectContinuousIndices(20, budget = 10).size)
    }

    @Test
    fun driftOffsetStaysWithinAmplitudeAndFrequencyCeiling() {
        assertEquals(12f, DriftMotion.MAX_DRIFT_AMPLITUDE_DP, 0.001f)
        assertEquals(0.62f, DriftMotion.MAX_DRIFT_FREQUENCY_HZ, 0.001f)

        val maxAmpPx = 24f
        for (idx in 0 until 12) {
            for (step in 0..100) {
                val t = step * 0.25f
                val (dx, dy) = DriftMotion.driftOffset(t, idx, desiredAmplitudePx = 999f, maxAmplitudePx = maxAmpPx)
                assertTrue("dx=$dx exceeded $maxAmpPx", abs(dx) <= maxAmpPx + 0.01f)
                assertTrue("dy=$dy exceeded $maxAmpPx", abs(dy) <= maxAmpPx + 0.01f)
            }
        }
    }

    @Test
    fun breathProgressStaysNormalized() {
        for (step in 0..50) {
            val value = DriftMotion.breathProgress(step * 0.2f)
            assertTrue("breath=$value out of [0, 1]", value in 0f..1f)
        }
    }
}
