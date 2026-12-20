package com.drift.todo.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** The stainless-steel drawer under the field: tasks waiting to be restored or forgotten. */
@Dao
internal interface TrashDao {
    @Query("SELECT * FROM deleted_tasks ORDER BY deletedAt DESC, id ASC")
    fun observeAll(): Flow<List<DeletedTaskEntity>>

    @Query("SELECT * FROM deleted_tasks WHERE id = :id")
    suspend fun findById(id: String): DeletedTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: DeletedTaskEntity)

    @Query("DELETE FROM deleted_tasks WHERE id = :id")
    suspend fun deleteById(id: String): Int

    /** Returns how many entries were older than the cutoff and are now gone. */
    @Query("DELETE FROM deleted_tasks WHERE deletedAt < :cutoff")
    suspend fun purgeOlderThan(cutoff: Long): Int
}
