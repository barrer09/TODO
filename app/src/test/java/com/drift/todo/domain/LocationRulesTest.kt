package com.drift.todo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationRulesTest {
    @Test
    fun distanceMeters_returnsZeroForIdenticalPoints_andExpectedRangeForKnownOffset() {
        assertEquals(0.0, LocationRules.distanceMeters(31.2304, 121.4737, 31.2304, 121.4737), 0.01)

        // ~0.009 degrees latitude is approximately 1 km.
        val oneKm = LocationRules.distanceMeters(31.2304, 121.4737, 31.2394, 121.4737)
        assertTrue("Expected ~1000m, got $oneKm", oneKm in 950.0..1050.0)
    }

    @Test
    fun findNearestCategory_selectsClosestWithinTwoKilometers() {
        val currentLat = 31.2304
        val currentLon = 121.4737

        val far = Category(
            id = "far",
            name = "机场",
            color = 0xFF8587FFL,
            symbol = "◈",
            latitude = 31.2600, // > 3 km north
            longitude = 121.4737,
        )
        val medium = Category(
            id = "medium",
            name = "书店",
            color = 0xFFFF987CL,
            symbol = "○",
            latitude = 31.2420, // ~1.3 km north
            longitude = 121.4737,
        )
        val near = Category(
            id = "near",
            name = "公司",
            color = 0xFF67DDC3L,
            symbol = "△",
            latitude = 31.2330, // ~290 m north
            longitude = 121.4737,
        )
        val unlocated = Category(
            id = "none",
            name = "随想",
            color = 0xFFD7FF3FL,
            symbol = "◇",
        )

        val match = LocationRules.findNearestCategory(
            categories = listOf(far, medium, unlocated, near),
            latitude = currentLat,
            longitude = currentLon,
        )

        assertNotNull(match)
        assertEquals("near", match!!.category.id)
        assertTrue(match.distanceMeters < 400.0)
    }

    @Test
    fun findNearestCategory_returnsNullWhenAllCategoriesExceedTwoKilometers() {
        val far = Category(
            id = "far",
            name = "郊外",
            color = 0xFF8587FFL,
            symbol = "◈",
            latitude = 31.2550, // ~2.7 km north
            longitude = 121.4737,
        )

        val match = LocationRules.findNearestCategory(
            categories = listOf(far),
            latitude = 31.2304,
            longitude = 121.4737,
        )

        assertNull(match)
    }

    @Test
    fun validateCoordinates_acceptsBothNullOrValidBounds_andRejectsPartialOrOutOfRange() {
        assertNull(LocationRules.validateCoordinates(null, null))
        assertEquals(31.23 to 121.47, LocationRules.validateCoordinates(31.23, 121.47))

        assertFalse(LocationRules.isValidCoordinates(31.23, null))
        assertFalse(LocationRules.isValidCoordinates(91.0, 121.47))
        assertFalse(LocationRules.isValidCoordinates(31.23, -181.0))
        assertFalse(LocationRules.isValidCoordinates(Double.NaN, 121.47))
    }

    @Test
    fun formatDistance_formatsMetersBelowKilometerAndKilometersAbove() {
        assertEquals("350 m", LocationRules.formatDistance(350.0))
        assertEquals("1.5 km", LocationRules.formatDistance(1500.0))
    }
}
