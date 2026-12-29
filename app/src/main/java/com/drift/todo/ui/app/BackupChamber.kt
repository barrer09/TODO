package com.drift.todo.ui.app

import android.content.ContentResolver
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.drift.todo.data.BackupFormatException
import com.drift.todo.domain.UncategorizedTerritory
import com.drift.todo.ui.theme.LocalDriftPalette
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Files bigger than this are refused before parsing; a Drift backup is text the user can read. */
internal const val MAX_BACKUP_BYTES = 4 * 1024 * 1024

/**
 * The cargo hold: the one place where data is allowed to leave the device — because the user
 * picked the file and the destination themselves.
 *
 * [includeLocations] only exists for export; a file that has no location fields imports fine.
 */
@Composable
internal fun BackupChamber(
    taskCount: Int,
    categoryCount: Int,
    busy: Boolean,
    status: String?,
    statusIsError: Boolean,
    onExport: (includeLocations: Boolean) -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit,
) {
    var includeLocations by rememberSaveable { mutableStateOf(false) }
    val palette = LocalDriftPalette.current

    Chamber("CARGO HOLD / 备份与迁移", onDismiss) {
        DriftText(
            "把任务场装进一个 JSON 文件，交给你自己保存。导入是合并，不会清空本机已有的任务。",
            size = 14,
            color = Fog,
        )
        DriftText(
            "现在有 $taskCount 件任务、$categoryCount 个分类。回收站里的任务不进备份。",
            size = 12,
            color = Fog,
        )
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(palette.surfaceElevated)
                .border(1.dp, palette.orbBorder, RoundedCornerShape(16.dp))
                .toggleable(
                    value = includeLocations,
                    enabled = !busy,
                    role = Role.Switch,
                    onValueChange = { includeLocations = it },
                )
                .semantics {
                    contentDescription = "包含分类坐标"
                    stateDescription = if (includeLocations) {
                        "已开启，导出文件包含分类与${UncategorizedTerritory.NAME}经纬度和地名"
                    } else {
                        "未开启，导出文件不包含经纬度和地名"
                    }
                }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f).clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                DriftText("包含分类坐标", size = 15, color = Ink, weight = FontWeight.Medium)
                DriftText(
                    "关闭时，文件里完全没有经纬度和地名；拿这样的文件导入，也不会抹掉本机分类与${UncategorizedTerritory.NAME}已有的位置。",
                    size = 12,
                    color = Fog,
                )
            }
            Box(
                Modifier
                    .size(width = 46.dp, height = 26.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (includeLocations) palette.focus else palette.switchOffTrack)
                    .padding(3.dp)
                    .clearAndSetSemantics { },
                contentAlignment = if (includeLocations) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (includeLocations) palette.onFocus else palette.switchOffThumb),
                )
            }
        }
        DriftText(
            "文件是明文的：里面写着任务标题、备注和分类名。导出到哪里、给谁看，由你决定。",
            size = 12,
            color = Coral,
        )
        OrbitAction(
            label = "导出为 JSON 文件…",
            onClick = { onExport(includeLocations) },
            modifier = Modifier.fillMaxWidth(),
            selected = true,
            enabled = !busy,
            description = "导出为 JSON 文件",
        )
        OrbitAction(
            label = "从文件导入…",
            onClick = onImport,
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            description = "从 JSON 文件导入",
        )
        if (status != null) OperationNotice(message = status, isError = statusIsError)
        DriftText(
            "导入时：同编号取较新；同名但编号不同的任务，也按更新时间较新者胜。被跳过的会写进报告。找不到的分类归入「${UncategorizedTerritory.NAME}」。",
            size = 12,
            color = Fog,
        )
    }
}

/** Reads a user-picked document, refusing anything larger than [MAX_BACKUP_BYTES]. */
internal suspend fun readBackupDocument(resolver: ContentResolver, uri: Uri): String =
    withContext(Dispatchers.IO) {
        val bytes = resolver.openInputStream(uri)?.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8 * 1024)
            while (true) {
                val read = stream.read(chunk)
                if (read < 0) break
                if (out.size() + read > MAX_BACKUP_BYTES) {
                    throw BackupFormatException("文件超过 4 MB，不像是漂移的备份。")
                }
                out.write(chunk, 0, read)
            }
            out.toByteArray()
        } ?: throw IOException("无法打开这个文件。")
        bytes.toString(Charsets.UTF_8)
    }

/** Writes a backup to the document the user picked with the system file picker, truncating existing content. */
internal suspend fun writeBackupDocument(resolver: ContentResolver, uri: Uri, text: String) {
    withContext(Dispatchers.IO) {
        val stream = try {
            resolver.openOutputStream(uri, "wt")
        } catch (_: IllegalArgumentException) {
            resolver.openOutputStream(uri)
        } catch (_: UnsupportedOperationException) {
            resolver.openOutputStream(uri)
        } ?: throw IOException("无法写入这个文件。")
        stream.use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
        }
    }
}
