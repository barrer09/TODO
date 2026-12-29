package com.drift.todo.ui.field

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/**
 * Pure geometric arc-length ring packer for the level-2 nebula field (S6).
 *
 * Instead of cramming all tasks into at most 3 fixed rings and clamping them onto screen edges,
 * each ring takes only as many bubbles as its circumference can hold without overlap, and
 * overflow automatically expands into outer rings.
 */
object NebulaRingLayout {
    data class Slot(
        val index: Int,
        val ringIndex: Int,
        val radius: Float,
        val angleRad: Float,
        val offsetX: Float,
        val offsetY: Float,
    )

    data class LayoutResult(
        val slots: List<Slot>,
        val ringCount: Int,
        val maxRadius: Float,
    )

    /**
     * Packs [count] bubbles onto concentric rings around (0, 0).
     *
     * @param count number of bubbles to place.
     * @param innerRadius radius of ring 0 (measured from field center to bubble center).
     * @param ringStep radial distance between consecutive rings (>= bubble height + gap).
     * @param slotArcWidth minimum arc length reserved per bubble along the ring (>= bubble width + gap).
     */
    fun packOuterRings(
        count: Int,
        innerRadius: Float,
        ringStep: Float,
        slotArcWidth: Float,
    ): LayoutResult {
        if (count <= 0) return LayoutResult(emptyList(), 0, innerRadius)
        val safeInner = innerRadius.coerceAtLeast(1f)
        val safeStep = ringStep.coerceAtLeast(1f)
        val safeArc = slotArcWidth.coerceAtLeast(1f)

        val ringCounts = mutableListOf<Int>()
        var remaining = count
        var ringIndex = 0
        while (remaining > 0) {
            val radius = safeInner + ringIndex * safeStep
            val circumference = (2.0 * PI * radius).toFloat()
            val capacity = max(1, floor(circumference / safeArc).toInt())
            val placed = minOf(remaining, capacity)
            ringCounts.add(placed)
            remaining -= placed
            ringIndex++
        }

        val slots = ArrayList<Slot>(count)
        var globalIndex = 0
        ringCounts.forEachIndexed { rIdx, countInRing ->
            val radius = safeInner + rIdx * safeStep
            // Stagger alternate rings by half a slot angle so neighbors never align radially.
            val stagger = if (rIdx % 2 == 1) PI / countInRing else 0.0
            val startAngle = -PI / 2.0 + stagger
            for (i in 0 until countInRing) {
                val angle = startAngle + (2.0 * PI * i / countInRing)
                slots.add(
                    Slot(
                        index = globalIndex++,
                        ringIndex = rIdx,
                        radius = radius,
                        angleRad = angle.toFloat(),
                        offsetX = (cos(angle) * radius).toFloat(),
                        offsetY = (sin(angle) * radius).toFloat(),
                    ),
                )
            }
        }
        val maxRadius = safeInner + (ringCounts.size - 1) * safeStep
        return LayoutResult(slots = slots, ringCount = ringCounts.size, maxRadius = maxRadius)
    }

    /**
     * Computes horizontal and vertical pan limits when outer rings grow beyond the viewport.
     * Returns (maxPanX, maxPanY) >= 0 so panning stays bounded around the center focus ring.
     */
    fun panLimits(
        maxRadius: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        bubbleHalfWidth: Float,
        bubbleHalfHeight: Float,
        padding: Float,
    ): Pair<Float, Float> {
        val neededHalfW = maxRadius + bubbleHalfWidth + padding
        val neededHalfH = maxRadius + bubbleHalfHeight + padding
        val maxPanX = max(0f, neededHalfW - viewportWidth / 2f)
        val maxPanY = max(0f, neededHalfH - viewportHeight / 2f)
        return maxPanX to maxPanY
    }
}
