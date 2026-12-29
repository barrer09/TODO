package com.drift.todo.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
internal interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, name COLLATE NOCASE ASC, id ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, name COLLATE NOCASE ASC, id ASC")
    suspend fun getAll(): List<CategoryEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(category: CategoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(category: CategoryEntity): Long

    @Query(
        "UPDATE categories SET name = :name, normalizedName = :normalizedName, " +
            "color = :color, symbol = :symbol, sortOrder = :sortOrder, " +
            "latitude = :latitude, longitude = :longitude, locationLabel = :locationLabel WHERE id = :id",
    )
    suspend fun update(
        id: String,
        name: String,
        normalizedName: String,
        color: Long,
        symbol: String,
        sortOrder: Int,
        latitude: Double?,
        longitude: Double?,
        locationLabel: String?,
    ): Int

    @Query("SELECT * FROM categories WHERE normalizedName = :normalizedName LIMIT 1")
    suspend fun findByNormalizedName(normalizedName: String): CategoryEntity?

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT EXISTS(SELECT 1 FROM categories WHERE id = :id)")
    suspend fun existsById(id: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSeedMarker(marker: SeedMarkerEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM initialization_state WHERE id = 1)")
    suspend fun hasSeedMarker(): Boolean

    @Query("SELECT * FROM uncategorized_location WHERE id = 1 LIMIT 1")
    fun observeUncategorizedLocation(): Flow<UncategorizedLocationEntity?>

    @Query("SELECT * FROM uncategorized_location WHERE id = 1 LIMIT 1")
    suspend fun getUncategorizedLocation(): UncategorizedLocationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUncategorizedLocation(location: UncategorizedLocationEntity)

    @Query("DELETE FROM uncategorized_location WHERE id = 1")
    suspend fun clearUncategorizedLocation()
}
