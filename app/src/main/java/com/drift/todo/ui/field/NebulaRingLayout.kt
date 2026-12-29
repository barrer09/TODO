package com.drift.todo.ui.field

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Pure geometric ring packer for the level-2 nebula field (S6+).
 *
 * Supports both simple circular arc-length packing ([packOuterRings]) and 2D AABB-verified
 * non-overlapping elliptical ring packing ([packNonOverlappingRings]) so horizontal task pills
 * never collide radially or circumferentially at any angle.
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

    data class RingSpec(
        val ringIndex: Int,
        val radiusX: Float,
        val radiusY: Float,
    )

    data class LayoutResult(
        val slots: List<Slot>,
        val ringCount: Int,
        val maxRadius: Float,
        val rings: List<RingSpec> = emptyList(),
        val maxExtentX: Float = maxRadius,
        val maxExtentY: Float = maxRadius,
    )

    /**
     * Packs [count] bubbles onto concentric circular rings around (0, 0) by arc length.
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
        val rings = ArrayList<RingSpec>(ringCounts.size)
        var globalIndex = 0
        ringCounts.forEachIndexed { rIdx, countInRing ->
            val radius = safeInner + rIdx * safeStep
            rings.add(RingSpec(rIdx, radius, radius))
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
        return LayoutResult(
            slots = slots,
            ringCount = ringCounts.size,
            maxRadius = maxRadius,
            rings = rings,
            maxExtentX = maxRadius,
            maxExtentY = maxRadius,
        )
    }

    /**
     * Packs [count] rectangular pills of size ([pillWidth] x [pillHeight]) onto concentric
     * elliptical rings around (0, 0) with guaranteed zero 2D AABB overlap (including [gapX]/[gapY]).
     */
    fun packNonOverlappingRings(
        count: Int,
        innerRadiusX: Float,
        innerRadiusY: Float,
        pillWidth: Float,
        pillHeight: Float,
        gapX: Float = 12f,
        gapY: Float = 12f,
        reservedHalfWidth: Float = 0f,
        reservedHalfHeight: Float = 0f,
    ): LayoutResult {
        if (count <= 0) {
            val r = max(innerRadiusX, innerRadiusY)
            return LayoutResult(emptyList(), 0, r, emptyList(), innerRadiusX, innerRadiusY)
        }
        val minClearX = (pillWidth + gapX).coerceAtLeast(1f)
        val minClearY = (pillHeight + gapY).coerceAtLeast(1f)
        val baseRx = max(innerRadiusX, minClearX * 0.60f)
        val baseRy = max(innerRadiusY, minClearY * 1.05f)
        // Step radii by the required directional clearance so concentric rings separate cleanly
        // horizontally near 0°/180° and vertically near ±90°.
        val stepRx = minClearX * 0.96f
        val stepRy = minClearY * 1.12f

        val slots = ArrayList<Slot>(count)
        val rings = mutableListOf<RingSpec>()
        var remaining = count
        var ringIndex = 0
        var maxExtentX = 0f
        var maxExtentY = 0f

        fun collides(x: Float, y: Float, others: List<Slot>): Boolean {
            // The central focus bubbles are an obstacle too, so outer pills never cover them.
            if (reservedHalfWidth > 0f && reservedHalfHeight > 0f &&
                abs(x) < reservedHalfWidth + minClearX / 2f && abs(y) < reservedHalfHeight + minClearY / 2f
            ) {
                return true
            }
            for (other in others) {
                if (abs(x - other.offsetX) < minClearX && abs(y - other.offsetY) < minClearY) {
                    return true
                }
            }
            return false
        }

        while (remaining > 0) {
            val rx = baseRx + ringIndex * stepRx
            val ry = baseRy + ringIndex * stepRy
            val stagger = if (ringIndex % 2 == 1) 0.5 else 0.0

            // Try clean evenly spaced placement first if all remaining items fit on this ring.
            val ringAccepted = mutableListOf<Pair<Double, Pair<Float, Float>>>()
            var placedEvenly = false
            if (remaining <= 24) {
                val candidate = ArrayList<Pair<Double, Pair<Float, Float>>>(remaining)
                var ok = true
                val startAngle = -PI / 2.0 + (stagger * 2.0 * PI / remaining)
                for (i in 0 until remaining) {
                    val angle = startAngle + (2.0 * PI * i / remaining)
                    val x = (cos(angle) * rx).toFloat()
                    val y = (sin(angle) * ry).toFloat()
                    if (collides(x, y, slots) ||
                        candidate.any { (_, pt) -> abs(x - pt.first) < minClearX && abs(y - pt.second) < minClearY }
                    ) {
                        ok = false
                        break
                    }
                    candidate.add(angle to (x to y))
                }
                if (ok) {
                    ringAccepted.addAll(candidate)
                    placedEvenly = true
                }
            }

            if (!placedEvenly) {
                val samples = max(72, ((2.0 * PI * max(rx, ry)) / (minClearY * 0.35f)).toInt().coerceAtMost(360))
                val startAngle = -PI / 2.0 + (if (ringIndex % 2 == 1) PI / samples * 4.0 else 0.0)
                for (s in 0 until samples) {
                    if (ringAccepted.size >= remaining) break
                    val angle = startAngle + (2.0 * PI * s / samples)
                    val x = (cos(angle) * rx).toFloat()
                    val y = (sin(angle) * ry).toFloat()
                    if (collides(x, y, slots)) continue
                    if (ringAccepted.any { (_, pt) -> abs(x - pt.first) < minClearX && abs(y - pt.second) < minClearY }) {
                        continue
                    }
                    ringAccepted.add(angle to (x to y))
                }
            }

            if (ringAccepted.isNotEmpty()) {
                rings.add(RingSpec(ringIndex, rx, ry))
                for ((angle, pt) in ringAccepted) {
                    val (x, y) = pt
                    slots.add(
                        Slot(
                            index = slots.size,
                            ringIndex = ringIndex,
                            radius = hypot(x, y),
                            angleRad = angle.toFloat(),
                            offsetX = x,
                            offsetY = y,
                        ),
                    )
                    maxExtentX = max(maxExtentX, abs(x))
                    maxExtentY = max(maxExtentY, abs(y))
                }
                remaining -= ringAccepted.size
            }
            ringIndex++
        }

        val maxRadius = slots.maxOfOrNull { it.radius } ?: max(baseRx, baseRy)
        return LayoutResult(
            slots = slots,
            ringCount = rings.size,
            maxRadius = maxRadius,
            rings = rings,
            maxExtentX = maxExtentX,
            maxExtentY = maxExtentY,
        )
    }

    /**
     * Computes horizontal and vertical pan limits when outer rings grow beyond the viewport.
     */
    fun panLimits(
        maxRadius: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        bubbleHalfWidth: Float,
        bubbleHalfHeight: Float,
        padding: Float,
    ): Pair<Float, Float> = panLimits(
        maxExtentX = maxRadius,
        maxExtentY = maxRadius,
        viewportWidth = viewportWidth,
        viewportHeight = viewportHeight,
        bubbleHalfWidth = bubbleHalfWidth,
        bubbleHalfHeight = bubbleHalfHeight,
        padding = padding,
    )

    fun panLimits(
        maxExtentX: Float,
        maxExtentY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        bubbleHalfWidth: Float,
        bubbleHalfHeight: Float,
        padding: Float,
    ): Pair<Float, Float> {
        val neededHalfW = maxExtentX + bubbleHalfWidth + padding
        val neededHalfH = maxExtentY + bubbleHalfHeight + padding
        val maxPanX = max(0f, neededHalfW - viewportWidth / 2f)
        val maxPanY = max(0f, neededHalfH - viewportHeight / 2f)
        return maxPanX to maxPanY
    }
}
