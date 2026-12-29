package com.drift.todo.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.drift.todo.domain.LocationBinding

/** Optional 2km location binding for uncategorized tasks ("随手记"). */
@Entity(tableName = "uncategorized_location")
internal data class UncategorizedLocationEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val latitude: Double,
    val longitude: Double,
    val locationLabel: String? = null,
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}

internal fun UncategorizedLocationEntity.toDomain(): LocationBinding = LocationBinding(
    latitude = latitude,
    longitude = longitude,
    locationLabel = locationLabel,
)
