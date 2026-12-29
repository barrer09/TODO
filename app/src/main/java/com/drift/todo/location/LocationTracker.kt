package com.drift.todo.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.drift.todo.domain.LocationRules
import com.drift.todo.domain.LocationSnapshot
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

interface LocationTracker {
    val location: StateFlow<LocationSnapshot?>
    fun hasPermission(): Boolean
    fun startPeriodicUpdates()
    fun stopPeriodicUpdates()
    suspend fun fetchCurrentLocation(): Result<LocationSnapshot>
}

class AndroidLocationTracker(
    context: Context,
    private val pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
) : LocationTracker {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, _ -> },
    )
    private val fetchMutex = Mutex()
    private val publishLock = Any()

    @Volatile
    private var lastRefreshElapsedMs: Long = -1L

    private val _location = MutableStateFlow(loadInitialSnapshot())
    override val location: StateFlow<LocationSnapshot?> = _location.asStateFlow()

    private var periodicJob: Job? = null

    override fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    override fun startPeriodicUpdates() {
        if (!hasPermission()) {
            clearCachedLocation()
            return
        }
        if (periodicJob?.isActive == true) return
        periodicJob = scope.launch {
            while (isActive) {
                if (!hasPermission()) {
                    clearCachedLocation()
                } else {
                    val manager = appContext.getSystemService(LocationManager::class.java)
                    val powerSave = runCatching {
                        appContext.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
                    }.getOrDefault(false)
                    if (manager != null && LocationManagerCompat.isLocationEnabled(manager) && !powerSave) {
                        val current = _location.value
                        val nowElapsed = SystemClock.elapsedRealtime()
                        val isStale = when {
                            current == null -> true
                            lastRefreshElapsedMs >= 0L -> (nowElapsed - lastRefreshElapsedMs) >= MIN_REFRESH_AGE_MS
                            else -> abs(System.currentTimeMillis() - current.updatedAt) >= MIN_REFRESH_AGE_MS
                        }
                        if (isStale) {
                            fetchCurrentLocation()
                        }
                    }
                }
                delay(pollIntervalMs)
            }
        }
    }

    override fun stopPeriodicUpdates() {
        periodicJob?.cancel()
        periodicJob = null
    }

    fun close() {
        stopPeriodicUpdates()
        scope.cancel()
    }

    override suspend fun fetchCurrentLocation(): Result<LocationSnapshot> = fetchMutex.withLock {
        if (!hasPermission()) {
            clearCachedLocation()
            return@withLock Result.failure(SecurityException("Location permission not granted"))
        }
        val manager = appContext.getSystemService(LocationManager::class.java)
            ?: return@withLock Result.failure(IllegalStateException("LocationManager unavailable"))

        if (!LocationManagerCompat.isLocationEnabled(manager)) {
            return@withLock Result.failure(IllegalStateException("Location services disabled"))
        }

        val recentCached = readBestLastKnownLocation(manager, maxAgeMs = MAX_MANUAL_CACHE_AGE_MS)
        if (recentCached != null) {
            publishSnapshot(withExistingPlaceNameIfClose(recentCached), forceFresh = false)
        }

        val providers = selectProviders(manager)
        val fresh = acquireFreshLocation(manager, providers)
        if (fresh != null && LocationRules.isValidCoordinates(fresh.latitude, fresh.longitude)) {
            val baseSnapshot = LocationSnapshot(
                latitude = fresh.latitude,
                longitude = fresh.longitude,
                updatedAt = System.currentTimeMillis(),
            )
            val resolved = resolvePlaceName(baseSnapshot)
            publishSnapshot(resolved, forceFresh = true)
            lastRefreshElapsedMs = SystemClock.elapsedRealtime()
            return@withLock Result.success(resolved)
        }

        val fallback = recentCached?.let { resolvePlaceName(withExistingPlaceNameIfClose(it)) }
        if (fallback != null) {
            publishSnapshot(fallback, forceFresh = false)
            lastRefreshElapsedMs = SystemClock.elapsedRealtime()
            return@withLock Result.success(fallback)
        }
        Result.failure(IllegalStateException("Unable to acquire current device location"))
    }

    private fun clearCachedLocation() {
        synchronized(publishLock) {
            _location.value = null
            lastRefreshElapsedMs = -1L
            prefs.edit()
                .remove(KEY_LAT)
                .remove(KEY_LON)
                .remove(KEY_UPDATED_AT)
                .remove(KEY_PLACE_NAME)
                .apply()
        }
    }

    private fun loadInitialSnapshot(): LocationSnapshot? {
        if (!hasPermission()) {
            clearPersistedOnly()
            return null
        }
        val persisted = readPersistedSnapshot()
        val systemCached = appContext.getSystemService(LocationManager::class.java)
            ?.let { readBestLastKnownLocation(it, maxAgeMs = MAX_STARTUP_CACHE_AGE_MS) }
        return when {
            persisted == null -> systemCached
            systemCached == null -> persisted
            systemCached.updatedAt >= persisted.updatedAt -> withExistingPlaceNameIfClose(systemCached, persisted)
            else -> persisted
        }
    }

    private fun clearPersistedOnly() {
        prefs.edit()
            .remove(KEY_LAT)
            .remove(KEY_LON)
            .remove(KEY_UPDATED_AT)
            .remove(KEY_PLACE_NAME)
            .apply()
    }

    private fun readPersistedSnapshot(): LocationSnapshot? {
        if (!prefs.contains(KEY_LAT) || !prefs.contains(KEY_LON)) return null
        val lat = java.lang.Double.longBitsToDouble(prefs.getLong(KEY_LAT, 0L))
        val lon = java.lang.Double.longBitsToDouble(prefs.getLong(KEY_LON, 0L))
        val updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
        val placeName = prefs.getString(KEY_PLACE_NAME, null)?.takeIf { it.isNotBlank() }
        if (!LocationRules.isValidCoordinates(lat, lon)) return null
        return LocationSnapshot(lat, lon, updatedAt, placeName)
    }

    private fun publishSnapshot(snapshot: LocationSnapshot, forceFresh: Boolean) {
        synchronized(publishLock) {
            val current = _location.value
            val now = System.currentTimeMillis()
            val clockRolledBack = current != null && current.updatedAt > now + CLOCK_SKEW_TOLERANCE_MS
            if (!forceFresh && !clockRolledBack && current != null && current.updatedAt > snapshot.updatedAt) {
                return
            }
            val merged = if (snapshot.placeName == null) withExistingPlaceNameIfClose(snapshot, current) else snapshot
            if (merged == current) return
            _location.value = merged
            prefs.edit()
                .putLong(KEY_LAT, java.lang.Double.doubleToRawLongBits(merged.latitude))
                .putLong(KEY_LON, java.lang.Double.doubleToRawLongBits(merged.longitude))
                .putLong(KEY_UPDATED_AT, merged.updatedAt)
                .apply {
                    if (merged.placeName != null) putString(KEY_PLACE_NAME, merged.placeName) else remove(KEY_PLACE_NAME)
                }
                .apply()
        }
    }

    private fun withExistingPlaceNameIfClose(
        snapshot: LocationSnapshot,
        existing: LocationSnapshot? = _location.value,
    ): LocationSnapshot {
        val baseline = existing ?: return snapshot
        val existingName = baseline.placeName ?: return snapshot
        val movedMeters = LocationRules.distanceMeters(
            baseline.latitude,
            baseline.longitude,
            snapshot.latitude,
            snapshot.longitude,
        )
        return if (movedMeters <= PLACE_REUSE_RADIUS_METERS) {
            snapshot.copy(placeName = existingName)
        } else {
            snapshot
        }
    }

    private suspend fun resolvePlaceName(snapshot: LocationSnapshot): LocationSnapshot {
        val existing = withExistingPlaceNameIfClose(snapshot)
        if (existing.placeName != null) return existing
        if (!Geocoder.isPresent()) return snapshot

        val address = withTimeoutOrNull(GEOCODE_TIMEOUT_MS) {
            reverseGeocode(snapshot.latitude, snapshot.longitude)
        } ?: return snapshot

        val formatted = formatAddress(address) ?: return snapshot
        return snapshot.copy(placeName = formatted)
    }

    private suspend fun reverseGeocode(latitude: Double, longitude: Double): Address? {
        val geocoder = Geocoder(appContext, Locale.getDefault())
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { continuation ->
                val listener = object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (continuation.isActive) {
                            continuation.resume(addresses.firstOrNull())
                        }
                    }

                    override fun onError(errorMessage: String?) {
                        if (continuation.isActive) {
                            continuation.resume(null)
                        }
                    }
                }
                runCatching {
                    geocoder.getFromLocation(latitude, longitude, 1, listener)
                }.onFailure {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        } else {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                runCatching { geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull() }.getOrNull()
            }
        }
    }

    private fun formatAddress(address: Address): String? {
        val parts = listOfNotNull(
            address.locality?.trim()?.takeIf { it.isNotEmpty() },
            address.subLocality?.trim()?.takeIf { it.isNotEmpty() },
            address.thoroughfare?.trim()?.takeIf { it.isNotEmpty() },
            address.featureName?.trim()?.takeIf { it.isNotEmpty() && !it.all(Char::isDigit) },
        ).distinct()

        val candidate = if (parts.isNotEmpty()) {
            parts.joinToString(" ")
        } else {
            address.getAddressLine(0)?.trim()
        } ?: return null

        val normalized = candidate.trim()
        if (normalized.isEmpty()) return null
        return if (normalized.length <= MAX_PLACE_NAME_LENGTH) {
            normalized
        } else {
            normalized.take(MAX_PLACE_NAME_LENGTH)
        }
    }

    @SuppressLint("MissingPermission")
    private fun readBestLastKnownLocation(manager: LocationManager, maxAgeMs: Long): LocationSnapshot? {
        if (!hasPermission()) return null
        val now = System.currentTimeMillis()
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
        }
        var best: Location? = null
        for (provider in candidates) {
            val loc = runCatching { manager.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (!LocationRules.isValidCoordinates(loc.latitude, loc.longitude)) continue
            if (loc.time <= 0L) continue
            val ageMs = abs(now - loc.time)
            if (ageMs > maxAgeMs) continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        return best?.let {
            LocationSnapshot(
                latitude = it.latitude,
                longitude = it.longitude,
                updatedAt = it.time,
            )
        }
    }

    private fun selectProviders(manager: LocationManager): List<String> {
        val preferred = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
        }
        return preferred.filter { provider ->
            runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
        }
    }

    private suspend fun acquireFreshLocation(manager: LocationManager, providers: List<String>): Location? {
        if (providers.isEmpty()) return null
        val remaining = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && providers.first() == LocationManager.FUSED_PROVIDER) {
            val fusedFix = withTimeoutOrNull(FUSED_FIX_TIMEOUT_MS) {
                requestSingleLocation(manager, LocationManager.FUSED_PROVIDER)
            }?.takeIf { LocationRules.isValidCoordinates(it.latitude, it.longitude) }
            if (fusedFix != null) return fusedFix
            providers.drop(1)
        } else {
            providers
        }
        return raceProviders(manager, remaining, FALLBACK_FIX_TIMEOUT_MS)
    }

    private suspend fun raceProviders(
        manager: LocationManager,
        providers: List<String>,
        timeoutMs: Long,
    ): Location? {
        if (providers.isEmpty()) return null
        if (providers.size == 1) {
            return withTimeoutOrNull(timeoutMs) { requestSingleLocation(manager, providers.first()) }
                ?.takeIf { LocationRules.isValidCoordinates(it.latitude, it.longitude) }
        }
        return coroutineScope {
            val results = Channel<Location?>(providers.size)
            val jobs = providers.map { provider ->
                launch {
                    val loc = withTimeoutOrNull(timeoutMs) {
                        requestSingleLocation(manager, provider)
                    }?.takeIf { LocationRules.isValidCoordinates(it.latitude, it.longitude) }
                    results.trySend(loc)
                }
            }
            repeat(providers.size) {
                val candidate = results.receive()
                if (candidate != null) {
                    jobs.forEach { it.cancel() }
                    return@coroutineScope candidate
                }
            }
            null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingleLocation(manager: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { continuation ->
            if (!hasPermission()) {
                continuation.resume(null)
                return@suspendCancellableCoroutine
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val cancellationSignal = CancellationSignal()
                continuation.invokeOnCancellation { cancellationSignal.cancel() }
                runCatching {
                    manager.getCurrentLocation(
                        provider,
                        cancellationSignal,
                        ContextCompat.getMainExecutor(appContext),
                    ) { location ->
                        if (continuation.isActive) {
                            continuation.resume(location)
                        }
                    }
                }.onFailure {
                    if (continuation.isActive) continuation.resume(null)
                }
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        runCatching { manager.removeUpdates(this) }
                        if (continuation.isActive) continuation.resume(location)
                    }

                    @Deprecated("Deprecated in Android API 29")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onProviderDisabled(provider: String) {
                        runCatching { manager.removeUpdates(this) }
                        if (continuation.isActive) continuation.resume(null)
                    }
                }
                continuation.invokeOnCancellation {
                    runCatching { manager.removeUpdates(listener) }
                }
                @Suppress("DEPRECATION")
                runCatching {
                    manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                }.onFailure {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        }

    companion object {
        const val DEFAULT_POLL_INTERVAL_MS: Long = 5 * 60 * 1000L
        private const val MIN_REFRESH_AGE_MS: Long = 30 * 1000L
        private const val MAX_MANUAL_CACHE_AGE_MS: Long = 5 * 60 * 1000L
        private const val MAX_STARTUP_CACHE_AGE_MS: Long = 24 * 60 * 60 * 1000L
        private const val CLOCK_SKEW_TOLERANCE_MS: Long = 60 * 1000L
        private const val FUSED_FIX_TIMEOUT_MS: Long = 4_000L
        private const val FALLBACK_FIX_TIMEOUT_MS: Long = 5_000L
        private const val GEOCODE_TIMEOUT_MS: Long = 4_000L
        private const val PLACE_REUSE_RADIUS_METERS: Double = 100.0
        private const val MAX_PLACE_NAME_LENGTH: Int = 48
        private const val PREFS_NAME = "drift_location_prefs"
        private const val KEY_LAT = "last_lat"
        private const val KEY_LON = "last_lon"
        private const val KEY_UPDATED_AT = "last_updated_at"
        private const val KEY_PLACE_NAME = "last_place_name"
    }
}
