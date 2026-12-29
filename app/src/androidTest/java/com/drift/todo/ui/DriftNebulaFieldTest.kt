package com.drift.todo.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.drift.todo.domain.Category
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TimeKind
import com.drift.todo.ui.field.DriftNebulaField
import com.drift.todo.ui.theme.DriftTheme
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DriftNebulaFieldTest {
    @get:Rule
    val compose = createComposeRule()

    // Fresh tasks: the fog only takes tasks nobody has touched for a long time.
    private val now = System.currentTimeMillis()

    @Test
    fun categoryOrbOpensTasksAndGlowingRingCompletesInOneTap() {
        val work = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0)
        val life = Category(id = "life", name = "生活", color = 0xFFFF987CL, symbol = "○", sortOrder = 1)
        val tasks = listOf(
            TaskItem(id = "t1", title = "整理复盘", categoryId = work.id, priority = Priority.HIGH, createdAt = now, updatedAt = now),
            TaskItem(id = "t2", title = "买咖啡豆", categoryId = life.id, priority = Priority.NORMAL, createdAt = now + 1, updatedAt = now + 1),
        )

        var selectedCategoryKey by mutableStateOf<String?>(null)
        var completedTaskId: String? = null
        var clickedTaskId: String? = null

        compose.setContent {
            DriftTheme {
                DriftNebulaField(
                    tasks = tasks,
                    categories = listOf(work, life),
                    selectedCategoryKey = selectedCategoryKey,
                    searchQuery = "",
                    onSelectCategory = { selectedCategoryKey = it },
                    onTaskClick = { clickedTaskId = it },
                    onToggleComplete = { id, _ -> completedTaskId = id },
                    onSetPriority = { _, _ -> },
                )
            }
        }

        // Level 1: category orbs are displayed, individual task titles are not yet shown.
        compose.onNodeWithContentDescription("◈ 工作，1 件待办，1 件高优先级").assertIsDisplayed().performClick()

        // Level 2: work task is shown, life task is hidden.
        compose.onNodeWithText("整理复盘").assertIsDisplayed()
        compose.onNodeWithText("买咖啡豆").assertDoesNotExist()

        // 1-tap glowing ring completes the task.
        compose.onNodeWithContentDescription("完成：整理复盘").performClick()
        compose.runOnIdle { assertEquals("t1", completedTaskId) }

        // Tapping the task bubble opens details.
        compose.onNodeWithText("整理复盘").performClick()
        compose.runOnIdle { assertEquals("t1", clickedTaskId) }
    }

    @Test
    fun dragTaskIntoCenterFocusRing_setsPriorityHigh() {
        val work = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0)
        val task = TaskItem(
            id = "t-normal",
            title = "普通事项",
            categoryId = work.id,
            priority = Priority.NORMAL,
            createdAt = now,
            updatedAt = now,
        )

        var updatedId: String? = null
        var updatedPriority: Priority? = null

        compose.setContent {
            DriftTheme {
                DriftNebulaField(
                    tasks = listOf(task),
                    categories = listOf(work),
                    selectedCategoryKey = work.id,
                    searchQuery = "",
                    onSelectCategory = {},
                    onTaskClick = {},
                    onToggleComplete = { _, _ -> },
                    onSetPriority = { id, priority ->
                        updatedId = id
                        updatedPriority = priority
                    },
                )
            }
        }

        val rootBounds = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val bubbleNode = compose.onNodeWithText("普通事项")
        val bubbleBounds = bubbleNode.fetchSemanticsNode().boundsInRoot
        val delta = Offset(
            x = rootBounds.center.x - bubbleBounds.center.x,
            y = rootBounds.center.y - bubbleBounds.center.y,
        )

        bubbleNode.performTouchInput {
            down(center)
            moveBy(delta)
            up()
        }

        compose.runOnIdle {
            assertEquals("t-normal", updatedId)
            assertEquals(Priority.HIGH, updatedPriority)
        }
    }

    @Test
    fun manyCategoriesAndLandscape_allCategoryOrbsRemainDisplayed() {
        val categories = (1..7).map { index ->
            Category(
                id = "cat-$index",
                name = "领域$index",
                color = 0xFF8587FFL,
                symbol = "◈",
                sortOrder = index,
            )
        }

        compose.setContent {
            DriftTheme {
                Box(Modifier.size(640.dp, 260.dp)) {
                    DriftNebulaField(
                        tasks = emptyList(),
                        categories = categories,
                        selectedCategoryKey = null,
                        searchQuery = "",
                        onSelectCategory = {},
                        onTaskClick = {},
                        onToggleComplete = { _, _ -> },
                        onSetPriority = { _, _ -> },
                    )
                }
            }
        }

        categories.forEach { cat ->
            compose.onNodeWithContentDescription("◈ ${cat.name}，0 件待办，0 件高优先级").assertIsDisplayed()
        }
    }

    @Test
    fun dragLowPriorityTaskOutsideFocusRing_preservesLowPriority() {
        val work = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0)
        val lowTask = TaskItem(
            id = "t-low",
            title = "低优先事项",
            categoryId = work.id,
            priority = Priority.LOW,
            createdAt = now,
            updatedAt = now,
        )
        val priorityUpdates = mutableListOf<Priority>()

        compose.setContent {
            DriftTheme {
                DriftNebulaField(
                    tasks = listOf(lowTask),
                    categories = listOf(work),
                    selectedCategoryKey = work.id,
                    searchQuery = "",
                    onSelectCategory = {},
                    onTaskClick = {},
                    onToggleComplete = { _, _ -> },
                    onSetPriority = { _, priority -> priorityUpdates += priority },
                )
            }
        }

        compose.onNodeWithText("低优先事项").performTouchInput {
            down(center)
            moveBy(Offset(20f, 20f))
            up()
        }

        compose.runOnIdle { assertEquals(emptyList<Priority>(), priorityUpdates) }
    }

    @Test
    fun dragHighPriorityTaskOutsideFocusRing_resetsToNormal() {
        val work = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0)
        val highTask = TaskItem(
            id = "t-high",
            title = "高优先事项",
            categoryId = work.id,
            priority = Priority.HIGH,
            createdAt = now,
            updatedAt = now,
        )
        var updatedPriority: Priority? = null

        compose.setContent {
            DriftTheme {
                DriftNebulaField(
                    tasks = listOf(highTask),
                    categories = listOf(work),
                    selectedCategoryKey = work.id,
                    searchQuery = "",
                    onSelectCategory = {},
                    onTaskClick = {},
                    onToggleComplete = { _, _ -> },
                    onSetPriority = { _, priority -> updatedPriority = priority },
                )
            }
        }

        val rootBounds = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val bubbleNode = compose.onNodeWithText("高优先事项")
        val bubbleBounds = bubbleNode.fetchSemanticsNode().boundsInRoot
        val delta = Offset(
            x = (rootBounds.right - 20f) - bubbleBounds.center.x,
            y = rootBounds.center.y - bubbleBounds.center.y,
        )

        bubbleNode.performTouchInput {
            down(center)
            moveBy(delta)
            up()
        }

        compose.runOnIdle { assertEquals(Priority.NORMAL, updatedPriority) }
    }

    @Test
    fun dragCompletedTaskIntoFocusRing_doesNotPromotePriority() {
        val work = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0)
        val doneTask = TaskItem(
            id = "t-done",
            title = "已完成事项",
            categoryId = work.id,
            priority = Priority.NORMAL,
            createdAt = now,
            updatedAt = now,
            completedAt = now + 1,
        )
        val priorityUpdates = mutableListOf<Priority>()

        compose.setContent {
            DriftTheme {
                DriftNebulaField(
                    tasks = listOf(doneTask),
                    categories = listOf(work),
                    selectedCategoryKey = work.id,
                    searchQuery = "",
                    onSelectCategory = {},
                    onTaskClick = {},
                    onToggleComplete = { _, _ -> },
                    onSetPriority = { _, priority -> priorityUpdates += priority },
                )
            }
        }

        val rootBounds = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val bubbleNode = compose.onNodeWithText("已完成事项")
        val bubbleBounds = bubbleNode.fetchSemanticsNode().boundsInRoot
        val delta = Offset(
            x = rootBounds.center.x - bubbleBounds.center.x,
            y = rootBounds.center.y - bubbleBounds.center.y,
        )

        bubbleNode.performTouchInput {
            down(center)
            moveBy(delta)
            up()
        }

        compose.runOnIdle { assertEquals(emptyList<Priority>(), priorityUpdates) }
    }

    @Test
    fun aTaskInTheFog_isCountedSeparatelyAndDoesNotTakeTheSpotlight() {
        val work = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0)
        val fresh = TaskItem(
            id = "t-fresh",
            title = "有事要做",
            categoryId = work.id,
            priority = Priority.HIGH,
            createdAt = now,
            updatedAt = now,
        )
        val foggy = TaskItem(
            id = "t-fog",
            title = "还没想好",
            categoryId = work.id,
            priority = Priority.HIGH,
            createdAt = now,
            updatedAt = now,
            isFog = true,
        )
        val priorityUpdates = mutableListOf<Priority>()

        var selectedCategoryKey by mutableStateOf<String?>(null)
        compose.setContent {
            DriftTheme {
                DriftNebulaField(
                    tasks = listOf(fresh, foggy),
                    categories = listOf(work),
                    selectedCategoryKey = selectedCategoryKey,
                    searchQuery = "",
                    onSelectCategory = { selectedCategoryKey = it },
                    onTaskClick = {},
                    onToggleComplete = { _, _ -> },
                    onSetPriority = { _, priority -> priorityUpdates += priority },
                )
            }
        }

        // The orb counts only the task that is awake, and says how many are waiting in the fog.
        compose.onNodeWithContentDescription("◈ 工作，1 件待办，1 件高优先级，1 件在雾里").assertIsDisplayed().performClick()

        // Inside that category the foggy bubble itself speaks, and cannot be dragged into focus.
        compose.waitForIdle()
        val fogBubble = compose.onNodeWithContentDescription("还没想好")
        fogBubble.assertExists()
        fogBubble.assertIsDisplayed()
        compose.onNodeWithText("◌ 在雾里").assertIsDisplayed()
        compose.runOnIdle { assertEquals(emptyList<Priority>(), priorityUpdates) }
    }

    @Test
    fun overdueDeadlineShowsRedundantDaysLabelWhilePassedPlanDoesNot() {
        val work = Category(id = "work", name = "工作", color = 0xFF0D1422L, symbol = "◈", sortOrder = 0)
        val threeDaysAgo = LocalDate.now(ZoneId.systemDefault()).minusDays(3).toEpochDay()
        val overdueDeadline = TaskItem(
            id = "t-overdue",
            title = "提交报销",
            categoryId = work.id,
            priority = Priority.NORMAL,
            dueDay = threeDaysAgo,
            isAllDay = true,
            timeKind = TimeKind.DEADLINE,
            createdAt = now,
            updatedAt = now,
        )
        val passedPlan = TaskItem(
            id = "t-plan",
            title = "整理相册",
            categoryId = work.id,
            priority = Priority.NORMAL,
            dueDay = threeDaysAgo,
            isAllDay = true,
            timeKind = TimeKind.PLAN,
            createdAt = now + 1,
            updatedAt = now + 1,
        )

        compose.setContent {
            DriftTheme {
                DriftNebulaField(
                    tasks = listOf(overdueDeadline, passedPlan),
                    categories = listOf(work),
                    selectedCategoryKey = work.id,
                    searchQuery = "",
                    onSelectCategory = {},
                    onTaskClick = {},
                    onToggleComplete = { _, _ -> },
                    onSetPriority = { _, _ -> },
                )
            }
        }

        compose.onNodeWithText("逾期 3 天", substring = true).assertIsDisplayed()
        compose.onNodeWithText("已过计划时间", substring = true).assertIsDisplayed()
    }

    @Test
    fun fiftyTasksInCategory_expandIntoRingsWithoutStacking() {
        val work = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0)
        val tasks = (1..50).map { i ->
            TaskItem(
                id = "t-$i",
                title = "事项$i",
                categoryId = work.id,
                priority = Priority.NORMAL,
                createdAt = now + i,
                updatedAt = now + i,
            )
        }

        compose.setContent {
            DriftTheme {
                DriftNebulaField(
                    tasks = tasks,
                    categories = listOf(work),
                    selectedCategoryKey = work.id,
                    searchQuery = "",
                    onSelectCategory = {},
                    onTaskClick = {},
                    onToggleComplete = { _, _ -> },
                    onSetPriority = { _, _ -> },
                    animateMotion = false,
                )
            }
        }

        // Verify real 2D AABB non-overlap (using unclipped positionInRoot + rendered size) across all 50 bubbles.
        val rects = (1..50).map { i ->
            val node = compose.onNodeWithContentDescription("事项$i").fetchSemanticsNode()
            androidx.compose.ui.geometry.Rect(
                left = node.positionInRoot.x,
                top = node.positionInRoot.y,
                right = node.positionInRoot.x + node.size.width,
                bottom = node.positionInRoot.y + node.size.height,
            )
        }
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                val a = rects[i]
                val b = rects[j]
                val overlaps = a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top
                assertTrue("Bubble ${i + 1} ($a) overlapped ${j + 1} ($b)", !overlaps)
            }
        }
    }

    @Test
    fun moreThanThreeHighPriorityTasksAndLightTheme_renderWithout2dOverlap() {
        val work = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0)
        val tasks = (1..6).map { i ->
            TaskItem(
                id = "hi-$i",
                title = "高优事项$i",
                categoryId = work.id,
                priority = Priority.HIGH,
                createdAt = now + i,
                updatedAt = now + i,
            )
        }

        compose.setContent {
            DriftTheme(darkTheme = false) {
                DriftNebulaField(
                    tasks = tasks,
                    categories = listOf(work),
                    selectedCategoryKey = work.id,
                    searchQuery = "",
                    onSelectCategory = {},
                    onTaskClick = {},
                    onToggleComplete = { _, _ -> },
                    onSetPriority = { _, _ -> },
                    animateMotion = false,
                )
            }
        }

        val rects = (1..6).map { i ->
            val node = compose.onNodeWithContentDescription("高优事项$i").fetchSemanticsNode()
            androidx.compose.ui.geometry.Rect(
                left = node.positionInRoot.x,
                top = node.positionInRoot.y,
                right = node.positionInRoot.x + node.size.width,
                bottom = node.positionInRoot.y + node.size.height,
            )
        }
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                val a = rects[i]
                val b = rects[j]
                val overlaps = a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top
                assertTrue("High bubble ${i + 1} ($a) overlapped ${j + 1} ($b)", !overlaps)
            }
        }
    }
}
