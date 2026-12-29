package com.drift.todo.domain

import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object LocationRules {
    const val CATEGORY_LOCATION_RADIUS_METERS: Double = 2_000.0
    const val UNCATEGORIZED_KEY: String = UncategorizedTerritory.KEY
    private const val EARTH_RADIUS_METERS: Double = 6_371_000.0
    private const val MAX_LOCATION_LABEL_LENGTH: Int = 48

    fun isValidCoordinates(latitude: Double?, longitude: Double?): Boolean {
        if (latitude == null && longitude == null) return true
        if (latitude == null || longitude == null) return false
        return latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0
    }

    fun validateCoordinates(latitude: Double, longitude: Double): Pair<Double, Double> {
        require(latitude.isFinite() && latitude in -90.0..90.0) { "Latitude must be between -90 and 90" }
        require(longitude.isFinite() && longitude in -180.0..180.0) { "Longitude must be between -180 and 180" }
        return latitude to longitude
    }

    fun validateCoordinates(latitude: Double?, longitude: Double?): Pair<Double, Double>? {
        if (latitude == null && longitude == null) return null
        require(latitude != null && longitude != null) { "Latitude and longitude must both be provided" }
        return validateCoordinates(latitude, longitude)
    }

    fun validateLocationBinding(location: LocationBinding): LocationBinding {
        val (lat, lon) = validateCoordinates(location.latitude, location.longitude)
        val label = normalizeLocationLabel(location.locationLabel)
        return LocationBinding(latitude = lat, longitude = lon, locationLabel = label)
    }

    fun normalizeLocationLabel(label: String?): String? {
        val trimmed = label?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        require(trimmed.length <= MAX_LOCATION_LABEL_LENGTH) {
            "Location label must not exceed $MAX_LOCATION_LABEL_LENGTH characters"
        }
        return trimmed
    }

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val radLat1 = Math.toRadians(lat1)
        val radLat2 = Math.toRadians(lat2)

        val sinHalfLat = sin(dLat / 2.0)
        val sinHalfLon = sin(dLon / 2.0)
        val a = (sinHalfLat * sinHalfLat + cos(radLat1) * cos(radLat2) * sinHalfLon * sinHalfLon)
            .coerceIn(0.0, 1.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
        return EARTH_RADIUS_METERS * c
    }

    fun findNearestCategory(
        categories: List<Category>,
        latitude: Double,
        longitude: Double,
        maxDistanceMeters: Double = CATEGORY_LOCATION_RADIUS_METERS,
    ): CategoryMatch? {
        if (!latitude.isFinite() || !longitude.isFinite()) return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null

        var bestMatch: CategoryMatch? = null
        for (category in categories) {
            val catLat = category.latitude ?: continue
            val catLon = category.longitude ?: continue
            if (!isValidCoordinates(catLat, catLon)) continue
            val distance = distanceMeters(latitude, longitude, catLat, catLon)
            if (distance <= maxDistanceMeters) {
                val currentBest = bestMatch
                if (currentBest == null || distance < currentBest.distanceMeters) {
                    bestMatch = CategoryMatch(category = category, distanceMeters = distance)
                }
            }
        }
        return bestMatch
    }

    fun findNearestLaunchTarget(
        categories: List<Category>,
        uncategorizedLocation: LocationBinding?,
        latitude: Double,
        longitude: Double,
        maxDistanceMeters: Double = CATEGORY_LOCATION_RADIUS_METERS,
    ): LaunchTargetMatch? {
        if (!latitude.isFinite() || !longitude.isFinite()) return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null

        val nearestCategory = findNearestCategory(categories, latitude, longitude, maxDistanceMeters)
        val uncatMatch = uncategorizedLocation
            ?.takeIf { isValidCoordinates(it.latitude, it.longitude) }
            ?.let { binding ->
                val distance = distanceMeters(latitude, longitude, binding.latitude, binding.longitude)
                if (distance <= maxDistanceMeters) {
                    LaunchTargetMatch.uncategorized(binding, distance)
                } else {
                    null
                }
            }

        return when {
            nearestCategory == null -> uncatMatch
            uncatMatch != null && uncatMatch.distanceMeters < nearestCategory.distanceMeters -> uncatMatch
            else -> LaunchTargetMatch.ofCategory(nearestCategory.category, nearestCategory.distanceMeters)
        }
    }

    fun formatDistance(meters: Double): String = if (meters < 1_000.0) {
        "${meters.toInt()} m"
    } else {
        String.format(Locale.US, "%.1f km", meters / 1_000.0)
    }

    fun formatCoordinates(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "%.5f, %.5f", latitude, longitude)
}
