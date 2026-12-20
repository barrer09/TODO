package com.drift.todo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FogRulesTest {
    private val day = FogRules.QUIET_MILLIS
    private val now = 10L * day

    @Test
    fun anUntimedOpenTaskDriftsInExactlyAfterTheQuietWindow() {
        val quiet = untimed("quiet", updatedAt = now - day + 1)
        assertFalse(FogRules.hasDrifted(quiet, now))
        assertFalse(FogRules.isFoggy(quiet, now))

        val drifted = untimed("drifted", updatedAt = now - day)
        assertTrue(FogRules.hasDrifted(drifted, now))
        assertTrue(FogRules.isFoggy(drifted, now))
    }

    @Test
    fun aLandingPointOrCompletionKeepsATaskOutOfTheDrift() {
        val dated = untimed("dated", updatedAt = 1).copy(dueAt = now + day)
        val wholeDay = untimed("whole", updatedAt = 1).copy(dueDay = 20_000)
        val done = untimed("done", updatedAt = 1).copy(completedAt = 50)

        assertFalse(FogRules.isFoggy(dated, now))
        assertFalse(FogRules.isFoggy(wholeDay, now))
        assertFalse(FogRules.isFoggy(done, now))
        assertNull(FogRules.quietRemaining(dated, now))
        assertNull(FogRules.quietRemaining(wholeDay, now))
        assertNull(FogRules.quietRemaining(done, now))
    }

    @Test
    fun theExplicitFlagPutsATaskInTheFogWithoutWaiting() {
        val flagged = untimed("flagged", updatedAt = now - 1).copy(isFog = true)

        assertTrue(FogRules.isFoggy(flagged, now))
        assertNull(FogRules.quietRemaining(flagged, now))
        // The decay helper only describes the quiet rule; the flag is what makes it foggy.
        assertFalse(FogRules.hasDrifted(flagged, now))
    }

    @Test
    fun aCompletedTaskIsNeverInTheFogEvenWhenFlagged() {
        val done = untimed("done", updatedAt = 1).copy(isFog = true, completedAt = 5)

        assertFalse(FogRules.isFoggy(done, now))
    }

    @Test
    fun quietRemainingCountsDownToTheMomentOfDrift() {
        val fresh = untimed("fresh", updatedAt = now)
        assertEquals(day, FogRules.quietRemaining(fresh, now))
        assertEquals(1L, FogRules.quietRemaining(fresh, now + day - 1))
        assertEquals(0L, FogRules.quietRemaining(fresh, now + day))
        assertEquals(0L, FogRules.quietRemaining(fresh, now + 5 * day))
    }

    @Test
    fun fogSinksBelowEveryActiveTaskWhateverItsPriorityAndBeforeCompletedOnes() {
        val active = untimed("active", updatedAt = now).copy(priority = Priority.LOW)
        val foggedHigh = untimed("fogged-high", updatedAt = now).copy(priority = Priority.HIGH, isFog = true)
        val drifted = untimed("drifted", updatedAt = 1).copy(priority = Priority.HIGH)
        val done = untimed("done", updatedAt = now).copy(completedAt = now)

        val order = TaskRules.filterTasks(
            listOf(foggedHigh, done, drifted, active),
            TaskQuery(status = TaskStatus.ALL),
            now = now,
        ).map(TaskItem::id)

        assertEquals(listOf("active", "fogged-high", "drifted", "done"), order)
    }

    @Test
    fun aFoggedDeadlineIsNotCountedAsOverdueNorDoesItNarrate() {
        val deadline = untimed("deadline", updatedAt = now).copy(
            dueAt = now - day,
            timeKind = TimeKind.DEADLINE,
        )
        assertTrue(TimeRules.isOverdue(deadline, now))
        assertTrue(TimeRules.landingNote(deadline, now)!!.startsWith("逾期"))

        val fogged = deadline.copy(isFog = true)
        assertFalse(TimeRules.isOverdue(fogged, now))
        assertNull(TimeRules.landingNote(fogged, now))
        assertNull(TimeRules.overdueDays(fogged, now))
    }

    @Test
    fun normalizeKeepsTheFogFlag() {
        val fogged = untimed("fogged", updatedAt = now).copy(isFog = true, dueAt = now)

        assertTrue(TimeRules.normalize(fogged).isFog)
    }

    private fun untimed(id: String, updatedAt: Long): TaskItem = TaskItem(
        id = id,
        title = id,
        createdAt = updatedAt,
        updatedAt = updatedAt,
    )
}
