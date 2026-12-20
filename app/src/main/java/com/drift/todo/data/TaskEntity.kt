package com.drift.todo.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TimeKind

@Entity(
    tableName = "tasks",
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
        Index(value = ["completedAt"]),
        Index(value = ["dueAt"]),
        Index(value = ["dueDay"]),
        Index(value = ["createdAt"]),
    ],
)
internal data class TaskEntity(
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
)

internal fun TaskEntity.toDomain(): TaskItem = TaskItem(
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

internal fun TaskItem.toEntity(): TaskEntity = TaskEntity(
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
