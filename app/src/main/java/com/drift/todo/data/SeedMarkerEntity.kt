package com.drift.todo.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Durable state keeping a deliberately emptied category list from being reseeded. */
@Entity(tableName = "initialization_state")
internal data class SeedMarkerEntity(
    @PrimaryKey val id: Int = 1,
)
