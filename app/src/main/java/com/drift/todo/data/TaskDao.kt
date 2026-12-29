package com.drift.todo.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
internal interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY updatedAt DESC, id ASC")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks ORDER BY updatedAt DESC, id ASC")
    suspend fun getAll(): List<TaskEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(task: TaskEntity)

    @Query(
        "UPDATE tasks SET title = :title, notes = :notes, categoryId = :categoryId, " +
            "priority = :priority, dueAt = :dueAt, createdAt = :createdAt, " +
            "updatedAt = :updatedAt, completedAt = :completedAt, dueDay = :dueDay, " +
            "isAllDay = :isAllDay, timeKind = :timeKind, isFog = :isFog WHERE id = :id",
    )
    suspend fun update(
        id: String,
        title: String,
        notes: String,
        categoryId: String?,
        priority: com.drift.todo.domain.Priority,
        dueAt: Long?,
        createdAt: Long,
        updatedAt: Long,
        completedAt: Long?,
        dueDay: Long?,
        isAllDay: Boolean,
        timeKind: com.drift.todo.domain.TimeKind,
        isFog: Boolean,
    ): Int

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun findById(id: String): TaskEntity?

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query(
        "UPDATE tasks SET completedAt = CASE WHEN :completed = 1 THEN COALESCE(completedAt, :now) " +
            "ELSE NULL END, updatedAt = :now " +
            "WHERE id = :id AND ((:completed = 1 AND completedAt IS NULL) OR (:completed = 0 AND completedAt IS NOT NULL))",
    )
    suspend fun setCompleted(id: String, completed: Boolean, now: Long): Int

    @Query("UPDATE tasks SET priority = :priority, updatedAt = :now WHERE id = :id AND priority != :priority")
    suspend fun setPriority(id: String, priority: com.drift.todo.domain.Priority, now: Long): Int

    /**
     * Moves a task into or out of the fog. The timestamp always moves: reviving a task that
     * had drifted in on quiet decay (its stored flag was still false) must reset the clock.
     */
    @Query("UPDATE tasks SET isFog = :isFog, updatedAt = :now WHERE id = :id")
    suspend fun setFog(id: String, isFog: Boolean, now: Long): Int
}
