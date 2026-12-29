package com.drift.todo.ui.field

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drift.todo.domain.Category
import com.drift.todo.domain.LandingPoint
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TimeRules
import com.drift.todo.ui.theme.DriftColors
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.PriorityQueue
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val DayLabel = DateTimeFormatter.ofPattern("MM.dd E", Locale.SIMPLIFIED_CHINESE)
private val TimeLabel = DateTimeFormatter.ofPattern("HH:mm", Locale.SIMPLIFIED_CHINESE)
private val DateLabel = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.SIMPLIFIED_CHINESE)
private const val UncategorizedKey = "lane:none"
private val TaskWidth = 192.dp

private data class TimedTask(val task: TaskItem, val day: Double)
private data class FieldLane(
    val key: String,
    val categoryId: String?,
    val name: String,
    val color: Color,
    val count: Int,
    val tracks: List<List<TimedTask>>,
)
private data class TrackEnd(val index: Int, val until: Double)
private data class DropZone(val categoryId: String?, val name: String, val bounds: Rect)
private data class FieldDrag(val task: TaskItem, val pointer: Offset)

/**
 * A date viewport, not a giant horizontally measured layout. Off-screen dates are virtual;
 * collision tracks and the unscheduled shelf are lazy, so no task is dropped or capped.
 * No perpetual animations or motion loop is used. All callbacks are persistence-agnostic.
 */
