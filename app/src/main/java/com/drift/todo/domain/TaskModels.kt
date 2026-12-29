package com.drift.todo.domain

enum class Priority(val weight: Int) {
    LOW(0),
    NORMAL(1),
    HIGH(2),
}

/**
 * What a time landing point means for the task.
 *
 * [PLAN] is an intention ("I would like to do it around then"), [DEADLINE] is a
 * promise ("it must be finished by then"), [APPOINTMENT] is a fixed moment
 * ("I have to be there"). Only [DEADLINE] and [APPOINTMENT] can become overdue.
 */
enum class TimeKind(val label: String) {
    PLAN("计划"),
    DEADLINE("截止"),
    APPOINTMENT("约会"),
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
    /** Epoch day (local calendar date) of the landing point; null when unscheduled. */
    val dueDay: Long? = null,
    /** True when the landing point is a whole day and therefore carries no clock time. */
    val isAllDay: Boolean = false,
    /** Meaning of the landing point. */
    val timeKind: TimeKind = TimeKind.PLAN,
    /** True when the user put this task into the fog on purpose; see [FogRules]. */
    val isFog: Boolean = false,
) {
    val isCompleted: Boolean
        get() = completedAt != null
}

/**
 * A task that was deleted and is waiting in the trash for [deletedAt] to age out.
 *
 * The trash is a real table: the app reads this back from the database when restoring, so an
 * undo still works after the process was restarted.
 */
data class TrashedTask(
    val task: TaskItem,
    val deletedAt: Long,
)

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

data class LocationBinding(
    val latitude: Double,
    val longitude: Double,
    val locationLabel: String? = null,
)

data class LocationSnapshot(
    val latitude: Double,
    val longitude: Double,
    val updatedAt: Long,
    val placeName: String? = null,
)

/**
 * A landing point chosen by the user: a timed instant, a whole calendar day, or nothing.
 *
 * [dueAt] carries the clock time; [dueDay] carries the calendar day. An all-day landing has
 * a day and no instant; a timed landing has both; an empty landing has neither.
 */
data class LandingPoint(
    val dueAt: Long? = null,
    val dueDay: Long? = null,
    val isAllDay: Boolean = false,
) {
    val isEmpty: Boolean
        get() = dueAt == null && dueDay == null
}

/**
 * Shared domain metadata for the virtual uncategorized territory ("随手记").
 *
 * Visual tint is intentionally excluded from the domain layer; UI layers resolve it from the
 * active theme palette (`palette.info`).
 */
object UncategorizedTerritory {
    const val KEY: String = "__uncategorized__"
    const val NAME: String = "随手记"
    const val SYMBOL: String = "◇"
}

data class CategoryMatch(
    val category: Category,
    val distanceMeters: Double,
)

data class LaunchTargetMatch(
    val id: String,
    val name: String,
    val symbol: String,
    val distanceMeters: Double,
    val locationLabel: String? = null,
    val category: Category? = null,
) {
    val isUncategorized: Boolean
        get() = category == null

    companion object {
        fun ofCategory(category: Category, distanceMeters: Double): LaunchTargetMatch = LaunchTargetMatch(
            id = category.id,
            name = category.name,
            symbol = category.symbol,
            distanceMeters = distanceMeters,
            locationLabel = category.locationLabel,
            category = category,
        )

        fun uncategorized(location: LocationBinding, distanceMeters: Double): LaunchTargetMatch = LaunchTargetMatch(
            id = UncategorizedTerritory.KEY,
            name = UncategorizedTerritory.NAME,
            symbol = UncategorizedTerritory.SYMBOL,
            distanceMeters = distanceMeters,
            locationLabel = location.locationLabel,
            category = null,
        )
    }
}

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
