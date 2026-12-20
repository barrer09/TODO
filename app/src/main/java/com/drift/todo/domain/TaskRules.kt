package com.drift.todo.domain

object TaskRules {
    fun validateTitle(title: String): String {
        val validated = title.trim()
        require(validated.isNotEmpty()) { "Task title must not be blank" }
        require(validated.length <= 200) { "Task title must not exceed 200 characters" }
        return validated
    }

    fun validateCategoryName(name: String): String {
        val validated = name.trim()
        require(validated.isNotEmpty()) { "Category name must not be blank" }
        require(validated.length <= 24) { "Category name must not exceed 24 characters" }
        return validated
    }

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
    ): List<TaskItem> {
        val searchText = query.text.trim()
        val filtered = tasks.filter { task ->
            matchesStatus(task, query.status) &&
                matchesCategory(task, query) &&
                matchesText(task, searchText)
        }

        return filtered.sortedWith(
            compareBy<TaskItem> { it.isCompleted }
                .thenBy { FogRules.isFoggy(it, now) }
                .thenByDescending { it.priority.weight }
                .thenBy(nullsLast(naturalOrder())) { TimeRules.sortKey(it) }
                .thenByDescending { it.createdAt },
        )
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
