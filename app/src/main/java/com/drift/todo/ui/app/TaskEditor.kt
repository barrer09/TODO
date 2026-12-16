package com.drift.todo.ui.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drift.todo.domain.Category
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val DueDateFormatter = DateTimeFormatter.ofPattern("MM月dd日 HH:mm")

internal fun formatDue(value: Long?): String = value?.let {
    Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DueDateFormatter)
} ?: "还未安排时间"

@Composable
internal fun TaskEditor(
    initial: TaskItem?,
    initialDue: Long?,
    initialCategory: String?,
    categories: List<Category>,
    busy: Boolean,
    message: String? = null,
    isError: Boolean = false,
    onSave: (TaskItem) -> Unit,
    onComplete: (TaskItem) -> Unit,
    onDelete: (TaskItem) -> Unit,
    onManageCategories: () -> Unit,
    onDismiss: () -> Unit,
) {
    var title by rememberSaveable(initial?.id) { mutableStateOf(initial?.title ?: "") }
    var notes by rememberSaveable(initial?.id) { mutableStateOf(initial?.notes ?: "") }
    var priority by rememberSaveable(initial?.id) { mutableStateOf(initial?.priority?.name ?: Priority.NORMAL.name) }
    val startingCategory = if (initial != null) initial.categoryId else initialCategory
    val startingDue = if (initial != null) initial.dueAt else initialDue
    var categoryId by rememberSaveable(initial?.id) { mutableStateOf(startingCategory) }
    var dueAt by rememberSaveable(initial?.id) { mutableStateOf(startingDue) }
    var showDate by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val dirty = title != (initial?.title ?: "") || notes != (initial?.notes ?: "") || priority != (initial?.priority?.name ?: Priority.NORMAL.name) || categoryId != startingCategory || dueAt != startingDue
    val dismiss = { if (!busy) { if (dirty) confirmDiscard = true else onDismiss() } }
    val draft: () -> TaskItem = {
        val now = System.currentTimeMillis()
        TaskItem(
            id = initial?.id ?: UUID.randomUUID().toString(), title = title.trim(), notes = notes,
            categoryId = categoryId.takeIf { id -> categories.any { it.id == id } },
            priority = Priority.valueOf(priority), dueAt = dueAt,
            createdAt = initial?.createdAt ?: now, updatedAt = now, completedAt = initial?.completedAt,
        )
    }

    Chamber(if (initial == null) "NEW SIGNAL / 放入一件事" else "FOCUS CHAMBER / 专注舱", dismiss) {
        OperationNotice(message, isError)
        SignalInput(title, { if (it.length <= 200) title = it }, "这一刻，想做什么？", big = true, singleLine = false, enabled = !busy)
        DriftText("${title.trim().length}/200 · 标题必填", size = 11, color = if (title.isBlank()) Fog else Lime)
        SignalInput(notes, { if (it.length <= 5000) notes = it }, "为这件事留下一点线索…", singleLine = false, enabled = !busy)

        DriftText("01 / 所属领域", size = 12, color = Fog, mono = true)
        val choices = listOf<Category?>(null) + categories
        choices.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { category ->
                    OrbitAction("${category?.symbol ?: "○"} ${category?.name ?: "未分类"}", { categoryId = category?.id }, Modifier.weight(1f), selected = categoryId == category?.id, enabled = !busy)
                }
            }
        }
        OrbitAction("＋ 自定义领域", onManageCategories, enabled = !busy)

        DriftText("02 / 时间落点", size = 12, color = Fog, mono = true)
        OrbitAction(formatDue(dueAt), { showDate = true }, Modifier.fillMaxWidth(), enabled = !busy)
        if (dueAt != null && dueAt!! < System.currentTimeMillis() && initial?.isCompleted != true) DriftText("已超过这个时间，可以重新选择落点。", size = 12, color = Coral)

        DriftText("03 / 引力强度 · 优先级", size = 12, color = Fog, mono = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Priority.entries.forEach { value ->
                OrbitAction(when (value) { Priority.LOW -> "低"; Priority.NORMAL -> "普通"; Priority.HIGH -> "高" }, { priority = value.name }, Modifier.weight(1f), selected = value.name == priority, enabled = !busy)
            }
        }
        OrbitAction(if (busy) "正在保存…" else if (initial == null) "放入任务场 ↗" else "保存这条轨迹 ↗", {
            onSave(draft())
        }, Modifier.fillMaxWidth(), selected = true, enabled = title.isNotBlank() && !busy)
        if (initial != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OrbitAction(if (initial.isCompleted) "重新开启" else "✓ 已完成", { onComplete(draft()) }, Modifier.weight(1f), enabled = !busy && title.isNotBlank())
                OrbitAction("移出任务场", { confirmDelete = true }, Modifier.weight(1f), enabled = !busy)
            }
            DriftText("创建于 ${formatDue(initial.createdAt)}", size = 11, color = Fog)
        }
    }
    if (showDate) TimeOrbit(dueAt, { dueAt = it; showDate = false }, { showDate = false })
    if (confirmDelete && initial != null) ConfirmChamber("移出任务场？", "将删除「${initial.title}」。删除后可在主界面撤销。", "删除任务", busy, { confirmDelete = false }, { onDelete(initial) })
    if (confirmDiscard) ConfirmChamber("保留这条信号吗？", "还有尚未保存的更改。回到专注舱保存，或丢弃本次修改。", "丢弃修改", busy, { confirmDiscard = false }, onDismiss)
}