@Composable
fun DriftTaskField(
    tasks: List<TaskItem>,
    categories: List<Category>,
    onTaskClick: (String) -> Unit,
    onCreateAt: (Long?, String?) -> Unit,
    onMoveTask: (String, LandingPoint?, String?) -> Unit,
    onCompleteTask: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zone = remember { ZoneId.systemDefault() }
    val today = LocalDate.now(zone)
    val todayDay = today.toEpochDay().toDouble()
    val density = LocalDensity.current
    var wideView by rememberSaveable { mutableStateOf(false) }
    val dayWidth = if (wideView) 176.dp else 248.dp
    val dayWidthPx = with(density) { dayWidth.toPx() }
    val gutterPx = with(density) { 24.dp.toPx() }
    val shelfHeight = (88f * density.fontScale.coerceAtLeast(1f)).dp
    var viewStart by rememberSaveable { mutableDoubleStateOf(todayDay - 0.12) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var fieldSize by remember { mutableStateOf(IntSize.Zero) }
    var laneViewport by remember { mutableStateOf(Rect.Zero) }
    var shelfBounds by remember { mutableStateOf(Rect.Zero) }
    var completionBounds by remember { mutableStateOf(Rect.Zero) }
    var drag by remember { mutableStateOf<FieldDrag?>(null) }
    var feedback by remember { mutableStateOf("") }
    val dropZones = remember { mutableStateMapOf<String, DropZone>() }
    val lanes = remember(tasks, categories, zone, dayWidth) {
        makeLanes(tasks, categories, zone, (TaskWidth.value + 20f) / dayWidth.value)
    }
    val unscheduled = remember(tasks, zone) { tasks.filter { TimeRules.localDateOf(it, zone) == null } }
    val dates = remember(tasks, zone) {
        tasks.mapNotNull { TimeRules.localDateOf(it, zone)?.toEpochDay() }.distinct().sorted()
    }
    val earliest = min(todayDay, dates.firstOrNull()?.toDouble() ?: todayDay) - 36_500.0
    val latest = max(todayDay, dates.lastOrNull()?.toDouble() ?: todayDay) + 36_500.0
    val visibleDays = max(1.0, (fieldSize.width - gutterPx) / dayWidthPx.toDouble())
    val pan: (Double) -> Unit = { delta -> viewStart = (viewStart + delta).coerceIn(earliest, latest) }
    val dateAtX: (Float) -> LocalDate = { x ->
        LocalDate.ofEpochDay(floor(viewStart + (x.coerceAtLeast(gutterPx) - gutterPx) / dayWidthPx).toLong())
    }
    val createAtX: (Float, String?) -> Unit = { x, category ->
        onCreateAt(dateAtX(x).atTime(9, 0).atZone(zone).toInstant().toEpochMilli(), category)
    }
    val goToPage: (Boolean) -> Unit = { forward ->
        val next = if (forward) {
            dates.firstOrNull { it >= ceil(viewStart + visibleDays).toLong() }?.toDouble()
                ?: (viewStart + visibleDays)
        } else {
            dates.lastOrNull { it < floor(viewStart).toLong() }?.toDouble()
                ?: (viewStart - visibleDays)
        }
        viewStart = next.coerceIn(earliest, latest)
    }
    val activeDrag = drag
    val overCompletion = activeDrag != null && !activeDrag.task.isCompleted &&
        completionBounds.contains(activeDrag.pointer)
    val overShelf = activeDrag != null && shelfBounds.contains(activeDrag.pointer)
    val overLane = activeDrag?.let { moving ->
        if (laneViewport.contains(moving.pointer)) {
            dropZones.values.firstOrNull { it.bounds.contains(moving.pointer) }
        } else null
    }
    val endDrag: () -> Unit = {
        val moving = drag
        if (moving != null) {
            when {
                !moving.task.isCompleted && completionBounds.contains(moving.pointer) -> {
                    onCompleteTask(moving.task.id)
                    feedback = "已完成：${moving.task.title}"
                }
                shelfBounds.contains(moving.pointer) -> {
                    onMoveTask(moving.task.id, null, moving.task.categoryId)
                    feedback = "已移至待安排，保留原分类"
                }
                laneViewport.contains(moving.pointer) -> {
                    val target = dropZones.values.firstOrNull { it.bounds.contains(moving.pointer) }
                    if (target != null) {
                        val date = dateAtX(moving.pointer.x)
                        val landing = if (moving.task.isAllDay) {
                            LandingPoint(dueAt = null, dueDay = date.toEpochDay(), isAllDay = true)
                        } else {
                            val clock = moving.task.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
                                ?: LocalTime.of(9, 0)
                            LandingPoint(
                                dueAt = date.atTime(clock).atZone(zone).toInstant().toEpochMilli(),
                                dueDay = date.toEpochDay(),
                                isAllDay = false,
                            )
                        }
                        onMoveTask(moving.task.id, landing, target.categoryId)
                        feedback = "已移动至 ${dateAtX(moving.pointer.x).format(DayLabel)} · ${target.name}"
                    } else feedback = "未命中泳道，移动已取消"
                }
                else -> feedback = "移动已取消，任务未改变"
            }
        }
        drag = null
        completionBounds = Rect.Zero
    }
    val beginDrag: (TaskItem, Offset) -> Unit = { task, pointer ->
        feedback = ""
        completionBounds = Rect.Zero
        drag = FieldDrag(task, pointer)
    }
    val moveDrag: (Offset) -> Unit = { delta -> drag = drag?.let { it.copy(pointer = it.pointer + delta) } }
    val cancelDrag: () -> Unit = {
        drag = null
        completionBounds = Rect.Zero
        feedback = "移动已取消，任务未改变"
    }

    Box(
        modifier = modifier.fillMaxSize().background(DriftColors.Background).clipToBounds()
            .onSizeChanged { fieldSize = it }
            .onGloballyPositioned { rootOrigin = it.positionInRoot() },
    ) {
        StarDust(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("时间原野", color = DriftColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Medium)
                    Text(
                        LocalDate.ofEpochDay(ceil(viewStart).toLong()).format(DateLabel),
                        color = DriftColors.Muted, fontSize = 12.sp,
                    )
                }
                FieldButton("视距", if (wideView) "切换到近景日期刻度" else "切换到远景日期刻度") { wideView = !wideView }
                FieldButton("今天", "回到今天", highlighted = true) { viewStart = todayDay - 0.12 }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FieldButton("‹", "查看较早日期，跳过没有任务的日期") { goToPage(false) }
                Text(
                    "左右滑动日期 · 长按任务移动",
                    color = DriftColors.Muted, fontSize = 12.sp, modifier = Modifier.weight(1f),
                )
                FieldButton("›", "查看较晚日期，跳过没有任务的日期") { goToPage(true) }
            }
            DateRuler(viewStart, dayWidth, today, pan)
            Column(
                Modifier.fillMaxWidth().background(DriftColors.Surface.copy(alpha = 0.56f))
                    .onGloballyPositioned { shelfBounds = it.boundsInRoot().relativeTo(rootOrigin) }
                    .border(1.dp, if (overShelf) DriftColors.Lime else Color.Transparent),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("待安排", color = DriftColors.Text, fontSize = 14.sp)
                    Text("  ${unscheduled.size}", color = DriftColors.Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    FieldButton("＋", "新建无日期任务") { onCreateAt(null, null) }
                }
                if (unscheduled.isEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 20.dp)
                            .fieldClick("新建无日期任务") { onCreateAt(null, null) },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text("还没有待安排事项 · 点击留下一颗灵感", color = DriftColors.Muted, fontSize = 12.sp)
                    }
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxWidth().height(shelfHeight),
                    ) {
                        items(unscheduled, key = { it.id }) { task ->
                            TaskNode(
                                task = task,
                                color = laneColorFor(task, lanes),
                                metadata = "无日期 · ${laneNameFor(task, lanes)}",
                                rootOrigin = rootOrigin,
                                isDragging = activeDrag?.task?.id == task.id,
                                onClick = onTaskClick,
                                onComplete = onCompleteTask,
                                onDragStart = beginDrag,
                                onDrag = moveDrag,
                                onDragEnd = endDrag,
                                onDragCancel = cancelDrag,
                            )
                        }
                    }
                }
            }
            LazyColumn(
                contentPadding = PaddingValues(bottom = 64.dp),
                modifier = Modifier.fillMaxWidth().weight(1f)
                    .onGloballyPositioned { laneViewport = it.boundsInRoot().relativeTo(rootOrigin) },
            ) {
                lanes.forEach { lane ->
                    item(key = "heading:${lane.key}") {
                        LaneDropRegion("heading:${lane.key}", lane, rootOrigin, dropZones) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(5.dp, 20.dp).background(lane.color, RoundedCornerShape(3.dp)))
                                Spacer(Modifier.width(10.dp))
                                Text(lane.name, color = lane.color, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                Text("  ${lane.count}", color = DriftColors.Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                FieldButton("＋", "在${lane.name}分类新建任务") {
                                    onCreateAt(LocalDate.ofEpochDay(ceil(viewStart).toLong()).atTime(9, 0).atZone(zone).toInstant().toEpochMilli(), lane.categoryId)
                                }
                            }
                        }
                    }
                    items(lane.tracks.size, key = { index -> "track:${lane.key}:$index" }) { index ->
                        LaneDropRegion("track:${lane.key}:$index", lane, rootOrigin, dropZones) {
                            TrackRow(
                                lane = lane,
                                track = lane.tracks[index],
                                viewStart = viewStart,
                                dayWidth = dayWidth,
                                today = today,
                                viewportWidth = fieldSize.width,
                                rootOrigin = rootOrigin,
                                draggingId = activeDrag?.task?.id,
                                highlighted = overLane?.categoryId == lane.categoryId && overLane != null,
                                onPan = pan,
                                onBlankClick = { x -> createAtX(x, lane.categoryId) },
                                onClick = onTaskClick,
                                onComplete = onCompleteTask,
                                onDragStart = beginDrag,
                                onDrag = moveDrag,
                                onDragEnd = endDrag,
                                onDragCancel = cancelDrag,
                                zone = zone,
                            )
                        }
                    }
                }
            }
        }
        if (activeDrag != null) {
            val completeEnabled = !activeDrag.task.isCompleted
            Box(
                Modifier.align(Alignment.TopCenter).padding(horizontal = 16.dp, vertical = 4.dp)
                    .fillMaxWidth().height(60.dp)
                    .background(if (overCompletion) DriftColors.Lime else DriftColors.Surface, RoundedCornerShape(14.dp))
                    .border(1.dp, DriftColors.Lime, RoundedCornerShape(14.dp))
                    .onGloballyPositioned { completionBounds = it.boundsInRoot().relativeTo(rootOrigin) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (!completeEnabled) "已完成的任务仍可移动" else if (overCompletion) "松手，完成这件事 ✓" else "明确完成区 · 拖到这里再松手",
                    color = if (overCompletion) DriftColors.Background else DriftColors.Lime,
                    fontSize = 14.sp, fontWeight = FontWeight.Medium,
                )
            }
            val ghostWidth = with(density) { 216.dp.toPx() }
            val ghostHeight = with(density) { 76.dp.toPx() }
            Box(
                Modifier.offset {
                    IntOffset(
                        (activeDrag.pointer.x + 12.dp.toPx()).coerceIn(0f, max(0f, fieldSize.width - ghostWidth)).roundToInt(),
                        (activeDrag.pointer.y - ghostHeight).coerceIn(0f, max(0f, fieldSize.height - ghostHeight)).roundToInt(),
                    )
                }.width(216.dp).background(DriftColors.Surface, RoundedCornerShape(12.dp))
                    .border(1.dp, DriftColors.Lime, RoundedCornerShape(12.dp)).padding(12.dp),
            ) {
                Text(activeDrag.task.title.ifBlank { "未命名任务" }, color = DriftColors.Text, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val preview = when {
                overCompletion -> "松手完成 · 其他位置不会触发完成"
                overShelf -> "松手移入待安排 · 移除日期，保留分类"
                overLane != null -> "松手安排：${dateAtX(activeDrag.pointer.x).format(DayLabel)} · ${overLane.name}"
                else -> "拖到分类泳道调整日期，或移入待安排；外部松手取消"
            }
            FieldNotice(preview)
        } else if (feedback.isNotBlank()) {
            FieldNotice(feedback)
        }
    }
}

