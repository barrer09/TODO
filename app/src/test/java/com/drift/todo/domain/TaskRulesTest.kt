package com.drift.todo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskRulesTest {
    @Test
    fun validateTitle_trimsAndChecksLength() {
        assertEquals("Buy milk", TaskRules.validateTitle("  Buy milk  "))
        assertEquals("a".repeat(200), TaskRules.validateTitle("a".repeat(200)))
        assertThrows<IllegalArgumentException> { TaskRules.validateTitle(" \t ") }
        assertThrows<IllegalArgumentException> { TaskRules.validateTitle("a".repeat(201)) }
    }

    @Test
    fun validateCategoryId_rejectsBlankAndReservedUncategorizedKey() {
        assertEquals("work-1", TaskRules.validateCategoryId("work-1"))
        assertThrows<IllegalArgumentException> { TaskRules.validateCategoryId("   ") }
        assertThrows<IllegalArgumentException> { TaskRules.validateCategoryId(UncategorizedTerritory.KEY) }
    }

    @Test
    fun validateCategoryName_trimsAndChecksLength() {
        assertEquals("工作", TaskRules.validateCategoryName(" 工作 "))
        assertEquals("a".repeat(24), TaskRules.validateCategoryName("a".repeat(24)))
        assertThrows<IllegalArgumentException> { TaskRules.validateCategoryName("") }
        assertThrows<IllegalArgumentException> { TaskRules.validateCategoryName("a".repeat(25)) }
    }

    @Test
    fun filterTasks_matchesTextAgainstTitleAndNotesIgnoringCase() {
        val byTitle = task(id = "title", title = "Call Alice", notes = "at noon")
        val byNotes = task(id = "notes", title = "Errands", notes = "Mention ALICE")

        assertEquals(
            listOf(byTitle, byNotes).map(TaskItem::id),
            TaskRules.filterTasks(
                listOf(byTitle, byNotes, task(id = "other", title = "Other")),
                TaskQuery(text = " alice ", status = TaskStatus.ALL),
            ).map(TaskItem::id),
        )
    }

    @Test
    fun filterTasks_appliesCategoryAndStatusFilters() {
        val workOpen = task(id = "work-open", categoryId = "work")
        val workDone = task(id = "work-done", categoryId = "work", completedAt = 1L)
        val personal = task(id = "personal", categoryId = "personal")
        val uncategorized = task(id = "none", categoryId = null)
        val all = listOf(workOpen, workDone, personal, uncategorized)

        assertEquals(listOf(workOpen), TaskRules.filterTasks(all, TaskQuery(categoryId = "work")))
        assertEquals(
            listOf(workDone),
            TaskRules.filterTasks(all, TaskQuery(categoryId = "work", status = TaskStatus.DONE)),
        )
        assertEquals(
            listOf(uncategorized),
            TaskRules.filterTasks(all, TaskQuery(uncategorizedOnly = true)),
        )
        assertEquals(4, TaskRules.filterTasks(all, TaskQuery(status = TaskStatus.ALL)).size)
    }

    @Test
    fun filterTasks_sortsOpenBeforeDonePriorityDueAndCreated_withNullDueLast() {
        val tie = task(id = "tie", createdAt = 100L)
        val newest = task(id = "newest", createdAt = 200L)
        val nullDue = task(id = "null-due", createdAt = 300L)
        val laterDue = task(id = "later", dueAt = 20L, createdAt = 400L)
        val soonerDue = task(id = "sooner", dueAt = 10L, createdAt = 500L)
        val low = task(id = "low", priority = Priority.LOW, dueAt = 1L, createdAt = 600L)
        val high = task(id = "high", priority = Priority.HIGH, dueAt = 30L, createdAt = 700L)
        val completed = task(
            id = "completed",
            priority = Priority.HIGH,
            dueAt = 1L,
            createdAt = 800L,
            completedAt = 900L,
        )

        val result = TaskRules.filterTasks(
            listOf(tie, completed, nullDue, soonerDue, low, newest, laterDue, high),
            TaskQuery(status = TaskStatus.ALL),
            now = 0L, // before any task could have drifted into the fog
        )

        assertEquals(
            // Undated tasks follow dated tasks, then newest creation comes first.
            listOf("high", "sooner", "later", "null-due", "newest", "tie", "low", "completed"),
            result.map(TaskItem::id),
        )
    }

    @Test
    fun filterTasks_keepsOriginalOrderForExactSortTies() {
        val first = task(id = "first", createdAt = 10L)
        val second = task(id = "second", createdAt = 10L)

        assertEquals(
            listOf(first, second),
            TaskRules.filterTasks(listOf(first, second), TaskQuery()),
        )
    }

    @Test
    fun completionIsDerivedFromTimestamp() {
        val item = task(id = "one")
        assertFalse(item.isCompleted)
        assertTrue(item.copy(completedAt = 123L).isCompleted)
    }

    private fun task(
        id: String,
        title: String = id,
        notes: String = "",
        categoryId: String? = null,
        priority: Priority = Priority.NORMAL,
        dueAt: Long? = null,
        createdAt: Long = 0L,
        completedAt: Long? = null,
    ): TaskItem = TaskItem(
        id = id,
        title = title,
        notes = notes,
        categoryId = categoryId,
        priority = priority,
        dueAt = dueAt,
        createdAt = createdAt,
        updatedAt = createdAt,
        completedAt = completedAt,
    )
}

private inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
    try {
        block()
    } catch (error: Throwable) {
        if (error is T) return error
        throw error
    }
    throw AssertionError("Expected ${T::class.java.name}")
}
