package com.drift.todo.domain

/**
 * Fog is where tasks go when no date was ever chosen for them.
 *
 * There are two ways in:
 * - the user puts a task into the fog on purpose ([TaskItem.isFog]);
 * - nobody has touched an open, unscheduled task for [QUIET_DAYS] days (lazy decay: nothing
 *   is scheduled, the age is worked out from `updatedAt` whenever the rules are asked).
 *
 * A task in the fog is still a task. It is not nagged about, not counted among the active
 * tasks and not placed in the priority spotlight; one tap brings it back.
 */
object FogRules {
    const val QUIET_DAYS = 21

    const val QUIET_MILLIS = QUIET_DAYS * 24L * 60L * 60L * 1000L

    /** True when an untouched, unscheduled, open task has grown quiet long enough to drift. */
    fun hasDrifted(task: TaskItem, now: Long): Boolean {
        if (task.isCompleted || task.isFog) return false
        if (task.dueAt != null || task.dueDay != null) return false
        if (now <= task.updatedAt) return false
        return if (task.updatedAt <= Long.MAX_VALUE - QUIET_MILLIS) {
            now >= task.updatedAt + QUIET_MILLIS
        } else {
            false
        }
    }

    /** Effective fog: the explicit flag, or the quiet decay. Completed tasks are never in fog. */
    fun isFoggy(task: TaskItem, now: Long): Boolean {
        if (task.isCompleted) return false
        return task.isFog || hasDrifted(task, now)
    }

    /**
     * Milliseconds until an untimed open task would drift in on its own.
     * Null when the rule cannot apply (completed, already in fog, or a landing point exists).
     */
    fun quietRemaining(task: TaskItem, now: Long): Long? {
        if (task.isCompleted || task.isFog) return null
        if (task.dueAt != null || task.dueDay != null) return null
        if (task.updatedAt > Long.MAX_VALUE - QUIET_MILLIS) return QUIET_MILLIS
        val driftAt = task.updatedAt + QUIET_MILLIS
        if (now >= driftAt) return 0L
        return if (now < 0L && driftAt > Long.MAX_VALUE + now) Long.MAX_VALUE else (driftAt - now)
    }
}
