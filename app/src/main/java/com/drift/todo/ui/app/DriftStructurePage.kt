package com.drift.todo.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.drift.todo.ui.theme.LocalDriftPalette
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.drift.todo.domain.Category
import com.drift.todo.domain.FogRules
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TimeRules
import com.drift.todo.domain.UncategorizedTerritory
import com.drift.todo.ui.semantics.DriftSemantics
import java.time.ZoneId

/**
 * The linear reading of the same task field: a full-screen page where every task is a row
 * that can be read, opened, completed or re-prioritised without seeing or dragging a bubble.
 */
@Composable
internal fun DriftStructurePage(
    tasks: List<TaskItem>,
    categories: List<Category>,
    busy: Boolean,
    message: String? = null,
    isError: Boolean = false,
    onTaskClick: (String) -> Unit,
    onToggleComplete: (String, Boolean) -> Unit,
    onSetPriority: (String, Priority) -> Unit,
    onSetFog: ((String, Boolean) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val zone = remember { ZoneId.systemDefault() }
    val now = remember(tasks) { System.currentTimeMillis() }
    val palette = LocalDriftPalette.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        SyncDialogSystemBars()
        Column(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(palette.background, palette.backgroundMid, palette.canvasDeep)))
                .safeDrawingPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                DriftText(
                    "STRUCTURE / 列表视图",
                    size = 12,
                    mono = true,
                    color = Lime,
                    weight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp).semantics { heading() },
                )
                OrbitAction("×", onDismiss, description = "关闭STRUCTURE / 列表视图")
            }
            OperationNotice(message, isError)
            DriftText("与主界面使用相同的状态和搜索条件。每条都读得出状态、优先级与时间。", size = 13, color = Fog)
            if (tasks.isEmpty()) {
                DriftText("暂无匹配任务。", color = Fog)
            } else {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(tasks, key = { it.id }) { task ->
                        val categoryName = categories.firstOrNull { it.id == task.categoryId }?.name ?: UncategorizedTerritory.NAME
                        StructureTaskRow(
                            task = task,
                            categoryName = categoryName,
                            zone = zone,
                            busy = busy,
                            onTaskClick = onTaskClick,
                            onToggleComplete = onToggleComplete,
                            onSetPriority = onSetPriority,
                            onSetFog = onSetFog,
                            now = now,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StructureTaskRow(
    task: TaskItem,
    categoryName: String,
    zone: ZoneId,
    busy: Boolean,
    onTaskClick: (String) -> Unit,
    onToggleComplete: (String, Boolean) -> Unit,
    onSetPriority: (String, Priority) -> Unit,
    onSetFog: ((String, Boolean) -> Unit)?,
    now: Long,
) {
    val palette = LocalDriftPalette.current
    val foggy = FogRules.isFoggy(task, now)
    val overdue = TimeRules.isOverdue(task, now, zone)
    val note = TimeRules.landingNote(task, now, zone)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surface)
            .border(if (overdue) 1.5.dp else 1.dp, if (overdue) Coral else Stroke, RoundedCornerShape(16.dp))
            .padding(start = 4.dp, top = 4.dp, bottom = 4.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .toggleable(
                    value = task.isCompleted,
                    enabled = !busy,
                    role = Role.Checkbox,
                    onValueChange = { onToggleComplete(task.id, it) },
                )
                .semantics {
                    contentDescription = if (task.isCompleted) "取消完成：${task.title}" else "完成：${task.title}"
                    stateDescription = DriftSemantics.completion(task.isCompleted)
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (task.isCompleted) Lime else Color.Transparent)
                    .border(2.dp, if (task.isCompleted) Lime else palette.pillCheckRing, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (task.isCompleted) DriftText("✓", size = 12, color = OnFocus, weight = FontWeight.Bold)
            }
        }
        Column(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = !busy, onClickLabel = DriftSemantics.openTask(task.title), role = Role.Button) {
                    onTaskClick(task.id)
                }
                .semantics {
                    contentDescription = task.title
                    stateDescription = DriftSemantics.taskState(task, categoryName, zone, now)
                    if (!busy) {
                        customActions = DriftSemantics.taskActions(
                            task = task,
                            onSetCompleted = { onToggleComplete(task.id, it) },
                            onSetPriority = { onSetPriority(task.id, it) },
                            onSetFog = onSetFog?.let { handler -> { fog: Boolean -> handler(task.id, fog) } },
                            foggy = foggy,
                        )
                    }
                }
                .padding(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            DriftText(
                task.title.ifBlank { "未命名事项" },
                size = 16,
                color = if (task.isCompleted || foggy) CompletedInk else Ink,
                weight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            DriftText(
                "$categoryName · ${DriftSemantics.timing(task, zone)}" + (note?.let { " · $it" } ?: "") +
                    if (foggy) " · ◌ 在雾里" else "",
                size = 12,
                color = if (overdue) Coral else Fog,
            )
        }
        if (foggy && !task.isCompleted && onSetFog != null) {
            OrbitAction(
                "转正",
                { onSetFog(task.id, false) },
                enabled = !busy,
                description = "从雾里转正：${task.title}",
            )
        }
    }
}
