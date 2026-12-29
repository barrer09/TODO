package com.drift.todo.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.drift.todo.ui.theme.LocalDriftPalette
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.drift.todo.data.TRASH_RETENTION_DAYS
import com.drift.todo.domain.Category
import com.drift.todo.domain.TrashedTask
import com.drift.todo.domain.UncategorizedTerritory
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DeletedAtFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm")

private fun formatDeletedAt(value: Long): String =
    Instant.ofEpochMilli(value).atZone(ZoneId.systemDefault()).format(DeletedAtFormatter)

/**
 * The recovery bay: a linear page listing the tasks that were taken out of the field and are
 * still inside the 30-day window. Restoring reads the task back from the trash table, so it
 * also works after the app process was restarted.
 */
@Composable
internal fun DriftTrashPage(
    entries: List<TrashedTask>,
    categories: List<Category>,
    busy: Boolean,
    message: String? = null,
    isError: Boolean = false,
    onRestore: (String) -> Unit,
    onDismiss: () -> Unit,
) {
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
                    "RECOVERY BAY / 回收站",
                    size = 12,
                    mono = true,
                    color = Lime,
                    weight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp).semantics { heading() },
                )
                OrbitAction("×", onDismiss, description = "关闭RECOVERY BAY / 回收站")
            }
            OperationNotice(message, isError)
            DriftText(
                "删除的任务在这里保留 $TRASH_RETENTION_DAYS 天。找回后回到原来的领域与时间；" +
                    "领域如果已经不在了，就回到「${UncategorizedTerritory.NAME}」。",
                size = 13,
                color = Fog,
            )
            if (entries.isEmpty()) {
                DriftText("回收站是空的。", color = Fog)
            } else {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(entries, key = { it.task.id }) { entry ->
                        val categoryName = categories.firstOrNull { it.id == entry.task.categoryId }?.name ?: UncategorizedTerritory.NAME
                        TrashTaskRow(
                            entry = entry,
                            categoryName = categoryName,
                            busy = busy,
                            onRestore = onRestore,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashTaskRow(
    entry: TrashedTask,
    categoryName: String,
    busy: Boolean,
    onRestore: (String) -> Unit,
) {
    val title = entry.task.title.ifBlank { "未命名事项" }
    val palette = LocalDriftPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surface)
            .border(1.dp, Stroke, RoundedCornerShape(16.dp))
            .padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            DriftText(
                title,
                size = 16,
                color = Ink,
                weight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            DriftText("$categoryName · 删除于 ${formatDeletedAt(entry.deletedAt)}", size = 12, color = Fog)
        }
        OrbitAction(
            label = "找回",
            onClick = { onRestore(entry.task.id) },
            enabled = !busy,
            description = "找回 $title",
        )
    }
}
