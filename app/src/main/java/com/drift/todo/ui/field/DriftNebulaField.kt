package com.drift.todo.ui.field

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drift.todo.domain.Category
import com.drift.todo.domain.FogRules
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TimeRules
import com.drift.todo.domain.UncategorizedTerritory
import com.drift.todo.ui.semantics.DriftSemantics
import com.drift.todo.ui.theme.DriftPalette
import com.drift.todo.ui.theme.LocalDriftPalette
import java.time.ZoneId
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.android.awaitFrame

internal const val UncategorizedOrbKey = UncategorizedTerritory.KEY

internal object DriftMotionConfig {
    @Volatile
    var enabled: Boolean = true
}

private data class OrbSpec(
    val key: String,
    val name: String,
    val symbol: String,
    val color: Color,
    val count: Int,
    val highCount: Int,
    val fogCount: Int = 0,
)

/**
 * Style 03 "Mist & Glass" (幽蓝柔雾) two-level drifting nebula canvas:
 * - Level 1 ([selectedCategoryKey] == null): translucent mist-glass category orbs on quiet rings.
 * - Level 2 ([selectedCategoryKey] != null): floating task pills around a calm center focus ring.
 */
@Composable
fun DriftNebulaField(
    tasks: List<TaskItem>,
    categories: List<Category>,
    selectedCategoryKey: String?,
    searchQuery: String,
    onSelectCategory: (String) -> Unit,
    onTaskClick: (String) -> Unit,
    onToggleComplete: (String, Boolean) -> Unit,
    onSetPriority: (String, Priority) -> Unit,
    modifier: Modifier = Modifier,
    onSetFog: ((String, Boolean) -> Unit)? = null,
    animateMotion: Boolean = true,
) {
    val palette = LocalDriftPalette.current
    val density = LocalDensity.current
    val motionEnv = rememberMotionEnvironment()
    val effectiveAnimate = DriftMotion.shouldAnimate(
        globalEnabled = DriftMotionConfig.enabled,
        animateMotion = animateMotion,
        isStarted = motionEnv.isStarted,
        systemAnimatorScale = motionEnv.systemAnimatorScale,
        isPowerSaveMode = motionEnv.isPowerSaveMode,
    )

    var fieldSize by remember { mutableStateOf(IntSize.Zero) }
    var timeSec by remember { mutableFloatStateOf(0f) }
    var draggingTaskId by remember { mutableStateOf<String?>(null) }
    val customAnchors = remember { mutableStateMapOf<String, Offset>() }
    var panOffset by remember(selectedCategoryKey, searchQuery) { mutableStateOf(Offset.Zero) }

    val searching = searchQuery.isNotBlank() && selectedCategoryKey == null
    val visibleTasks = remember(tasks, selectedCategoryKey, searching) {
        when {
            searching -> tasks
            selectedCategoryKey == UncategorizedOrbKey -> tasks.filter { it.categoryId == null }
            selectedCategoryKey != null -> tasks.filter { it.categoryId == selectedCategoryKey }
            else -> emptyList()
        }
    }

    // Fog is lazy: its truth depends on the clock, so it is evaluated afresh, not remembered.
    val fogNow = System.currentTimeMillis()
    val orbs = if (selectedCategoryKey == null && !searching) {
        buildList {
            categories.forEach { cat ->
                val catTasks = tasks.filter { it.categoryId == cat.id }
                add(
                    OrbSpec(
                        key = cat.id,
                        name = cat.name,
                        symbol = cat.symbol,
                        color = palette.guardCategoryColor(cat.color),
                        count = catTasks.count { !FogRules.isFoggy(it, fogNow) },
                        highCount = catTasks.count {
                            it.priority == Priority.HIGH && !it.isCompleted && !FogRules.isFoggy(it, fogNow)
                        },
                        fogCount = catTasks.count { FogRules.isFoggy(it, fogNow) },
                    ),
                )
            }
            val uncategorized = tasks.filter { it.categoryId == null }
            add(
                OrbSpec(
                    key = UncategorizedOrbKey,
                    name = UncategorizedTerritory.NAME,
                    symbol = UncategorizedTerritory.SYMBOL,
                    color = palette.info,
                    count = uncategorized.count { !FogRules.isFoggy(it, fogNow) },
                    highCount = uncategorized.count {
                        it.priority == Priority.HIGH && !it.isCompleted && !FogRules.isFoggy(it, fogNow)
                    },
                    fogCount = uncategorized.count { FogRules.isFoggy(it, fogNow) },
                ),
            )
        }
    } else {
        emptyList()
    }

    val hasAnimatingContent = (selectedCategoryKey == null && !searching && orbs.isNotEmpty()) ||
        ((selectedCategoryKey != null || searching) && visibleTasks.isNotEmpty())

    LaunchedEffect(effectiveAnimate, hasAnimatingContent) {
        if (!effectiveAnimate || !hasAnimatingContent) return@LaunchedEffect
        var startNanos = -1L
        val baseTime = timeSec
        while (true) {
            val frameNanos = awaitFrame()
            if (startNanos < 0L) startNanos = frameNanos
            timeSec = baseTime + (frameNanos - startNanos) / 1_000_000_000f
        }
    }

    val center = Offset(fieldSize.width / 2f, fieldSize.height / 2f)
    val focusRadiusPx = with(density) {
        val maxFit = (min(fieldSize.width, fieldSize.height) * 0.25f).coerceAtLeast(1f)
        if (fieldSize.width > 0 && fieldSize.height > 0) min(92.dp.toPx(), maxFit) else 92.dp.toPx()
    }

    val allHighTasks = visibleTasks.filter { it.priority == Priority.HIGH && !it.isCompleted && !FogRules.isFoggy(it, fogNow) }
    val maxFocusFit = with(density) {
        (((focusRadiusPx * 1.7f - 66.dp.toPx()) / 68.dp.toPx()).toInt() + 1).coerceIn(1, 3)
    }
    val focusHighTasks = if (selectedCategoryKey != null) allHighTasks.take(maxFocusFit) else emptyList()
    val focusHighIds = remember(focusHighTasks) { focusHighTasks.mapTo(HashSet()) { it.id } }
    val outerTasks = if (selectedCategoryKey != null) {
        val overflowHigh = allHighTasks.drop(maxFocusFit)
        val nonHigh = visibleTasks.filterNot { it.priority == Priority.HIGH && !it.isCompleted && !FogRules.isFoggy(it, fogNow) }
        overflowHigh + nonHigh
    } else {
        visibleTasks
    }

    val pillBoxWidthPx = with(density) { 188.dp.toPx() }
    val pillBoxHeightPx = with(density) { 74.dp.toPx() }
    val pillGapPx = with(density) { 12.dp.toPx() }
    val outerInnerRxPx = with(density) {
        if (selectedCategoryKey != null) focusRadiusPx + 108.dp.toPx() else 120.dp.toPx()
    }
    val outerInnerRyPx = with(density) {
        if (selectedCategoryKey != null) focusRadiusPx + 50.dp.toPx() else 92.dp.toPx()
    }
    val reservedHalfWidthPx = with(density) { if (focusHighTasks.isNotEmpty()) 93.dp.toPx() else 0f }
    val reservedHalfHeightPx = with(density) {
        if (focusHighTasks.isNotEmpty()) ((focusHighTasks.size - 1) * 68.dp.toPx()) / 2f + 33.dp.toPx() else 0f
    }
    val outerLayout = remember(
        outerTasks.size, outerInnerRxPx, outerInnerRyPx, pillBoxWidthPx, pillBoxHeightPx, pillGapPx,
        reservedHalfWidthPx, reservedHalfHeightPx,
    ) {
        NebulaRingLayout.packNonOverlappingRings(
            count = outerTasks.size,
            innerRadiusX = outerInnerRxPx,
            innerRadiusY = outerInnerRyPx,
            pillWidth = pillBoxWidthPx,
            pillHeight = pillBoxHeightPx,
            gapX = pillGapPx,
            gapY = pillGapPx,
            reservedHalfWidth = reservedHalfWidthPx,
            reservedHalfHeight = reservedHalfHeightPx,
        )
    }

    val (maxPanX, maxPanY) = remember(outerLayout.maxExtentX, outerLayout.maxExtentY, fieldSize, density, outerTasks.isEmpty()) {
        if (fieldSize.width <= 0 || fieldSize.height <= 0 || outerTasks.isEmpty()) {
            0f to 0f
        } else {
            with(density) {
                NebulaRingLayout.panLimits(
                    maxExtentX = outerLayout.maxExtentX,
                    maxExtentY = outerLayout.maxExtentY,
                    viewportWidth = fieldSize.width.toFloat(),
                    viewportHeight = fieldSize.height.toFloat(),
                    bubbleHalfWidth = 96.dp.toPx(),
                    bubbleHalfHeight = 40.dp.toPx(),
                    padding = 16.dp.toPx(),
                )
            }
        }
    }

    LaunchedEffect(selectedCategoryKey, searchQuery, maxPanX, maxPanY) {
        panOffset = Offset(
            panOffset.x.coerceIn(-maxPanX, maxPanX),
            panOffset.y.coerceIn(-maxPanY, maxPanY),
        )
    }

    val visualCenter = center + panOffset

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { fieldSize = it }
            .then(
                if ((selectedCategoryKey != null || searching) && (maxPanX > 0f || maxPanY > 0f)) {
                    Modifier.pointerInput(selectedCategoryKey, searchQuery, maxPanX, maxPanY) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            panOffset = Offset(
                                (panOffset.x + dragAmount.x).coerceIn(-maxPanX, maxPanX),
                                (panOffset.y + dragAmount.y).coerceIn(-maxPanY, maxPanY),
                            )
                        }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        MistBackdrop(
            palette = palette,
            isLevel2 = selectedCategoryKey != null,
            isSearching = searching,
            center = visualCenter,
            focusRadiusPx = focusRadiusPx,
            outerRings = outerLayout.rings,
            modifier = Modifier.fillMaxSize().clearAndSetSemantics { },
        )

        if (fieldSize.width > 0 && fieldSize.height > 0) {
            when {
                selectedCategoryKey == null && !searching -> {
                    CategoryOrbLayer(
                        palette = palette,
                        orbs = orbs,
                        fieldSize = fieldSize,
                        timeProvider = { timeSec },
                        onSelectCategory = onSelectCategory,
                    )
                }
                visibleTasks.isEmpty() -> {
                    val emptyTitle = if (searching) "没有找到匹配的事项" else "这里此刻很轻"
                    val emptyHint = if (searching) "换个关键词试试" else "点右下角放一颗新事项进来"
                    Column(
                        Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(emptyTitle, color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text(emptyHint, color = palette.muted, fontSize = 13.sp)
                    }
                }
                else -> {
                    TaskBubbleLayer(
                        palette = palette,
                        tasks = visibleTasks,
                        focusHighTasks = focusHighTasks,
                        focusHighIds = focusHighIds,
                        outerTasks = outerTasks,
                        outerLayout = outerLayout,
                        categories = categories,
                        fieldSize = fieldSize,
                        center = visualCenter,
                        focusRadiusPx = focusRadiusPx,
                        timeProvider = { timeSec },
                        allowFocusDrag = selectedCategoryKey != null,
                        draggingTaskId = draggingTaskId,
                        customAnchors = customAnchors,
                        onPanTowardCenter = { delta ->
                            if (maxPanX > 0f || maxPanY > 0f) {
                                panOffset = Offset(
                                    (panOffset.x + delta.x).coerceIn(-maxPanX, maxPanX),
                                    (panOffset.y + delta.y).coerceIn(-maxPanY, maxPanY),
                                )
                            }
                        },
                        onDragStart = { draggingTaskId = it },
                        onDragEnd = { id, pos, startedInFocus ->
                            draggingTaskId = null
                            val dragged = visibleTasks.firstOrNull { it.id == id }
                            if (selectedCategoryKey != null && dragged != null && !dragged.isCompleted &&
                                !FogRules.isFoggy(dragged, fogNow)
                            ) {
                                val inFocus = hypot(pos.x - visualCenter.x, pos.y - visualCenter.y) <= focusRadiusPx
                                when {
                                    inFocus -> onSetPriority(id, Priority.HIGH)
                                    startedInFocus && dragged.priority == Priority.HIGH -> onSetPriority(id, Priority.NORMAL)
                                }
                            }
                        },
                        onDragCancel = { draggingTaskId = null },
                        onTaskClick = onTaskClick,
                        onToggleComplete = onToggleComplete,
                        onSetPriority = onSetPriority,
                        onSetFog = onSetFog,
                        now = fogNow,
                    )
                }
            }
        }
    }
}

@Composable
private fun MistBackdrop(
    palette: DriftPalette,
    isLevel2: Boolean,
    isSearching: Boolean,
    center: Offset,
    focusRadiusPx: Float,
    outerRings: List<NebulaRingLayout.RingSpec>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height

        if (isLevel2 || isSearching) {
            if (isLevel2) {
                drawCircle(
                    Brush.radialGradient(
                        listOf(palette.focus.copy(alpha = if (palette.isDark) 0.13f else 0.10f), Color.Transparent),
                        center,
                        focusRadiusPx,
                    ),
                    radius = focusRadiusPx,
                    center = center,
                )
                drawCircle(
                    palette.focusRing,
                    radius = focusRadiusPx,
                    center = center,
                    style = Stroke(1.dp.toPx()),
                )
            }
            if (outerRings.isEmpty()) {
                drawCircle(
                    palette.orbitLine,
                    radius = min(w, h) * 0.42f,
                    center = center,
                    style = Stroke(1.dp.toPx()),
                )
            } else {
                outerRings.forEach { ring ->
                    drawOval(
                        color = palette.orbitLine,
                        topLeft = Offset(center.x - ring.radiusX, center.y - ring.radiusY),
                        size = Size(ring.radiusX * 2f, ring.radiusY * 2f),
                        style = Stroke(1.dp.toPx()),
                    )
                }
            }
        } else {
            val c = Offset(w / 2f, h / 2f)
            drawCircle(
                palette.orbitLine,
                radius = min(w, h) * 0.42f,
                center = c,
                style = Stroke(1.dp.toPx()),
            )
            drawCircle(
                palette.orbitLine,
                radius = min(w, h) * 0.25f,
                center = c,
                style = Stroke(1.dp.toPx()),
            )
        }
    }
}

