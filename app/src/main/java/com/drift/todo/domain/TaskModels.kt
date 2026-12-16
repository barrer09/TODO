package com.drift.todo.domain

enum class Priority(val weight: Int) {
    LOW(0),
    NORMAL(1),
    HIGH(2),
}

data class TaskItem(
    val id: String,
    val title: String,
    val notes: String = "",
    val categoryId: String? = null,
    val priority: Priority = Priority.NORMAL,
    val dueAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val completedAt: Long? = null,
) {
    val isCompleted: Boolean
        get() = completedAt != null
}

data class Category(
    val id: String,
    val name: String,
    val color: Long,
    val symbol: String,
    val sortOrder: Int = 0,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationLabel: String? = null,
) {
    val hasLocation: Boolean
        get() = latitude != null && longitude != null
}

data class LocationSnapshot(
    val latitude: Double,
    val longitude: Double,
    val updatedAt: Long,
    val placeName: String? = null,
)

data class CategoryMatch(
    val category: Category,
    val distanceMeters: Double,
)

enum class TaskStatus {
    OPEN,
    DONE,
    ALL,
}

data class TaskQuery(
    val text: String = "",
    val categoryId: String? = null,
    val uncategorizedOnly: Boolean = false,
    val status: TaskStatus = TaskStatus.OPEN,
)

class DuplicateCategoryNameException : IllegalArgumentException("Category name must be unique (case-insensitive)")
