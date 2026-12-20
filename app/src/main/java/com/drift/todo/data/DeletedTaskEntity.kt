package com.drift.todo.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TimeKind
import com.drift.todo.domain.TrashedTask

/**
 * A task that was taken out of the field, kept in the trash for [TRASH_RETENTION_DAYS] days
 * so that deleting is never final at once.
 *
 * Every field of [TaskEntity] is copied as-is (including the original id and the timestamps), so a
 * restored task is the same task: same category, same landing point, same completion state. The
 * foreign key is `SET NULL` like on the live table: deleting a category after the task makes the
 * trashed copy uncategorised instead of losing it.
 */
@Entity(
    tableName = "deleted_tasks",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["categoryId"]),
        Index(value = ["deletedAt"]),
    ],
)
internal data class DeletedTaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val notes: String,
    val categoryId: String?,
    val priority: Priority,
    val dueAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
    val completedAt: Long?,
    val dueDay: Long?,
    @ColumnInfo(defaultValue = "0")
    val isAllDay: Boolean,
    @ColumnInfo(defaultValue = "'PLAN'")
    val timeKind: TimeKind,
    @ColumnInfo(defaultValue = "0")
    val isFog: Boolean,
    /** Epoch milliseconds at which the task was moved out of the field. */
    val deletedAt: Long,
)

internal fun DeletedTaskEntity.toDomain(): TaskItem = TaskItem(
    id = id,
    title = title,
    notes = notes,
    categoryId = categoryId,
    priority = priority,
    dueAt = dueAt,
    createdAt = createdAt,
    updatedAt = updatedAt,
    completedAt = completedAt,
    dueDay = dueDay,
    isAllDay = isAllDay,
    timeKind = timeKind,
    isFog = isFog,
)

internal fun DeletedTaskEntity.toTrashedTask(): TrashedTask = TrashedTask(task = toDomain(), deletedAt = deletedAt)

internal fun TaskEntity.toDeletedTask(deletedAt: Long): DeletedTaskEntity = DeletedTaskEntity(
    id = id,
    title = title,
    notes = notes,
    categoryId = categoryId,
    priority = priority,
    dueAt = dueAt,
    createdAt = createdAt,
    updatedAt = updatedAt,
    completedAt = completedAt,
    dueDay = dueDay,
    isAllDay = isAllDay,
    timeKind = timeKind,
    isFog = isFog,
    deletedAt = deletedAt,
)