@Composable
private fun CategoryOrbLayer(
    palette: DriftPalette,
    orbs: List<OrbSpec>,
    fieldSize: IntSize,
    timeProvider: () -> Float,
    onSelectCategory: (String) -> Unit,
) {
    val density = LocalDensity.current
    val w = fieldSize.width.toFloat()
    val h = fieldSize.height.toFloat()
    val maxAmpPx = with(density) { DriftMotion.MAX_DRIFT_AMPLITUDE_DP.dp.toPx() }
    val driftingIndices = remember(orbs.size) { DriftMotion.selectContinuousIndices(orbs.size) }

    val cols = remember(orbs.size, w, h) {
        when {
            orbs.size <= 1 -> 1
            w > h * 1.15f -> min(orbs.size, if (orbs.size <= 4) orbs.size else 4)
            orbs.size >= 7 -> 3
            else -> 2
        }
    }
    val rows = ((orbs.size + cols - 1) / cols).coerceAtLeast(1)
    val cellW = w / cols
    val cellH = h / rows
    val maxOrbPx = (min(cellW, cellH) * 0.78f).coerceAtLeast(with(density) { 74.dp.toPx() })

    orbs.forEachIndexed { index, orb ->
        val isEmpty = orb.count == 0 && orb.fogCount == 0
        val desiredOrbPx = with(density) { (102 + min(30, orb.count * 7)).dp.toPx() }
        val orbPx = min(desiredOrbPx, maxOrbPx)
        val orbDp = with(density) { orbPx.toDp() }
        val anchor = remember(index, orbs.size, cols, rows, w, h, orbPx) {
            val col = index % cols
            val row = index / cols
            val padX = orbPx * 0.56f
            val padY = orbPx * 0.56f
            val usableW = (w - padX * 2f).coerceAtLeast(1f)
            val usableH = (h - padY * 2f).coerceAtLeast(1f)
            val x = if (cols == 1) w / 2f else padX + usableW * (col + 0.5f) / cols
            val y = if (rows == 1) h / 2f else padY + usableH * (row + 0.5f) / rows
            val stagger = if (cols == 2 && rows > 1) {
                if (row % 2 == 1) orbPx * 0.12f else -orbPx * 0.12f
            } else {
                0f
            }
            Offset(
                (x + stagger).coerceIn(padX, (w - padX).coerceAtLeast(padX)),
                y.coerceIn(padY, (h - padY).coerceAtLeast(padY)),
            )
        }

        val ampPx = min(maxAmpPx, (min(cellW, cellH) - orbPx).coerceAtLeast(0f) * 0.25f)
        val isDrifting = index in driftingIndices

        Box(
            Modifier
                .offset { IntOffset((anchor.x - orbPx / 2f).roundToInt(), (anchor.y - orbPx / 2f).roundToInt()) }
                .then(
                    if (isDrifting) {
                        Modifier.graphicsLayer {
                            val (dx, dy) = DriftMotion.driftOffset(timeProvider(), index, ampPx, maxAmpPx)
                            translationX = dx
                            translationY = dy
                        }
                    } else {
                        Modifier
                    },
                )
                .size(orbDp)
                .then(
                    if (!palette.isDark) {
                        Modifier.shadow(
                            if (isEmpty) 6.dp else 12.dp,
                            CircleShape,
                            ambientColor = Color(0x221B3250),
                            spotColor = Color(0x1E1B3250),
                        )
                    } else {
                        Modifier
                    },
                )
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = if (isEmpty) {
                            listOf(palette.orbGlassTop.copy(alpha = palette.orbGlassTop.alpha * 0.78f), palette.orbGlassBottom)
                        } else {
                            listOf(palette.orbGlassTop, palette.orbGlassBottom)
                        },
                        start = Offset(0f, 0f),
                        end = Offset(orbPx, orbPx),
                    ),
                )
                .border(
                    width = 1.dp,
                    color = if (isEmpty) palette.orbEmptyBorder else palette.orbBorder,
                    shape = CircleShape,
                )
                .clickable(onClickLabel = DriftSemantics.openOrb(orb.name), role = Role.Button) { onSelectCategory(orb.key) }
                .semantics {
                    contentDescription = DriftSemantics.orb(
                        orb.symbol, orb.name, orb.count, orb.highCount, orb.fogCount,
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            // Subtle upper-left category mist tint inside every glass dewdrop (gentler when empty).
            Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
                val tintAlpha = when {
                    palette.isDark && !isEmpty -> 0.24f
                    palette.isDark -> 0.14f
                    !isEmpty -> 0.18f
                    else -> 0.11f
                }
                drawCircle(
                    Brush.radialGradient(
                        listOf(orb.color.copy(alpha = tintAlpha), Color.Transparent),
                        center = Offset(size.width * 0.30f, size.height * 0.25f),
                        radius = size.width * 0.74f,
                    ),
                )
            }
            Column(
                Modifier.padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (isEmpty) orb.color.copy(alpha = 0.72f) else orb.color),
                )
                Text(
                    orb.name,
                    color = if (isEmpty) palette.text.copy(alpha = 0.86f) else palette.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${orb.count} 件" + (if (orb.highCount > 0) " · ${orb.highCount} 优先" else "") +
                        (if (orb.fogCount > 0) " · ${orb.fogCount} 雾" else ""),
                    color = if (orb.highCount > 0) palette.focus else palette.muted,
                    fontSize = 11.sp,
                    fontWeight = if (orb.highCount > 0) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TaskBubbleLayer(
    palette: DriftPalette,
    tasks: List<TaskItem>,
    focusHighTasks: List<TaskItem>,
    focusHighIds: Set<String>,
    outerTasks: List<TaskItem>,
    outerLayout: NebulaRingLayout.LayoutResult,
    categories: List<Category>,
    fieldSize: IntSize,
    center: Offset,
    focusRadiusPx: Float,
    timeProvider: () -> Float,
    allowFocusDrag: Boolean,
    draggingTaskId: String?,
    customAnchors: MutableMap<String, Offset>,
    onPanTowardCenter: (Offset) -> Unit,
    onDragStart: (String) -> Unit,
    onDragEnd: (String, Offset, Boolean) -> Unit,
    onDragCancel: () -> Unit,
    onTaskClick: (String) -> Unit,
    onToggleComplete: (String, Boolean) -> Unit,
    onSetPriority: (String, Priority) -> Unit,
    onSetFog: ((String, Boolean) -> Unit)?,
    now: Long,
) {
    val density = LocalDensity.current
    val w = fieldSize.width.toFloat()
    val h = fieldSize.height.toFloat()
    val zone = remember { ZoneId.systemDefault() }
    val marginX = with(density) { 86.dp.toPx() }
    val marginY = with(density) { 46.dp.toPx() }
    val edgePanTriggerPx = with(density) { 24.dp.toPx() }
    val edgePanStepPx = with(density) { 6.dp.toPx() }
    val maxAmpPx = with(density) { DriftMotion.MAX_DRIFT_AMPLITUDE_DP.dp.toPx() }
    val driftingIndices = remember(tasks.size) { DriftMotion.selectContinuousIndices(tasks.size) }

    val focusIndexById = remember(focusHighTasks) { focusHighTasks.mapIndexed { i, t -> t.id to i }.toMap() }
    val outerIndexById = remember(outerTasks) { outerTasks.mapIndexed { i, t -> t.id to i }.toMap() }
    var focusLabelSize by remember { mutableStateOf(IntSize.Zero) }

    if (allowFocusDrag) {
        Text(
            "优先焦点",
            color = palette.focus.copy(alpha = 0.92f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.5.sp,
            modifier = Modifier
                .clearAndSetSemantics { }
                .onSizeChanged { focusLabelSize = it }
                .offset {
                    IntOffset(
                        (center.x - focusLabelSize.width / 2f).roundToInt(),
                        (center.y - focusRadiusPx + with(density) { 14.dp.toPx() }).roundToInt(),
                    )
                },
        )
    }

    val currentCenter by rememberUpdatedState(center)
    val currentOnPanTowardCenter by rememberUpdatedState(onPanTowardCenter)

    tasks.forEachIndexed { idx, task ->
        key(task.id) {
            val rawCatColor = categories.firstOrNull { it.id == task.categoryId }?.color
            val catColor = rawCatColor?.let { palette.guardCategoryColor(it) } ?: palette.info
            val foggy = FogRules.isFoggy(task, now)
            val overdue = TimeRules.isOverdue(task, now, zone)
            val landingNote = TimeRules.landingNote(task, now, zone)
            val isHigh = task.priority == Priority.HIGH && !task.isCompleted && !foggy
            val inFocusSlot = allowFocusDrag && task.id in focusHighIds
            val hiIdx = if (inFocusSlot) focusIndexById[task.id] ?: 0 else -1
            val outerIdx = if (!inFocusSlot) outerIndexById[task.id] ?: 0 else -1

            val defaultAnchor = remember(
                task.id,
                inFocusSlot,
                hiIdx,
                focusHighTasks.size,
                outerIdx,
                outerLayout,
                center,
                focusRadiusPx,
            ) {
                if (inFocusSlot) {
                    val step = if (focusHighTasks.size <= 1) 0f else (hiIdx - (focusHighTasks.size - 1) / 2f)
                    val spacing = min(
                        with(density) { 68.dp.toPx() },
                        (focusRadiusPx * 1.55f) / focusHighTasks.size.coerceAtLeast(1),
                    )
                    Offset(center.x, center.y + step * spacing)
                } else {
                    val slot = outerLayout.slots.getOrNull(outerIdx)
                    if (slot != null) {
                        Offset(center.x + slot.offsetX, center.y + slot.offsetY)
                    } else {
                        center
                    }
                }
            }

            val anchor = customAnchors[task.id] ?: defaultAnchor
            val isDragging = draggingTaskId == task.id
            val isDrifting = idx in driftingIndices
            val desiredAmpPx = with(density) { if (isHigh) 5.dp.toPx() else 9.dp.toPx() }

            val currentAnchor by rememberUpdatedState(anchor)
            val currentW by rememberUpdatedState(w)
            val currentH by rememberUpdatedState(h)
            val currentMarginX by rememberUpdatedState(marginX)
            val currentMarginY by rememberUpdatedState(marginY)
            val currentFocusRadius by rememberUpdatedState(focusRadiusPx)
            val currentDraggingId by rememberUpdatedState(draggingTaskId)
            val currentOnDragStart by rememberUpdatedState(onDragStart)
            val currentOnDragEnd by rememberUpdatedState(onDragEnd)
            val currentOnDragCancel by rememberUpdatedState(onDragCancel)
            val dueLabel = TimeRules.dueShortLabel(task, zone)
            val categoryName = categories.firstOrNull { it.id == task.categoryId }?.name ?: UncategorizedTerritory.NAME

            var bubbleSize by remember { mutableStateOf(IntSize.Zero) }
            val pillShape = RoundedCornerShape(999.dp)

            val borderColor = when {
                task.isCompleted -> palette.orbBorder
                foggy -> palette.pillFogBorder
                overdue -> palette.alert.copy(alpha = 0.85f)
                isHigh -> palette.pillHighBorder
                else -> palette.pillBorder
            }
            val ringBorderColor = when {
                task.isCompleted -> catColor
                overdue -> palette.alert
                isHigh -> palette.focus
                foggy -> palette.fogCheckRing
                else -> palette.pillCheckRing
            }
            val pillBgModifier = when {
                foggy -> Modifier.background(palette.pillFogFill, pillShape)
                overdue -> Modifier.background(palette.pillOverdueFill, pillShape)
                isHigh -> Modifier.background(
                    Brush.linearGradient(listOf(palette.pillHighFillTop, palette.pillHighFillBottom)),
                    pillShape,
                )
                else -> Modifier.background(palette.pillFill, pillShape)
            }

            Column(
                Modifier
                    .onSizeChanged { bubbleSize = it }
                    .offset {
                        IntOffset((anchor.x - bubbleSize.width / 2f).roundToInt(), (anchor.y - bubbleSize.height / 2f).roundToInt())
                    }
                    .graphicsLayer {
                        if (isDragging || !isDrifting) {
                            translationX = 0f
                            translationY = 0f
                        } else {
                            val (dx, dy) = DriftMotion.driftOffset(timeProvider(), idx, desiredAmpPx, maxAmpPx)
                            translationX = dx
                            translationY = dy
                        }
                    }
                    .widthIn(min = 108.dp, max = 186.dp)
                    .then(
                        if (allowFocusDrag && !task.isCompleted && !foggy) {
                            Modifier.pointerInput(task.id, allowFocusDrag, task.isCompleted, foggy) {
                                var startedInFocus = false
                                try {
                                    detectDragGestures(
                                        onDragStart = {
                                            val start = currentAnchor
                                            startedInFocus = hypot(
                                                start.x - currentCenter.x,
                                                start.y - currentCenter.y,
                                            ) <= currentFocusRadius
                                            customAnchors[task.id] = start
                                            currentOnDragStart(task.id)
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            val prev = customAnchors[task.id] ?: currentAnchor
                                            val minX = min(currentMarginX, prev.x)
                                            val maxX = max(currentW - currentMarginX, prev.x)
                                            val minY = min(currentMarginY, prev.y)
                                            val maxY = max(currentH - currentMarginY, prev.y)
                                            val nextX = (prev.x + dragAmount.x).coerceIn(minX, maxX)
                                            val nextY = (prev.y + dragAmount.y).coerceIn(minY, maxY)
                                            customAnchors[task.id] = Offset(nextX, nextY)

                                            // If the user is panned away from the focus ring and drags toward the
                                            // edge where the off-screen focus ring sits, pan back so it stays reachable.
                                            val panDx = when {
                                                nextX <= currentMarginX + edgePanTriggerPx && currentCenter.x < currentW * 0.25f -> edgePanStepPx
                                                nextX >= currentW - currentMarginX - edgePanTriggerPx && currentCenter.x > currentW * 0.75f -> -edgePanStepPx
                                                else -> 0f
                                            }
                                            val panDy = when {
                                                nextY <= currentMarginY + edgePanTriggerPx && currentCenter.y < currentH * 0.25f -> edgePanStepPx
                                                nextY >= currentH - currentMarginY - edgePanTriggerPx && currentCenter.y > currentH * 0.75f -> -edgePanStepPx
                                                else -> 0f
                                            }
                                            if (panDx != 0f || panDy != 0f) {
                                                currentOnPanTowardCenter(Offset(panDx, panDy))
                                            }
                                        },
                                        onDragEnd = {
                                            val finalPos = customAnchors.remove(task.id) ?: currentAnchor
                                            currentOnDragEnd(task.id, finalPos, startedInFocus)
                                        },
                                        onDragCancel = {
                                            customAnchors.remove(task.id)
                                            currentOnDragCancel()
                                        },
                                    )
                                } finally {
                                    if (customAnchors.remove(task.id) != null || currentDraggingId == task.id) {
                                        currentOnDragCancel()
                                    }
                                }
                            }
                        } else {
                            Modifier
                        },
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    Modifier
                        .then(
                            if (!foggy && !palette.isDark) {
                                Modifier.shadow(8.dp, pillShape, ambientColor = Color(0x20152236), spotColor = Color(0x1C152236))
                            } else {
                                Modifier
                            },
                        )
                        .clip(pillShape)
                        .then(pillBgModifier)
                        .border(
                            if (overdue) 1.5.dp else 1.dp,
                            borderColor,
                            pillShape,
                        )
                        .clickable(onClickLabel = DriftSemantics.openTask(task.title), role = Role.Button) { onTaskClick(task.id) }
                        .semantics(mergeDescendants = false) {
                            contentDescription = task.title
                            stateDescription = DriftSemantics.taskState(task, categoryName, zone, now)
                            customActions = DriftSemantics.taskActions(
                                task = task,
                                onSetCompleted = { onToggleComplete(task.id, it) },
                                onSetPriority = { onSetPriority(task.id, it) },
                                onSetFog = onSetFog?.let { handler -> { fog: Boolean -> handler(task.id, fog) } },
                                foggy = foggy,
                            )
                        }
                        .padding(start = 2.dp, end = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .toggleable(
                                value = task.isCompleted,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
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
                                .size(17.dp)
                                .clip(CircleShape)
                                .background(if (task.isCompleted) catColor else Color.Transparent)
                                .border(1.5.dp, ringBorderColor, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (task.isCompleted) {
                                Text("✓", color = palette.onFocus, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Text(
                        text = task.title.ifBlank { "未命名事项" },
                        color = when {
                            foggy -> palette.fogText
                            task.isCompleted -> palette.completedText
                            else -> palette.text
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (overdue && landingNote != null) {
                    val label = if (dueLabel != null) "◷ $dueLabel · $landingNote" else "! $landingNote"
                    Text(
                        label,
                        color = palette.alert,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                } else if (dueLabel != null) {
                    val label = if (landingNote != null) "◷ $dueLabel · $landingNote" else "◷ $dueLabel"
                    Text(
                        label,
                        color = if (isHigh) palette.focus else palette.muted,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (foggy) {
                    Text(
                        "◌ 在雾里",
                        color = palette.fogText,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}
