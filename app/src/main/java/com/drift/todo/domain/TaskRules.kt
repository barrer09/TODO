package com.drift.todo.domain

import java.time.ZoneId

object TaskRules {
    fun validateTitle(title: String): String {
        val validated = title.trim()
        require(validated.isNotEmpty()) { "Task title must not be blank" }
        require(validated.length <= 200) { "Task title must not exceed 200 characters" }
        return validated
    }

    fun validateCategoryId(id: String): String {
        require(id.isNotBlank()) { "Category id must not be blank" }
        require(id != UncategorizedTerritory.KEY) {
            "Category id '$id' is reserved for uncategorized tasks"
        }
        return id
    }

    fun validateCategoryName(name: String): String {
        val validated = name.trim()
        require(validated.isNotEmpty()) { "Category name must not be blank" }
        require(validated.length <= 24) { "Category name must not exceed 24 characters" }
        return validated
    }

    private data class SortEntry(
        val task: TaskItem,
        val isFoggy: Boolean,
        val sortKey: Long?,
    )

    /**
     * Filters and sorts without changing [tasks]. Title and notes are
     * matched case-insensitively; sorting is stable for equal values.
     *
     * Tasks in the fog come after every active task (whatever their priority) and before
     * completed ones. `now` decides who has drifted; it is passed in so the rule stays testable.
     */
    fun filterTasks(
        tasks: List<TaskItem>,
        query: TaskQuery,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<TaskItem> {
        val searchText = query.text.trim()
        val entries = tasks.mapNotNull { task ->
            if (matchesStatus(task, query.status) &&
                matchesCategory(task, query) &&
                matchesText(task, searchText)
            ) {
                SortEntry(
                    task = task,
                    isFoggy = FogRules.isFoggy(task, now),
                    sortKey = TimeRules.sortKey(task, zone),
                )
            } else {
                null
            }
        }

        return entries
            .sortedWith(
                compareBy<SortEntry> { it.task.isCompleted }
                    .thenBy { it.isFoggy }
                    .thenByDescending { it.task.priority.weight }
                    .thenBy(nullsLast(naturalOrder())) { it.sortKey }
                    .thenByDescending { it.task.createdAt },
            )
            .map(SortEntry::task)
    }

    private fun matchesStatus(task: TaskItem, status: TaskStatus): Boolean = when (status) {
        TaskStatus.OPEN -> !task.isCompleted
        TaskStatus.DONE -> task.isCompleted
        TaskStatus.ALL -> true
    }

    private fun matchesCategory(task: TaskItem, query: TaskQuery): Boolean = when {
        query.uncategorizedOnly -> task.categoryId == null
        query.categoryId != null -> task.categoryId == query.categoryId
        else -> true
    }

    private fun matchesText(task: TaskItem, text: String): Boolean {
        if (text.isEmpty()) return true
        return task.title.contains(text, ignoreCase = true) ||
            task.notes.contains(text, ignoreCase = true)
    }
}
