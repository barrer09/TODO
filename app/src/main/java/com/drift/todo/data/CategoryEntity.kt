package com.drift.todo.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.drift.todo.domain.Category
import java.util.Locale

@Entity(
    tableName = "categories",
    indices = [Index(value = ["normalizedName"], unique = true)],
)
internal data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val normalizedName: String,
    val color: Long,
    val symbol: String,
    val sortOrder: Int,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationLabel: String? = null,
)

internal fun CategoryEntity.toDomain(): Category = Category(
    id = id,
    name = name,
    color = color,
    symbol = symbol,
    sortOrder = sortOrder,
    latitude = latitude,
    longitude = longitude,
    locationLabel = locationLabel,
)

internal fun Category.toEntity(): CategoryEntity = CategoryEntity(
    id = id,
    name = name,
    // Locale.ROOT keeps uniqueness independent of the device's language settings.
    normalizedName = name.trim().lowercase(Locale.ROOT),
    color = color,
    symbol = symbol,
    sortOrder = sortOrder,
    latitude = latitude,
    longitude = longitude,
    locationLabel = locationLabel,
)
