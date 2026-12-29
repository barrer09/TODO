package com.drift.todo.ui.field

import kotlin.math.PI
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NebulaRingLayoutTest {
    @Test
    fun fiftyTasksPackByArcLengthAndExpandIntoOuterRingsWithoutStacking() {
        val innerRadius = 136f
        val ringStep = 80f
        val slotArcWidth = 184f

        val layout = NebulaRingLayout.packOuterRings(
            count = 50,
            innerRadius = innerRadius,
            ringStep = ringStep,
            slotArcWidth = slotArcWidth,
        )

        assertEquals(50, layout.slots.size)
        assertTrue("50 tasks must expand beyond 3 rings, got ${layout.ringCount}", layout.ringCount > 3)

        // Every ring respects the arc-length capacity.
        layout.slots.groupBy { it.ringIndex }.forEach { (ringIndex, ringSlots) ->
            val radius = innerRadius + ringIndex * ringStep
            val arcPerSlot = (2.0 * PI * radius) / ringSlots.size
            assertTrue(
                "Ring $ringIndex arc per slot ($arcPerSlot) dropped below $slotArcWidth",
                arcPerSlot >= slotArcWidth - 0.01,
            )
        }

        // No two bubbles out of 50 stack on top of each other.
        for (i in layout.slots.indices) {
            for (j in i + 1 until layout.slots.size) {
                val a = layout.slots[i]
                val b = layout.slots[j]
                val dist = hypot(a.offsetX - b.offsetX, a.offsetY - b.offsetY)
                assertTrue(
                    "Slots $i (ring ${a.ringIndex}) and $j (ring ${b.ringIndex}) collided at dist=$dist",
                    dist >= ringStep - 0.5f,
                )
            }
        }
    }

    @Test
    fun panLimitsGrowWhenRingsExceedViewportAndStayZeroWhenEverythingFits() {
        val small = NebulaRingLayout.packOuterRings(count = 2, innerRadius = 120f, ringStep = 80f, slotArcWidth = 180f)
        val (smallX, smallY) = NebulaRingLayout.panLimits(
            maxRadius = small.maxRadius,
            viewportWidth = 800f,
            viewportHeight = 1200f,
            bubbleHalfWidth = 90f,
            bubbleHalfHeight = 40f,
            padding = 16f,
        )
        assertEquals(0f, smallX, 0.001f)
        assertEquals(0f, smallY, 0.001f)

        val dense = NebulaRingLayout.packOuterRings(count = 50, innerRadius = 136f, ringStep = 80f, slotArcWidth = 184f)
        val (denseX, denseY) = NebulaRingLayout.panLimits(
            maxRadius = dense.maxRadius,
            viewportWidth = 400f,
            viewportHeight = 700f,
            bubbleHalfWidth = 96f,
            bubbleHalfHeight = 40f,
            padding = 16f,
        )
        assertTrue("Expected positive horizontal pan limit for 50 tasks", denseX > 0f)
        assertTrue("Expected positive vertical pan limit for 50 tasks", denseY > 0f)
    }

    @Test
    fun emptyInputProducesNoSlots() {
        val layout = NebulaRingLayout.packOuterRings(count = 0, innerRadius = 120f, ringStep = 80f, slotArcWidth = 180f)
        assertEquals(0, layout.slots.size)
        assertEquals(0, layout.ringCount)
    }
}