@Composable
private fun StarDust(modifier: Modifier) {
    Canvas(modifier) {
        drawRect(Brush.verticalGradient(listOf(DriftColors.Background, Color(0xFF0C1730), DriftColors.Background)))
        val gap = 26.dp.toPx()
        for (row in 0..ceil(size.height / gap).toInt()) {
            for (column in 0..ceil(size.width / gap).toInt()) {
                val code = (row * 37 + column * 19) % 11
                if (code < 7) {
                    drawCircle(
                        DriftColors.Muted.copy(alpha = if (code == 0) 0.28f else 0.12f),
                        radius = if (code == 0) 0.9.dp.toPx() else 0.55.dp.toPx(),
                        center = Offset(column * gap + (row % 3) * 4.dp.toPx(), row * gap + (column % 3) * 3.dp.toPx()),
                    )
                }
            }
        }
    }
}

@Composable
private fun DateRuler(viewStart: Double, dayWidth: Dp, today: LocalDate, onPan: (Double) -> Unit) {
    val density = LocalDensity.current
    val widthPx = with(density) { dayWidth.toPx() }
    var measuredWidth by remember { mutableIntStateOf(0) }
    val first = floor(viewStart).toLong()
    val count = ceil(measuredWidth / widthPx).toInt() + 2
    Box(
        Modifier.fillMaxWidth().height(52.dp).clipToBounds().onSizeChanged { measuredWidth = it.width }
            .datePan(widthPx, onPan)
            .semantics { contentDescription = "横向日期刻度。左右日期按钮也可翻页，任务详情可以精确修改日期。" },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val gutter = 24.dp.toPx()
            drawLine(DriftColors.Line, Offset(0f, size.height - 1.dp.toPx()), Offset(size.width, size.height - 1.dp.toPx()), 1.dp.toPx())
            repeat(count) { step ->
                val x = gutter + ((first + step - viewStart) * widthPx).toFloat()
                drawLine(DriftColors.Muted, Offset(x, size.height - 9.dp.toPx()), Offset(x, size.height), 1.dp.toPx())
                for (tick in 1..3) {
                    val tx = x + tick * widthPx / 4f
                    drawLine(DriftColors.Line, Offset(tx, size.height - 5.dp.toPx()), Offset(tx, size.height), 1.dp.toPx())
                }
            }
            val nowX = gutter + ((today.toEpochDay() + 0.5 - viewStart) * widthPx).toFloat()
            drawLine(DriftColors.Lime.copy(alpha = 0.16f), Offset(nowX, 0f), Offset(nowX, size.height), 8.dp.toPx())
            drawLine(DriftColors.Lime, Offset(nowX, 0f), Offset(nowX, size.height), 1.dp.toPx())
        }
        repeat(count) { step ->
            val date = LocalDate.ofEpochDay(first + step)
            Text(
                text = (if (date == today) "今日 · " else "") + date.format(DayLabel),
                color = if (date == today) DriftColors.Lime else DriftColors.Text,
                fontSize = 13.sp, maxLines = 1,
                modifier = Modifier.offset { IntOffset((24.dp.toPx() + ((first + step - viewStart) * widthPx).toFloat()).roundToInt(), 8.dp.roundToPx()) }
                    .width(dayWidth - 8.dp),
            )
        }
    }
}

