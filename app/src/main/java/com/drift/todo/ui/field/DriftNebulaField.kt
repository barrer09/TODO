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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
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
import com.drift.todo.ui.semantics.DriftSemantics
import com.drift.todo.ui.theme.DriftColorValues
import com.drift.todo.ui.theme.DriftColors
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.android.awaitFrame

internal const val UncategorizedOrbKey = "__uncategorized__"

internal object DriftMotionConfig {
    @Volatile
    var enabled: Boolean = true
}

// Decorative star dust stays in ambient nebula tones; Focus (Lime) is reserved for focus/today/primary action.
private val NebulaStars = listOf(
    Triple(0.11f, 0.14f, DriftColors.Info),
    Triple(0.24f, 0.09f, DriftColors.Violet),
    Triple(0.50f, 0.11f, Color(0xFF6BC6FF)),
    Triple(0.80f, 0.13f, Color(0xFF94A8CE)),
    Triple(0.90f, 0.26f, DriftColors.Info),
    Triple(0.10f, 0.52f, Color(0xFF67DDC3)),
    Triple(0.91f, 0.56f, DriftColors.Violet),
    Triple(0.14f, 0.87f, Color(0xFF67DDC3)),
    Triple(0.52f, 0.91f, Color(0xFF94A8CE)),
    Triple(0.87f, 0.88f, Color(0xFF6BC6FF)),
)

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
 * Two-level drifting nebula canvas:
 * - Level 1 ([selectedCategoryKey] == null): floating category orbs with aurora glow.
 * - Level 2 ([selectedCategoryKey] != null): floating task bubbles around a center focus ring.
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
    var panOffset by remember(selectedCategoryKey) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(effectiveAnimate) {
        if (!effectiveAnimate) return@LaunchedEffect
        var startNanos = -1L
        val baseTime = timeSec
        while (true) {
            val frameNanos = awaitFrame()
            if (startNanos < 0L) startNanos = frameNanos
            timeSec = baseTime + (frameNanos - startNanos) / 1_000_000_000f
        }
    }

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
    val orbs = buildList {
        categories.forEach { cat ->
            val catTasks = tasks.filter { it.categoryId == cat.id }
            add(
                OrbSpec(
                    key = cat.id,
                    name = cat.name,
                    symbol = cat.symbol,
                    color = DriftColors.guardCategoryColor(cat.color, DriftColorValues.BUBBLE_SURFACE),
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
                name = "随手记",
                symbol = "◇",
                color = DriftColors.Info,
                count = uncategorized.count { !FogRules.isFoggy(it, fogNow) },
                highCount = uncategorized.count {
                    it.priority == Priority.HIGH && !it.isCompleted && !FogRules.isFoggy(it, fogNow)
                },
                fogCount = uncategorized.count { FogRules.isFoggy(it, fogNow) },
            ),
        )
    }

    val activeCategoryColor = remember(selectedCategoryKey, categories) {
        categories.firstOrNull { it.id == selectedCategoryKey }
            ?.let { DriftColors.guardCategoryColor(it.color, DriftColorValues.CANVAS_DEEP) }
            ?: DriftColors.Info
    }

    val center = Offset(fieldSize.width / 2f, fieldSize.height / 2f)
    val focusRadiusPx = with(density) {
        val maxFit = (min(fieldSize.width, fieldSize.height) * 0.24f).coerceAtLeast(1f)
        if (fieldSize.width > 0 && fieldSize.height > 0) min(86.dp.toPx(), maxFit) else 86.dp.toPx()
    }

    val highTasks = visibleTasks.filter { it.priority == Priority.HIGH && !it.isCompleted && !FogRules.isFoggy(it, fogNow) }
    val outerTasks = if (selectedCategoryKey != null) {
        visibleTasks.filterNot { it.priority == Priority.HIGH && !it.isCompleted && !FogRules.isFoggy(it, fogNow) }
    } else {
        visibleTasks
    }

    val outerInnerRadiusPx = with(density) {
        if (selectedCategoryKey != null) focusRadiusPx + 50.dp.toPx() else 92.dp.toPx()
    }
    val ringStepPx = with(density) { 80.dp.toPx() }
    val slotArcWidthPx = with(density) { 184.dp.toPx() }
    val outerLayout = remember(outerTasks.size, outerInnerRadiusPx, ringStepPx, slotArcWidthPx) {
        NebulaRingLayout.packOuterRings(
            count = outerTasks.size,
            innerRadius = outerInnerRadiusPx,
            ringStep = ringStepPx,
            slotArcWidth = slotArcWidthPx,
        )
    }

    val (maxPanX, maxPanY) = remember(outerLayout.maxRadius, fieldSize, density) {
        if (fieldSize.width <= 0 || fieldSize.height <= 0 || outerTasks.isEmpty()) {
            0f to 0f
        } else {
            with(density) {
                NebulaRingLayout.panLimits(
                    maxRadius = outerLayout.maxRadius,
                    viewportWidth = fieldSize.width.toFloat(),
                    viewportHeight = fieldSize.height.toFloat(),
                    bubbleHalfWidth = 96.dp.toPx(),
                    bubbleHalfHeight = 40.dp.toPx(),
                    padding = 16.dp.toPx(),
                )
            }
        }
    }

    // Clamp pan offset whenever the layout shrinks.
    LaunchedEffect(maxPanX, maxPanY) {
        panOffset = Offset(
            panOffset.x.coerceIn(-maxPanX, maxPanX),
            panOffset.y.coerceIn(-maxPanY, maxPanY),
        )
    }

    val visualCenter = center + panOffset

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DriftColors.CanvasDeep)
            .clipToBounds()
            .onSizeChanged { fieldSize = it }
            .then(
                if ((selectedCategoryKey != null || searching) && (maxPanX > 0f || maxPanY > 0f)) {
                    Modifier.pointerInput(maxPanX, maxPanY) {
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
        NebulaBackdrop(
            isLevel2 = selectedCategoryKey != null,
            accentColor = activeCategoryColor,
            center = visualCenter,
            focusRadiusPx = focusRadiusPx,
            outerRingRadii = outerLayout.slots.map { it.radius }.distinct(),
            modifier = Modifier.fillMaxSize().clearAndSetSemantics { },
        )

        if (fieldSize.width > 0 && fieldSize.height > 0) {
            when {
                selectedCategoryKey == null && !searching -> {
                    CategoryOrbLayer(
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
                        Text(emptyTitle, color = DriftColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text(emptyHint, color = DriftColors.Muted, fontSize = 13.sp)
                    }
                }
                else -> {
                    TaskBubbleLayer(
                        tasks = visibleTasks,
                        highTasks = highTasks,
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
                        onDragStart = { draggingTaskId = it },
                        onDragEnd = { id, pos ->
                            draggingTaskId = null
                            val dragged = visibleTasks.firstOrNull { it.id == id }
                            if (selectedCategoryKey != null && dragged != null && !dragged.isCompleted &&
                                !FogRules.isFoggy(dragged, fogNow)
                            ) {
                                val inFocus = hypot(pos.x - visualCenter.x, pos.y - visualCenter.y) <= focusRadiusPx
                                when {
                                    inFocus -> onSetPriority(id, Priority.HIGH)
                                    dragged.priority == Priority.HIGH -> onSetPriority(id, Priority.NORMAL)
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
private fun NebulaBackdrop(
    isLevel2: Boolean,
    accentColor: Color,
    center: Offset,
    focusRadiusPx: Float,
    outerRingRadii: List<Float>,
    modifier: Modifier = Modifier,
) {
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 14f), 0f) }
    Canvas(modifier) {
        val w = size.width
        val h = size.height

        // Ambient multi-glow nebula backdrop (no Focus Lime on decorative glows).
        drawCircle(
            Brush.radialGradient(listOf(Color(0xFF8587FF).copy(alpha = 0.24f), Color.Transparent), Offset(w * 0.24f, h * 0.34f), w * 0.58f),
            radius = w * 0.58f,
            center = Offset(w * 0.24f, h * 0.34f),
        )
        drawCircle(
            Brush.radialGradient(listOf(Color(0xFF67DDC3).copy(alpha = 0.20f), Color.Transparent), Offset(w * 0.32f, h * 0.74f), w * 0.55f),
            radius = w * 0.55f,
            center = Offset(w * 0.32f, h * 0.74f),
        )
        drawCircle(
            Brush.radialGradient(listOf(Color(0xFF6BC6FF).copy(alpha = 0.18f), Color.Transparent), Offset(w * 0.74f, h * 0.28f), w * 0.50f),
            radius = w * 0.50f,
            center = Offset(w * 0.74f, h * 0.28f),
        )

        if (isLevel2) {
            drawCircle(
                Brush.radialGradient(listOf(DriftColors.Focus.copy(alpha = 0.12f), Color.Transparent), center, focusRadiusPx),
                radius = focusRadiusPx,
                center = center,
            )
            // C7: FocusRing uses elevated alpha (0.56) so boundary contrast exceeds 3:1.
            drawCircle(
                DriftColors.FocusRing,
                radius = focusRadiusPx,
                center = center,
                style = Stroke(1.5.dp.toPx(), pathEffect = dash),
            )
            val rings = outerRingRadii.ifEmpty { listOf(min(w, h) * 0.42f) }
            rings.forEach { radius ->
                drawCircle(
                    accentColor.copy(alpha = 0.26f),
                    radius = radius,
                    center = center,
                    style = Stroke(1.dp.toPx(), pathEffect = dash),
                )
            }
        } else {
            val c = Offset(w / 2f, h / 2f)
            // Level 1 decorative rings use ambient Violet/Info/Line rather than Focus Lime.
            drawCircle(DriftColors.Violet.copy(alpha = 0.24f), radius = min(w, h) * 0.42f, center = c, style = Stroke(1.dp.toPx(), pathEffect = dash))
            drawCircle(DriftColors.Info.copy(alpha = 0.24f), radius = min(w, h) * 0.28f, center = c, style = Stroke(1.dp.toPx(), pathEffect = dash))
            drawCircle(DriftColors.Line.copy(alpha = 0.18f), radius = min(w, h) * 0.13f, center = c)
            drawCircle(DriftColors.Line.copy(alpha = 0.55f), radius = min(w, h) * 0.13f, center = c, style = Stroke(1.dp.toPx()))
        }

        // Static twinkling star dust (no connecting lines between orbs).
        NebulaStars.forEachIndexed { i, (rx, ry, color) ->
            val pt = Offset(w * rx, h * ry)
            drawCircle(color.copy(alpha = 0.22f), radius = (5 + (i % 3) * 2).dp.toPx(), center = pt)
            drawCircle(color.copy(alpha = 0.85f), radius = (1.4f + (i % 2) * 0.6f).dp.toPx(), center = pt)
        }
    }
}

@Composable
private fun CategoryOrbLayer(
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
    val maxOrbPx = (min(cellW, cellH) * 0.78f).coerceAtLeast(with(density) { 68.dp.toPx() })

    orbs.forEachIndexed { index, orb ->
        val desiredOrbPx = with(density) { (96 + min(28, orb.count * 6)).dp.toPx() }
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
                if (row % 2 == 1) orbPx * 0.10f else -orbPx * 0.10f
            } else {
                0f
            }
            Offset(
                (x + stagger).coerceIn(padX, (w - padX).coerceAtLeast(padX)),
                y.coerceIn(padY, (h - padY).coerceAtLeast(padY)),
            )
        }

        val ampPx = min(maxAmpPx, (min(cellW, cellH) - orbPx).coerceAtLeast(0f) * 0.28f)
        val isDrifting = index in driftingIndices

        val haloSize = orbDp + 26.dp
        val haloPx = with(density) { haloSize.toPx() }

        Box(
            Modifier
                .offset { IntOffset((anchor.x - haloPx / 2f).roundToInt(), (anchor.y - haloPx / 2f).roundToInt()) }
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
                .size(haloSize),
            contentAlignment = Alignment.Center,
        ) {
            // Soft outer neon bloom.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            listOf(orb.color.copy(alpha = if (orb.count > 0) 0.42f else 0.18f), Color.Transparent),
                        ),
                        CircleShape,
                    ),
            )
            Column(
                Modifier
                    .size(orbDp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to Color.White.copy(alpha = 0.24f),
                                0.36f to orb.color.copy(alpha = 0.42f),
                                0.82f to Color(0xFF0C142A).copy(alpha = 0.92f),
                                1.0f to Color(0xFF0C142A).copy(alpha = 0.96f),
                            ),
                        ),
                    )
                    .border(2.dp, orb.color.copy(alpha = if (orb.count > 0) 0.95f else 0.65f), CircleShape)
                    .clickable(onClickLabel = DriftSemantics.openOrb(orb.name), role = Role.Button) { onSelectCategory(orb.key) }
                    .semantics {
                        contentDescription = DriftSemantics.orb(
                            orb.symbol, orb.name, orb.count, orb.highCount, orb.fogCount,
                        )
                    }
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(orb.symbol, color = orb.color, fontSize = 18.sp)
                Text(orb.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "${orb.count} 件" + (if (orb.highCount > 0) " · ${orb.highCount} 优先" else "") +
                        (if (orb.fogCount > 0) " · ${orb.fogCount} 雾" else ""),
                    color = if (orb.highCount > 0) DriftColors.Focus else Color(0xFFDCE6FF),
                    fontSize = 11.sp,
                    fontWeight = if (orb.highCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun TaskBubbleLayer(
    tasks: List<TaskItem>,
    highTasks: List<TaskItem>,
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
    onDragStart: (String) -> Unit,
    onDragEnd: (String, Offset) -> Unit,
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
    val maxAmpPx = with(density) { DriftMotion.MAX_DRIFT_AMPLITUDE_DP.dp.toPx() }
    val driftingIndices = remember(tasks.size) { DriftMotion.selectContinuousIndices(tasks.size) }

    val highIndexById = remember(highTasks) { highTasks.mapIndexed { i, t -> t.id to i }.toMap() }
    val outerIndexById = remember(outerTasks) { outerTasks.mapIndexed { i, t -> t.id to i }.toMap() }

    if (allowFocusDrag) {
        Text(
            "✦ 优先焦点",
            color = DriftColors.Focus.copy(alpha = 0.85f),
            fontSize = 11.sp,
            modifier = Modifier
                .clearAndSetSemantics { }
                .offset {
                    IntOffset(
                        (center.x - with(density) { 28.dp.toPx() }).roundToInt(),
                        (center.y - focusRadiusPx + with(density) { 8.dp.toPx() }).roundToInt(),
                    )
                },
        )
    }

    tasks.forEachIndexed { idx, task ->
        val rawCatColor = categories.firstOrNull { it.id == task.categoryId }?.color
        val catColor = rawCatColor?.let { DriftColors.guardCategoryColor(it, DriftColorValues.BUBBLE_SURFACE) }
            ?: DriftColors.Info
        val foggy = FogRules.isFoggy(task, now)
        val overdue = TimeRules.isOverdue(task, now, zone)
        val landingNote = TimeRules.landingNote(task, now, zone)
        val isHigh = task.priority == Priority.HIGH && !task.isCompleted && !foggy
        val accent = if (isHigh) DriftColors.Focus else catColor
        val hiIdx = if (isHigh) highIndexById[task.id] ?: 0 else -1
        val outerIdx = if (!isHigh || !allowFocusDrag) outerIndexById[task.id] ?: 0 else -1

        val defaultAnchor = remember(
            task.id,
            isHigh,
            allowFocusDrag,
            hiIdx,
            highTasks.size,
            outerIdx,
            outerLayout,
            center,
            focusRadiusPx,
        ) {
            if (isHigh && allowFocusDrag) {
                if (highTasks.size <= 3) {
                    val step = if (highTasks.size <= 1) 0f else (hiIdx - (highTasks.size - 1) / 2f)
                    val spacing = min(
                        with(density) { 52.dp.toPx() },
                        (focusRadiusPx * 1.6f) / highTasks.size.coerceAtLeast(1),
                    )
                    Offset(center.x, center.y + step * spacing)
                } else {
                    val innerAngle = (2.0 * PI * hiIdx / highTasks.size) - PI / 2.0
                    val r = focusRadiusPx * 0.62f
                    Offset(
                        center.x + cos(innerAngle).toFloat() * r,
                        center.y + sin(innerAngle).toFloat() * r,
                    )
                }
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
        val desiredAmpPx = with(density) { if (isHigh) 6.dp.toPx() else 10.dp.toPx() }

        val currentAnchor by rememberUpdatedState(anchor)
        val currentW by rememberUpdatedState(w)
        val currentH by rememberUpdatedState(h)
        val currentMarginX by rememberUpdatedState(marginX)
        val currentMarginY by rememberUpdatedState(marginY)
        val currentOnDragStart by rememberUpdatedState(onDragStart)
        val currentOnDragEnd by rememberUpdatedState(onDragEnd)
        val currentOnDragCancel by rememberUpdatedState(onDragCancel)
        val dueLabel = TimeRules.dueShortLabel(task, zone)
        val categoryName = categories.firstOrNull { it.id == task.categoryId }?.name ?: "随手记"

        var bubbleSize by remember { mutableStateOf(IntSize.Zero) }

        val borderColor = when {
            task.isCompleted -> DriftColors.Line
            foggy -> DriftColors.CompletedText.copy(alpha = 0.65f)
            overdue -> DriftColors.Alert
            else -> accent.copy(alpha = 0.90f)
        }
        val ringBorderColor = when {
            task.isCompleted -> catColor
            overdue -> DriftColors.Alert
            else -> accent
        }

        Column(
            Modifier
                .onSizeChanged { bubbleSize = it }
                .offset {
                    IntOffset((anchor.x - bubbleSize.width / 2f).roundToInt(), (anchor.y - bubbleSize.height / 2f).roundToInt())
                }
                .graphicsLayer {
                    alpha = if (foggy) 0.52f else 1f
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
                            detectDragGestures(
                                onDragStart = {
                                    customAnchors[task.id] = currentAnchor
                                    currentOnDragStart(task.id)
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val prev = customAnchors[task.id] ?: currentAnchor
                                    val minX = min(currentMarginX, prev.x)
                                    val maxX = max(currentW - currentMarginX, prev.x)
                                    val minY = min(currentMarginY, prev.y)
                                    val maxY = max(currentH - currentMarginY, prev.y)
                                    customAnchors[task.id] = Offset(
                                        (prev.x + dragAmount.x).coerceIn(minX, maxX),
                                        (prev.y + dragAmount.y).coerceIn(minY, maxY),
                                    )
                                },
                                onDragEnd = {
                                    val finalPos = customAnchors[task.id] ?: currentAnchor
                                    customAnchors.remove(task.id)
                                    currentOnDragEnd(task.id, finalPos)
                                },
                                onDragCancel = {
                                    customAnchors.remove(task.id)
                                    currentOnDragCancel()
                                },
                            )
                        }
                    } else {
                        Modifier
                    },
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(DriftColors.BubbleSurface.copy(alpha = 0.92f))
                    .border(
                        if (overdue) 2.dp else 1.5.dp,
                        borderColor,
                        RoundedCornerShape(999.dp),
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
                    .padding(start = 2.dp, end = 14.dp),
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
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(if (task.isCompleted) catColor else Color.Transparent)
                            .border(2.dp, ringBorderColor, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (task.isCompleted) {
                            Text("✓", color = DriftColors.CanvasDeep, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Text(
                    text = task.title.ifBlank { "未命名事项" },
                    color = if (task.isCompleted || foggy) DriftColors.CompletedText else DriftColors.Text,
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
                    color = DriftColors.Alert,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 3.dp),
                )
            } else if (dueLabel != null) {
                val label = if (landingNote != null) "◷ $dueLabel · $landingNote" else "◷ $dueLabel"
                Text(
                    label,
                    color = DriftColors.Muted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            if (foggy) {
                Text(
                    "◌ 在雾里",
                    color = DriftColors.CompletedText,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}
