package com.drift.todo.ui.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drift.todo.data.TRASH_RETENTION_DAYS
import com.drift.todo.domain.Category
import com.drift.todo.domain.FogRules
import com.drift.todo.domain.LandingPoint
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TimeKind
import com.drift.todo.domain.TimeRules
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val DueDateFormatter = DateTimeFormatter.ofPattern("MM月dd日 HH:mm")

internal fun formatInstant(value: Long?): String = value?.let {
    Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DueDateFormatter)
} ?: "还未安排时间"

/** The landing point of a task as the user reads it. */
internal fun formatLanding(task: TaskItem): String = TimeRules.dueLabel(task)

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
    val startingDay = if (initial != null) initial.dueDay else initialDue?.let { TimeRules.epochDayOf(it) }
    val startingAllDay = initial?.isAllDay ?: false
    val startingKind = initial?.timeKind ?: TimeKind.PLAN
    val initialManualFog = initial?.isFog == true
    val initialDrifted = remember(initial?.id) {
        initial != null && !initial.isCompleted && !initial.isFog && FogRules.hasDrifted(initial, System.currentTimeMillis())
    }
    var categoryId by rememberSaveable(initial?.id) { mutableStateOf(startingCategory) }
    var dueAt by rememberSaveable(initial?.id) { mutableStateOf(startingDue) }
    var dueDay by rememberSaveable(initial?.id) { mutableStateOf(startingDay) }
    var isAllDay by rememberSaveable(initial?.id) { mutableStateOf(startingAllDay) }
    var timeKind by rememberSaveable(initial?.id) { mutableStateOf(startingKind.name) }
    // Keep manual `isFog` separate from passive 21-day drift so adding a deadline never traps a task in manual fog.
    var manualFog by rememberSaveable(initial?.id) { mutableStateOf(initialManualFog) }
    var fogTouched by rememberSaveable(initial?.id) { mutableStateOf(false) }
    var showDate by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    val hasLanding = dueAt != null || dueDay != null
    val effectiveFog = manualFog || (initialDrifted && !fogTouched && !hasLanding)
    val startingEffectiveFog = initialManualFog || (initialDrifted && startingDue == null && startingDay == null)
    val validCategoryIds = remember(categories) { categories.mapTo(HashSet()) { it.id } }
    val normalizedCategory = categoryId?.takeIf { it in validCategoryIds }
    val normalizedStartingCategory = startingCategory?.takeIf { it in validCategoryIds }
    val dirty = title.trim() != (initial?.title ?: "") || notes != (initial?.notes ?: "") ||
        priority != (initial?.priority?.name ?: Priority.NORMAL.name) || normalizedCategory != normalizedStartingCategory ||
        dueAt != startingDue || dueDay != startingDay || isAllDay != startingAllDay || timeKind != startingKind.name ||
        effectiveFog != startingEffectiveFog
    val dismiss = { if (!busy) { if (dirty) confirmDiscard = true else onDismiss() } }
    val buildDraft: () -> TaskItem = {
        val now = System.currentTimeMillis()
        TaskItem(
            id = initial?.id ?: UUID.randomUUID().toString(),
            title = title.trim(),
            notes = notes,
            categoryId = normalizedCategory,
            priority = Priority.valueOf(priority),
            dueAt = dueAt,
            createdAt = initial?.createdAt ?: now,
            updatedAt = now,
            completedAt = initial?.completedAt,
            dueDay = dueDay,
            isAllDay = isAllDay,
            timeKind = TimeKind.valueOf(timeKind),
            isFog = effectiveFog,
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
                    OrbitAction(
                        "${category?.symbol ?: "○"} ${category?.name ?: "未分类"}",
                        { categoryId = category?.id },
                        Modifier.weight(1f),
                        selected = normalizedCategory == category?.id,
                        enabled = !busy,
                    )
                }
            }
        }
        OrbitAction("＋ 自定义领域", onManageCategories, enabled = !busy)

        DriftText("02 / 时间落点", size = 12, color = Fog, mono = true)
        val dueLabel = TimeRules.dueLabelOf(dueAt, dueDay, isAllDay)
        OrbitAction(
            dueLabel,
            { showDate = true },
            Modifier.fillMaxWidth(),
            enabled = !busy,
            description = "时间落点：$dueLabel，点击选择某一天或某个时刻",
        )
        val previewNow = remember(dueAt, dueDay, isAllDay, timeKind, effectiveFog, initial?.completedAt) {
            System.currentTimeMillis()
        }
        val previewTask = remember(dueAt, dueDay, isAllDay, timeKind, effectiveFog, initial?.id, initial?.completedAt, previewNow) {
            TaskItem(
                id = initial?.id ?: "draft-preview",
                title = "preview",
                dueAt = dueAt,
                createdAt = initial?.createdAt ?: previewNow,
                updatedAt = previewNow,
                completedAt = initial?.completedAt,
                dueDay = dueDay,
                isAllDay = isAllDay,
                timeKind = TimeKind.valueOf(timeKind),
                isFog = effectiveFog,
            )
        }
        val landingNote = TimeRules.landingNote(previewTask, previewNow)
        if (landingNote != null) {
            val overdue = TimeRules.isOverdue(previewTask, previewNow)
            DriftText(
                if (overdue) "$landingNote · 承诺已经错过，可以重新选择落点。" else "$landingNote · 可以重新选择落点。",
                size = 12,
                color = if (overdue) Coral else Fog,
            )
        }

        DriftText("03 / 这个时间意味着什么", size = 12, color = Fog, mono = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TimeKind.entries.forEach { kind ->
                OrbitAction(kind.label, { timeKind = kind.name }, Modifier.weight(1f), selected = timeKind == kind.name, enabled = !busy)
            }
        }
        DriftText(
            when (TimeKind.valueOf(timeKind)) {
                TimeKind.PLAN -> "计划：大约在那个时刻要做，过了也不算数。"
                TimeKind.DEADLINE -> "截止：那个时刻之前必须完成，过了就算逾期。"
                TimeKind.APPOINTMENT -> "约会：必须到场的时刻，过了就算逾期。"
            },
            size = 12,
            color = Fog,
        )

        DriftText("04 / 引力强度 · 优先级", size = 12, color = Fog, mono = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Priority.entries.forEach { value ->
                OrbitAction(
                    when (value) {
                        Priority.LOW -> "低"
                        Priority.NORMAL -> "普通"
                        Priority.HIGH -> "高"
                    },
                    { priority = value.name },
                    Modifier.weight(1f),
                    selected = value.name == priority,
                    enabled = !busy,
                )
            }
        }
        if (initial?.isCompleted != true) {
            DriftText("05 / 雾", size = 12, color = Fog, mono = true)
            OrbitAction(
                if (effectiveFog) "从雾里转正" else "放进雾里",
                {
                    fogTouched = true
                    manualFog = !effectiveFog
                },
                Modifier.fillMaxWidth(),
                selected = effectiveFog,
                enabled = !busy,
                description = if (effectiveFog) "从雾里转正" else "放进雾里",
            )
            DriftText(
                if (effectiveFog) "在雾里：不排在前面、不催、不占高亮，随时可以转正。"
                else "放进雾里后，它不排在前面、不催、不占高亮。没有时间落点又 ${FogRules.QUIET_DAYS} 天没动过的待办会自动沉入雾里。",
                size = 12,
                color = Fog,
            )
        }
        OrbitAction(
            if (busy) "正在保存…" else if (initial == null) "放入任务场 ↗" else "保存这条轨迹 ↗",
            { onSave(buildDraft()) },
            Modifier.fillMaxWidth(),
            selected = true,
            enabled = title.isNotBlank() && !busy,
        )
        if (initial != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OrbitAction(
                    if (initial.isCompleted) "重新开启" else "✓ 已完成",
                    { onComplete(buildDraft()) },
                    Modifier.weight(1f),
                    enabled = !busy && title.isNotBlank(),
                )
                OrbitAction("移出任务场", { confirmDelete = true }, Modifier.weight(1f), enabled = !busy)
            }
            DriftText("创建于 ${formatInstant(initial.createdAt)}", size = 11, color = Fog)
        }
    }
    if (showDate) {
        TimeOrbit(
            current = dueAt,
            currentDay = dueDay,
            allDay = isAllDay,
            onChoose = { landing: LandingPoint ->
                dueAt = landing.dueAt
                dueDay = landing.dueDay
                isAllDay = landing.isAllDay
                showDate = false
            },
            onDismiss = { showDate = false },
        )
    }
    if (confirmDelete && initial != null) {
        ConfirmChamber(
            title = "移出任务场？",
            body = "将删除「${initial.title}」。它会进入回收站保留 $TRASH_RETENTION_DAYS 天，可随时找回。",
            confirm = "删除任务",
            busy = busy,
            onDismiss = { confirmDelete = false },
            onConfirm = { onDelete(initial) },
            message = message,
            isError = isError,
        )
    }
    if (confirmDiscard) {
        ConfirmChamber(
            title = "保留这条信号吗？",
            body = "还有尚未保存的更改。回到专注舱保存，或丢弃本次修改。",
            confirm = "丢弃修改",
            busy = busy,
            onDismiss = { confirmDiscard = false },
            onConfirm = onDismiss,
        )
    }
}