@Composable
private fun LaneDropRegion(
    key: String,
    lane: FieldLane,
    rootOrigin: Offset,
    zones: MutableMap<String, DropZone>,
    content: @Composable BoxScope.() -> Unit,
) {
    DisposableEffect(key) { onDispose { zones.remove(key) } }
    Box(
        Modifier.fillMaxWidth().onGloballyPositioned {
            zones[key] = DropZone(lane.categoryId, lane.name, it.boundsInRoot().relativeTo(rootOrigin))
        },
        content = content,
    )
}

@Composable
private fun TrackRow(
    lane: FieldLane,
    track: List<TimedTask>,
    viewStart: Double,
    dayWidth: Dp,
    today: LocalDate,
    viewportWidth: Int,
    rootOrigin: Offset,
    draggingId: String?,
    highlighted: Boolean,
    onPan: (Double) -> Unit,
    onBlankClick: (Float) -> Unit,
    onClick: (String) -> Unit,
    onComplete: (String) -> Unit,
    onDragStart: (TaskItem, Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    zone: ZoneId,
) {
    val density = LocalDensity.current
    val dayPx = with(density) { dayWidth.toPx() }
    val nodePx = with(density) { TaskWidth.toPx() }
    val gutter = with(density) { 24.dp.toPx() }
    val rowHeight = (88f * density.fontScale.coerceAtLeast(1f)).dp
    val visible = track.filter { ((it.day - viewStart) * dayPx + gutter).toFloat() in -nodePx..viewportWidth.toFloat() }
    val currentBlankClick by rememberUpdatedState(onBlankClick)
    Box(
        Modifier.fillMaxWidth().height(rowHeight).clipToBounds().datePan(dayPx, onPan)
            .background(if (highlighted) lane.color.copy(alpha = 0.06f) else Color.Transparent),
    ) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(lane.key) { detectTapGestures { currentBlankClick(it.x) } }
                .semantics {
                    role = Role.Button
                    contentDescription = "${lane.name}日期轨道的空白处"
                    onClick("在可见日期为${lane.name}新建任务") {
                        currentBlankClick(gutter + ((ceil(viewStart) - viewStart) * dayPx).toFloat() + 1f)
                        true
                    }
                },
        ) {
            val mid = 31.dp.toPx()
            val first = floor(viewStart).toLong()
            repeat(ceil(size.width / dayPx).toInt() + 2) { step ->
                val x = gutter + ((first + step - viewStart) * dayPx).toFloat()
                drawLine(DriftColors.Line.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, size.height), 0.7.dp.toPx())
            }
            val todayX = gutter + ((today.toEpochDay() + 0.5 - viewStart) * dayPx).toFloat()
            drawLine(DriftColors.Lime.copy(alpha = 0.1f), Offset(todayX, 0f), Offset(todayX, size.height), 7.dp.toPx())
            drawLine(DriftColors.Lime.copy(alpha = 0.7f), Offset(todayX, 0f), Offset(todayX, size.height), 1.dp.toPx())
            drawLine(lane.color.copy(alpha = 0.14f), Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
            // Only the current viewport is drawn; no unbounded Canvas/layout dimensions.
            val path = Path().apply {
                moveTo(0f, mid)
                cubicTo(size.width * 0.3f, mid - 15.dp.toPx(), size.width * 0.65f, mid + 15.dp.toPx(), size.width, mid)
            }
            drawPath(path, lane.color.copy(alpha = 0.07f), style = Stroke(6.dp.toPx()))
            drawPath(path, lane.color.copy(alpha = 0.32f), style = Stroke(1.dp.toPx()))
            for (particle in 0..4) {
                val x = ((particle * 83.dp.toPx() + lane.key.hashCode().and(63) - (viewStart % 1) * dayPx).toFloat() % max(1f, size.width) + size.width) % max(1f, size.width)
                drawCircle(lane.color.copy(alpha = 0.07f), 7.dp.toPx(), Offset(x, mid))
                drawCircle(lane.color.copy(alpha = 0.65f), 1.6.dp.toPx(), Offset(x, mid))
            }
        }
        visible.forEach { timed ->
            val task = timed.task
            val date = TimeRules.localDateOf(task, zone) ?: return@forEach
            val now = System.currentTimeMillis()
            val overdue = TimeRules.isOverdue(task, now, zone)
            val note = TimeRules.landingNote(task, now, zone)
            val clock = task.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).format(TimeLabel) } ?: "整天"
            TaskNode(
                task = task,
                color = lane.color,
                metadata = clock +
                    (note?.let { " · $it" } ?: "") +
                    (if (task.priority == Priority.HIGH) " · 优先" else "") + (if (task.isCompleted) " · 已完成" else ""),
                accessibilityMetadata = date.format(DayLabel) + " " + clock + (note?.let { "，$it" } ?: "") + "，${lane.name}",
                overdue = overdue,
                rootOrigin = rootOrigin,
                isDragging = draggingId == task.id,
                onClick = onClick,
                onComplete = onComplete,
                onDragStart = onDragStart,
                onDrag = onDrag,
                onDragEnd = onDragEnd,
                onDragCancel = onDragCancel,
                modifier = Modifier.offset { IntOffset((gutter + (timed.day - viewStart) * dayPx).roundToInt(), 0) },
            )
        }
        if (track.isEmpty()) {
            Text(
                "点击空白，为${lane.name}安排一件事",
                color = DriftColors.Muted, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp, bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun TaskNode(
    task: TaskItem,
    color: Color,
    metadata: String,
    rootOrigin: Offset,
    isDragging: Boolean,
    onClick: (String) -> Unit,
    onComplete: (String) -> Unit,
    onDragStart: (TaskItem, Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    overdue: Boolean = false,
    accessibilityMetadata: String = metadata,
    modifier: Modifier = Modifier,
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val currentTask by rememberUpdatedState(task)
    val start by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val cancel by rememberUpdatedState(onDragCancel)
    val title = task.title.ifBlank { "未命名任务" }
    val nodeHeight = (84f * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp
    Box(
        modifier.width(TaskWidth).height(nodeHeight).alpha(if (isDragging) 0.6f else 1f)
            .onGloballyPositioned { origin = it.positionInRoot() - rootOrigin }
            .semantics(mergeDescendants = true) {
                contentDescription = "$title，$accessibilityMetadata，${if (task.isCompleted) "已完成" else "未完成"}，" +
                    "${when (task.priority) { Priority.HIGH -> "高优先级"; Priority.LOW -> "低优先级"; Priority.NORMAL -> "普通优先级" }}。点击进入详情修改日期、分类或完成状态。长按可拖动。"
                customActions = buildList {
                    add(CustomAccessibilityAction("修改日期或分类") { onClick(task.id); true })
                    if (!task.isCompleted) add(CustomAccessibilityAction("完成任务") { onComplete(task.id); true })
                }
            }
            .fieldClick("打开任务详情") { onClick(task.id) }
            .pointerInput(task.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { start(currentTask, origin + it) },
                    onDrag = { change, delta -> change.consume(); move(delta) },
                    onDragEnd = { end() },
                    onDragCancel = { cancel() },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                Brush.horizontalGradient(listOf(DriftColors.Background.copy(alpha = 0.93f), DriftColors.Background.copy(alpha = 0.7f), Color.Transparent)),
                topLeft = Offset(18.dp.toPx(), 7.dp.toPx()),
                size = Size(size.width - 18.dp.toPx(), size.height - 9.dp.toPx()),
            )
            val center = Offset(8.dp.toPx(), 31.dp.toPx())
            val dotColor = if (overdue && !task.isCompleted) DriftColors.Alert else color
            drawCircle(dotColor.copy(alpha = 0.09f), 13.dp.toPx(), center)
            drawCircle(dotColor.copy(alpha = 0.18f), 8.dp.toPx(), center)
            if (task.isCompleted) {
                drawCircle(color, 5.dp.toPx(), center, style = Stroke(1.5.dp.toPx()))
                drawPath(Path().apply {
                    moveTo(center.x - 3.dp.toPx(), center.y)
                    lineTo(center.x - 0.5.dp.toPx(), center.y + 2.dp.toPx())
                    lineTo(center.x + 4.dp.toPx(), center.y - 3.dp.toPx())
                }, DriftColors.Text, style = Stroke(1.5.dp.toPx()))
            } else {
                drawCircle(dotColor, 4.5.dp.toPx(), center)
                if (overdue) {
                    drawCircle(DriftColors.Alert, 8.dp.toPx(), center, style = Stroke(1.5.dp.toPx()))
                } else if (task.priority == Priority.HIGH) {
                    drawCircle(DriftColors.Focus.copy(alpha = 0.85f), 8.dp.toPx(), center, style = Stroke(1.dp.toPx()))
                }
            }
        }
        Column(Modifier.padding(start = 25.dp, top = 10.dp, end = 6.dp)) {
            Text(
                title, color = if (task.isCompleted) DriftColors.CompletedText else DriftColors.Text,
                fontSize = 16.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
            )
            Text(
                metadata,
                color = if (overdue && !task.isCompleted) DriftColors.Alert else DriftColors.Muted,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Await horizontal slop only away from the two system-back edges. Vertical motion stays with LazyColumn. */
@Composable
private fun Modifier.datePan(dayWidthPx: Float, onPan: (Double) -> Unit): Modifier {
    val pan by rememberUpdatedState(onPan)
    val edge = with(LocalDensity.current) { 24.dp.toPx() }
    return pointerInput(dayWidthPx, edge) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.position.x < edge || down.position.x > size.width - edge) return@awaitEachGesture
            val accepted = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                change.consume()
                pan(-over / dayWidthPx.toDouble())
            }
            if (accepted != null) {
                horizontalDrag(accepted.id) { change ->
                    pan(-change.positionChange().x / dayWidthPx.toDouble())
                    change.consume()
                }
            }
        }
    }
}

@Composable
private fun Modifier.fieldClick(label: String, onClick: () -> Unit): Modifier = clickable(
    interactionSource = remember { MutableInteractionSource() }, indication = null,
    role = Role.Button, onClickLabel = label, onClick = onClick,
)

@Composable
private fun FieldButton(text: String, description: String, highlighted: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .semantics { contentDescription = description }
            .fieldClick(description, onClick)
            .padding(3.dp)
            .background(if (highlighted) DriftColors.Lime.copy(alpha = 0.12f) else Color.Transparent, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (highlighted) DriftColors.Lime else DriftColors.Text, fontSize = if (text == "‹" || text == "›") 27.sp else 13.sp)
    }
}

@Composable
private fun BoxScope.FieldNotice(text: String) {
    Box(
        Modifier.align(Alignment.BottomCenter).padding(10.dp).fillMaxWidth()
            .background(DriftColors.Surface, RoundedCornerShape(10.dp))
            .border(1.dp, DriftColors.Line, RoundedCornerShape(10.dp))
            .padding(12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(text, color = DriftColors.Info, fontSize = 12.sp, lineHeight = 18.sp)
    }
}

private fun Rect.relativeTo(origin: Offset): Rect = Rect(left - origin.x, top - origin.y, right - origin.x, bottom - origin.y)

private fun makeLanes(tasks: List<TaskItem>, categories: List<Category>, zone: ZoneId, separationDays: Float): List<FieldLane> {
    val ordered = categories.distinctBy { it.id }.sortedWith(compareBy<Category> { it.sortOrder }.thenBy { it.name })
    val validIds = ordered.map { it.id }.toSet()
    val grouped = tasks.filter { TimeRules.localDateOf(it, zone) != null }.groupBy { it.categoryId?.takeIf(validIds::contains) }
    return (ordered.map { it as Category? } + listOf(null)).map { category ->
        val timed = grouped[category?.id].orEmpty().map { task ->
            val date = TimeRules.localDateOf(task, zone)!!
            val fraction = task.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime().toNanoOfDay() / 86_400_000_000_000.0 }
                ?: 0.0
            TimedTask(task, date.toEpochDay() + fraction)
        }.sortedWith(compareBy<TimedTask> { it.day }.thenBy { it.task.id })
        val tracks = mutableListOf<MutableList<TimedTask>>()
        val ends = PriorityQueue(compareBy<TrackEnd> { it.until }.thenBy { it.index })
        timed.forEach { item ->
            val reuse = ends.peek()?.takeIf { it.until <= item.day }
            val index = if (reuse != null) { ends.poll(); reuse.index } else { tracks.add(mutableListOf()); tracks.lastIndex }
            tracks[index].add(item)
            ends.add(TrackEnd(index, item.day + separationDays))
        }
        val color = if (category == null) {
            DriftColors.Muted
        } else {
            DriftColors.guardCategoryColor(category.color)
        }
        FieldLane(
            key = category?.let { "lane:${it.id}" } ?: UncategorizedKey,
            categoryId = category?.id,
            name = category?.name?.ifBlank { "未命名分类" } ?: "未分类",
            color = color,
            count = timed.size,
            tracks = if (tracks.isEmpty()) listOf(emptyList()) else tracks,
        )
    }
}

private fun laneColorFor(task: TaskItem, lanes: List<FieldLane>): Color =
    (lanes.firstOrNull { it.categoryId == task.categoryId } ?: lanes.last()).color

private fun laneNameFor(task: TaskItem, lanes: List<FieldLane>): String =
    (lanes.firstOrNull { it.categoryId == task.categoryId } ?: lanes.last()).name
