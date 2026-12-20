package com.drift.todo.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * The single source of truth for what a time landing point means.
 *
 * Invariants kept by [normalize]:
 * - an all-day task has no clock time (`dueAt == null`) and keeps its calendar day (`dueDay`);
 * - a timed task always has `dueAt`, and `dueDay` is the local calendar day of that instant;
 * - an unscheduled task has neither.
 */
object TimeRules {
    private val DayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")
    private val TimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val ShortDayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM.dd")
    private val ShortFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM.dd HH:mm")

    const val UNSCHEDULED_LABEL = "还未安排时间"

    /** Applies the storage invariants. Every write path goes through this. */
    fun normalize(task: TaskItem, zone: ZoneId = ZoneId.systemDefault()): TaskItem = when {
        task.isAllDay -> task.copy(
            dueAt = null,
            dueDay = task.dueDay ?: task.dueAt?.let { epochDayOf(it, zone) },
        )
        task.dueAt != null -> task.copy(dueAt = task.dueAt, dueDay = epochDayOf(task.dueAt, zone))
        else -> task.copy(dueAt = null, dueDay = null)
    }

    fun epochDayOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()

    /** The calendar day of the landing point, or null when the task is unscheduled. */
    fun localDateOf(task: TaskItem, zone: ZoneId = ZoneId.systemDefault()): LocalDate? {
        task.dueDay?.let { return LocalDate.ofEpochDay(it) }
        task.dueAt?.let { return Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        return null
    }

    /**
     * The instant the landing point stops being honoured. An all-day task stops at the end of
     * its day; an unscheduled task never passes.
     */
    fun passesAt(task: TaskItem, zone: ZoneId = ZoneId.systemDefault()): Long? {
        if (task.isAllDay) {
            val day = task.dueDay ?: return null
            return LocalDate.ofEpochDay(day).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        }
        return task.dueAt
    }

    /**
     * Overdue means "the promise is broken": a deadline or an appointment that has passed.
     * A plan that has passed is not overdue — it simply did not happen.
     */
    fun isOverdue(task: TaskItem, now: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (task.isCompleted) return false
        // A task in the fog is not being held to its date: it does not nag, it does not count.
        if (FogRules.isFoggy(task, now)) return false
        if (task.timeKind == TimeKind.PLAN) return false
        val passes = passesAt(task, zone) ?: return false
        return now > passes
    }

    /** Whole days between the landing day and today, or null when there is no landing point. */
    fun overdueDays(task: TaskItem, now: Long, zone: ZoneId = ZoneId.systemDefault()): Int? {
        if (FogRules.isFoggy(task, now)) return null
        val date = localDateOf(task, zone) ?: return null
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(date, today).toInt()
        return if (days > 0) days else null
    }

    /**
     * A short note about the landing point, or null when there is nothing worth saying.
     * Overdue reads first; a passed plan only whispers.
     */
    fun landingNote(task: TaskItem, now: Long, zone: ZoneId = ZoneId.systemDefault()): String? {
        if (task.isCompleted) return null
        if (FogRules.isFoggy(task, now)) return null
        if (localDateOf(task, zone) == null) return null
        if (isOverdue(task, now, zone)) {
            val days = overdueDays(task, now, zone)
            return if (days != null && days >= 1) "逾期 $days 天" else "已过期"
        }
        if (task.timeKind == TimeKind.PLAN) {
            val passes = passesAt(task, zone) ?: return null
            if (now > passes) return "已过计划时间"
        }
        return null
    }

    /** The landing point as the user reads it. */
    fun dueLabel(task: TaskItem, zone: ZoneId = ZoneId.systemDefault()): String {
        return dueLabelOf(task.dueAt, task.dueDay, task.isAllDay, zone)
    }

    /** The landing point as the user reads it, without needing a whole task. */
    fun dueLabelOf(
        dueAt: Long?,
        dueDay: Long?,
        isAllDay: Boolean,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (isAllDay) {
            val day = dueDay ?: return UNSCHEDULED_LABEL
            return "${LocalDate.ofEpochDay(day).format(DayFormatter)} 整天"
        }
        val instant = dueAt ?: return UNSCHEDULED_LABEL
        val zoned = Instant.ofEpochMilli(instant).atZone(zone)
        return "${zoned.toLocalDate().format(DayFormatter)} ${zoned.toLocalTime().format(TimeFormatter)}"
    }

    /** A compact landing label for dense surfaces such as drifting bubbles. */
    fun dueShortLabel(task: TaskItem, zone: ZoneId = ZoneId.systemDefault()): String? {
        if (task.isAllDay) {
            val day = task.dueDay ?: return null
            return "${LocalDate.ofEpochDay(day).format(ShortDayFormatter)} 整天"
        }
        val dueAt = task.dueAt ?: return null
        return Instant.ofEpochMilli(dueAt).atZone(zone).format(ShortFormatter)
    }

    /** Comparable landing point used for sorting; all-day tasks sort at the start of their day. */
    fun sortKey(task: TaskItem, zone: ZoneId = ZoneId.systemDefault()): Long? {
        if (task.isAllDay) {
            val day = task.dueDay ?: return null
            return LocalDate.ofEpochDay(day).atStartOfDay(zone).toInstant().toEpochMilli()
        }
        return task.dueAt
    }

    /** Combines a calendar day and a clock time into one instant in the local zone. */
    fun instantOf(epochDay: Long, time: LocalTime, zone: ZoneId = ZoneId.systemDefault()): Long =
        LocalDate.ofEpochDay(epochDay).atTime(time).atZone(zone).toInstant().toEpochMilli()
}
