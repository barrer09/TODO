package com.drift.todo.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeRulesTest {
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    @Test
    fun normalize_allDayKeepsTheDayAndDropsTheInstant() {
        val day = LocalDate.of(2025, 3, 14).toEpochDay()
        val normalized = TimeRules.normalize(
            task(id = "all-day", dueAt = 1_000L, dueDay = day, isAllDay = true),
            zone,
        )

        assertNull(normalized.dueAt)
        assertEquals(day, normalized.dueDay)
        assertTrue(normalized.isAllDay)
    }

    @Test
    fun normalize_allDayWithoutDayDerivesTheDayFromTheInstant() {
        val instant = LocalDate.of(2025, 3, 14).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val normalized = TimeRules.normalize(task(id = "all-day", dueAt = instant, isAllDay = true), zone)

        assertNull(normalized.dueAt)
        assertEquals(LocalDate.of(2025, 3, 14).toEpochDay(), normalized.dueDay)
    }

    @Test
    fun normalize_timedTaskDerivesItsLocalCalendarDay() {
        val instant = LocalDate.of(2025, 3, 14).atTime(23, 30).atZone(zone).toInstant().toEpochMilli()
        val normalized = TimeRules.normalize(task(id = "timed", dueAt = instant), zone)

        assertEquals(instant, normalized.dueAt)
        assertEquals(LocalDate.of(2025, 3, 14).toEpochDay(), normalized.dueDay)
    }

    @Test
    fun normalize_unscheduledTaskHasNeitherDayNorInstant() {
        val normalized = TimeRules.normalize(task(id = "none"), zone)

        assertNull(normalized.dueAt)
        assertNull(normalized.dueDay)
    }

    @Test
    fun epochDayOf_usesTheLocalZoneNotUtc() {
        val instant = LocalDate.of(2025, 1, 1).atTime(0, 30).atZone(zone).toInstant().toEpochMilli()

        assertEquals(LocalDate.of(2025, 1, 1).toEpochDay(), TimeRules.epochDayOf(instant, zone))
    }

    @Test
    fun isOverdue_isFalseForPlansAndCompletedTasks() {
        val now = LocalDate.of(2025, 3, 14).atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        val past = LocalDate.of(2025, 3, 13).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()

        assertFalse(TimeRules.isOverdue(task(id = "plan", dueAt = past, timeKind = TimeKind.PLAN), now, zone))
        assertFalse(
            TimeRules.isOverdue(
                task(id = "done", dueAt = past, timeKind = TimeKind.DEADLINE, completedAt = now),
                now,
                zone,
            ),
        )
    }

    @Test
    fun isOverdue_isTrueForPassedDeadlinesAndAppointments() {
        val now = LocalDate.of(2025, 3, 14).atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        val past = LocalDate.of(2025, 3, 13).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()

        assertTrue(TimeRules.isOverdue(task(id = "deadline", dueAt = past, timeKind = TimeKind.DEADLINE), now, zone))
        assertTrue(TimeRules.isOverdue(task(id = "meeting", dueAt = past, timeKind = TimeKind.APPOINTMENT), now, zone))
    }

    @Test
    fun isOverdue_allDayTaskExpiresAtTheEndOfItsDay() {
        val day = LocalDate.of(2025, 3, 14)
        val beforeMidnight = day.atTime(23, 59).atZone(zone).toInstant().toEpochMilli()
        val afterMidnight = day.plusDays(1).atTime(0, 1).atZone(zone).toInstant().toEpochMilli()
        val task = task(id = "all-day", dueDay = day.toEpochDay(), isAllDay = true, timeKind = TimeKind.DEADLINE)

        assertFalse(TimeRules.isOverdue(task, beforeMidnight, zone))
        assertTrue(TimeRules.isOverdue(task, afterMidnight, zone))
    }

    @Test
    fun landingNote_countsOverdueDaysAndOnlyWhispersAboutPlans() {
        val now = LocalDate.of(2025, 3, 14).atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        val twoDaysAgo = LocalDate.of(2025, 3, 12).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()

        assertEquals("逾期 2 天", TimeRules.landingNote(task(id = "deadline", dueAt = twoDaysAgo, timeKind = TimeKind.DEADLINE), now, zone))
        assertEquals("已过计划时间", TimeRules.landingNote(task(id = "plan", dueAt = twoDaysAgo, timeKind = TimeKind.PLAN), now, zone))
        assertNull(TimeRules.landingNote(task(id = "none"), now, zone))
    }

    @Test
    fun landingNote_isSilentForCompletedTasks() {
        val now = LocalDate.of(2025, 3, 14).atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        val past = LocalDate.of(2025, 3, 12).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()

        assertNull(TimeRules.landingNote(task(id = "done", dueAt = past, timeKind = TimeKind.DEADLINE, completedAt = now), now, zone))
    }

    @Test
    fun dueLabel_speaksTimedWholeDayAndUnscheduledDifferently() {
        val timed = LocalDate.of(2025, 3, 14).atTime(9, 5).atZone(zone).toInstant().toEpochMilli()
        val day = LocalDate.of(2025, 3, 15).toEpochDay()

        assertEquals("3月14日 09:05", TimeRules.dueLabel(task(id = "timed", dueAt = timed), zone))
        assertEquals("3月15日 整天", TimeRules.dueLabel(task(id = "all-day", dueDay = day, isAllDay = true), zone))
        assertEquals(TimeRules.UNSCHEDULED_LABEL, TimeRules.dueLabel(task(id = "none"), zone))
    }

    @Test
    fun dueShortLabel_isCompactAndKeepsTheWholeDayWording() {
        val timed = LocalDate.of(2025, 3, 14).atTime(9, 5).atZone(zone).toInstant().toEpochMilli()
        val day = LocalDate.of(2025, 3, 15).toEpochDay()

        assertEquals("03.14 09:05", TimeRules.dueShortLabel(task(id = "timed", dueAt = timed), zone))
        assertEquals("03.15 整天", TimeRules.dueShortLabel(task(id = "all-day", dueDay = day, isAllDay = true), zone))
        assertNull(TimeRules.dueShortLabel(task(id = "none"), zone))
    }

    @Test
    fun sortKey_placesWholeDayTasksAtTheStartOfTheirDay() {
        val day = LocalDate.of(2025, 3, 15).toEpochDay()
        val expected = LocalDate.of(2025, 3, 15).atStartOfDay(zone).toInstant().toEpochMilli()

        assertEquals(expected, TimeRules.sortKey(task(id = "all-day", dueDay = day, isAllDay = true), zone))
        assertNull(TimeRules.sortKey(task(id = "none"), zone))
    }

    @Test
    fun instantOf_buildsALocalInstantFromDayAndClock() {
        val day = LocalDate.of(2025, 3, 15).toEpochDay()
        val expected = LocalDate.of(2025, 3, 15).atTime(LocalTime.of(18, 0)).atZone(zone).toInstant().toEpochMilli()

        assertEquals(expected, TimeRules.instantOf(day, LocalTime.of(18, 0), zone))
    }

    @Test
    fun localDateOf_forTimedTaskUsesDueAtInCurrentZoneNotStalePersistedDueDay() {
        val shanghai = ZoneId.of("Asia/Shanghai")
        val newYork = ZoneId.of("America/New_York")
        val instant = LocalDate.of(2025, 5, 2).atTime(1, 0).atZone(shanghai).toInstant().toEpochMilli()
        val staleShanghaiDay = LocalDate.of(2025, 5, 2).toEpochDay()
        val timedTask = task(id = "tz", dueAt = instant, dueDay = staleShanghaiDay, isAllDay = false, timeKind = TimeKind.DEADLINE)

        // In New York (UTC-4), 2025-05-02 01:00 UTC+8 is 2025-05-01 13:00.
        assertEquals(LocalDate.of(2025, 5, 1), TimeRules.localDateOf(timedTask, newYork))
        assertEquals("5月1日 13:00", TimeRules.dueLabel(timedTask, newYork))
    }

    @Test
    fun normalize_clearsAllDayWhenNoDateExistsAndGuardsInvalidDates() {
        val emptyAllDay = TimeRules.normalize(task(id = "empty", isAllDay = true), zone)
        assertFalse(emptyAllDay.isAllDay)
        assertNull(emptyAllDay.dueDay)
        assertNull(emptyAllDay.dueAt)

        val corrupted = task(id = "corrupt", dueDay = 999_999_999_999L, isAllDay = true, timeKind = TimeKind.DEADLINE)
        assertNull(TimeRules.sortKey(corrupted, zone))
        assertNull(TimeRules.passesAt(corrupted, zone))
        assertEquals(TimeRules.UNSCHEDULED_LABEL, TimeRules.dueLabel(corrupted, zone))
        assertFalse(TimeRules.isOverdue(corrupted, 1_000_000L, zone))
    }

    @Test
    fun overdueDays_isNullForCompletedTasks() {
        val now = LocalDate.of(2025, 3, 14).atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        val past = LocalDate.of(2025, 3, 10).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        assertNull(TimeRules.overdueDays(task(id = "done", dueAt = past, timeKind = TimeKind.DEADLINE, completedAt = now), now, zone))
    }

    private fun task(
        id: String,
        title: String = id,
        dueAt: Long? = null,
        dueDay: Long? = null,
        isAllDay: Boolean = false,
        timeKind: TimeKind = TimeKind.PLAN,
        createdAt: Long = 0L,
        completedAt: Long? = null,
    ): TaskItem = TaskItem(
        id = id,
        title = title,
        priority = Priority.NORMAL,
        dueAt = dueAt,
        createdAt = createdAt,
        updatedAt = createdAt,
        completedAt = completedAt,
        dueDay = dueDay,
        isAllDay = isAllDay,
        timeKind = timeKind,
    )
}
