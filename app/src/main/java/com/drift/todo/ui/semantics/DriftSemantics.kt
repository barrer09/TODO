package com.drift.todo.ui.semantics

import androidx.compose.ui.semantics.CustomAccessibilityAction
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TimeKind
import com.drift.todo.domain.TimeRules
import java.time.ZoneId

/**
 * The one place where the sentences spoken by the screen reader are written.
 *
 * The nebula field and the linear STRUCTURE page both read from here, so the same task
 * never gets two different names depending on how the user reaches it.
 */
internal object DriftSemantics {
    const val SET_HIGH = "设为高优先级"
    const val SET_NORMAL = "设为普通优先级"
    const val MARK_DONE = "标记为已完成"
    const val MARK_OPEN = "标记为未完成"

    /** A category orb: its symbol, how many tasks it holds and how many of them are urgent. */
    fun orb(symbol: String, name: String, count: Int, highCount: Int): String =
        "$symbol $name，${count} 件待办，${highCount} 件高优先级"

    fun openOrb(name: String): String = "打开 $name"

    fun completion(isCompleted: Boolean): String = if (isCompleted) "已完成" else "未完成"

    fun priority(priority: Priority): String = if (priority == Priority.HIGH) "高" else "普通"

    /** What the landing point means, not just when it is. */
    fun timing(task: TaskItem, zone: ZoneId = ZoneId.systemDefault()): String {
        val label = TimeRules.dueLabel(task, zone)
        if (label == TimeRules.UNSCHEDULED_LABEL) return label
        val kind = when (task.timeKind) {
            TimeKind.PLAN -> "计划"
            TimeKind.DEADLINE -> "截止"
            TimeKind.APPOINTMENT -> "约会"
        }
        return "$kind $label"
    }

    /** Everything a reader needs to judge a task without seeing the field. */
    fun taskState(task: TaskItem, categoryName: String, zone: ZoneId = ZoneId.systemDefault()): String =
        "$categoryName，${completion(task.isCompleted)}，${priority(task.priority)}优先级，${timing(task, zone)}"

    fun openTask(title: String): String = "打开 $title"

    /**
     * Actions a reader can take without dragging the bubble into the focus ring.
     * Labels name exactly what will happen.
     */
    fun taskActions(
        task: TaskItem,
        onSetCompleted: (Boolean) -> Unit,
        onSetPriority: (Priority) -> Unit,
    ): List<CustomAccessibilityAction> = listOf(
        CustomAccessibilityAction(if (task.priority == Priority.HIGH) SET_NORMAL else SET_HIGH) {
            onSetPriority(if (task.priority == Priority.HIGH) Priority.NORMAL else Priority.HIGH)
            true
        },
        CustomAccessibilityAction(if (task.isCompleted) MARK_OPEN else MARK_DONE) {
            onSetCompleted(!task.isCompleted)
            true
        },
    )
}
