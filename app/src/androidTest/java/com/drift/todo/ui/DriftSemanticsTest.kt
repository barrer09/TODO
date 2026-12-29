package com.drift.todo.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.semantics.getOrNull
import com.drift.todo.domain.Category
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.ui.app.DriftStructurePage
import com.drift.todo.ui.field.DriftNebulaField
import com.drift.todo.ui.theme.DriftTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** C5 · the words a screen reader gets are the same words the screen shows. */
@OptIn(ExperimentalTestApi::class)
class DriftSemanticsTest {
    @get:Rule
    val compose = createComposeRule()

    private val work = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0)

    // Fresh tasks: only the fog keeps tasks that nobody has touched for a long time.
    private val now = System.currentTimeMillis()

    private fun stateOf(task: TaskItem) = "工作，${if (task.isCompleted) "已完成" else "未完成"}，普通优先级，还未安排时间"

    @Test
    fun categoryOrbSpeaksItsCountsAndKeepsTheOpenLabel() {
        val tasks = listOf(
            TaskItem(id = "t1", title = "复盘", categoryId = work.id, priority = Priority.HIGH, createdAt = now, updatedAt = now),
            TaskItem(id = "t2", title = "周报", categoryId = work.id, priority = Priority.NORMAL, createdAt = now + 1, updatedAt = now + 1),
        )
        compose.setContent {
            DriftTheme {
                DriftNebulaField(
                    tasks = tasks,
                    categories = listOf(work),
                    selectedCategoryKey = null,
                    searchQuery = "",
                    onSelectCategory = {},
                    onTaskClick = {},
                    onToggleComplete = { _, _ -> },
                    onSetPriority = { _, _ -> },
                )
            }
        }

        val orb = compose.onNodeWithContentDescription("◈ 工作，2 件待办，1 件高优先级")
        orb.assertIsDisplayed()
        orb.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertEquals("打开 工作", orb.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
    }

    @Test
    fun taskBubbleExposesStateAndCustomActionsWithoutDragging() {
        val task = TaskItem(id = "t1", title = "写周报", categoryId = work.id, priority = Priority.NORMAL, createdAt = now, updatedAt = now)
        var priority: Priority? = null
        var completed: Boolean? = null
        compose.setContent {
            DriftTheme {
                DriftNebulaField(
                    tasks = listOf(task),
                    categories = listOf(work),
                    selectedCategoryKey = work.id,
                    searchQuery = "",
                    onSelectCategory = {},
                    onTaskClick = {},
                    onToggleComplete = { _, done -> completed = done },
                    onSetPriority = { _, p -> priority = p },
                )
            }
        }

        val bubble = compose.onNodeWithContentDescription("写周报")
        bubble.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, stateOf(task)))
        bubble.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertEquals("打开 写周报", bubble.fetchSemanticsNode().config[SemanticsActions.OnClick].label)

        val labels = bubble.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)?.map { it.label }
        assertEquals(listOf("设为高优先级", "标记为已完成"), labels)

        bubble.performCustomAccessibilityActionWithLabel("设为高优先级")
        compose.runOnIdle { assertEquals(Priority.HIGH, priority) }
        bubble.performCustomAccessibilityActionWithLabel("标记为已完成")
        compose.runOnIdle { assertEquals(true, completed) }

        val ring = compose.onNodeWithContentDescription("完成：写周报")
        ring.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "未完成"))
        ring.assertIsOff()
        completed = null
        ring.performClick()
        compose.runOnIdle { assertEquals(true, completed) }
    }

    @Test
    fun structurePageIsAHeadingLedLinearPathWithTheSameStateAndActions() {
        val task = TaskItem(id = "t1", title = "写周报", categoryId = work.id, priority = Priority.NORMAL, createdAt = now, updatedAt = now)
        var clicked: String? = null
        var priority: Priority? = null
        var completed: Boolean? = null
        compose.setContent {
            DriftTheme {
                DriftStructurePage(
                    tasks = listOf(task),
                    categories = listOf(work),
                    busy = false,
                    onTaskClick = { clicked = it },
                    onToggleComplete = { _, done -> completed = done },
                    onSetPriority = { _, p -> priority = p },
                    onDismiss = {},
                )
            }
        }

        compose.onNode(hasText("STRUCTURE / 列表视图") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertIsDisplayed()

        val row = compose.onNodeWithContentDescription("写周报")
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, stateOf(task)))
        assertEquals("打开 写周报", row.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        row.performClick()
        compose.runOnIdle { assertEquals("t1", clicked) }

        val labels = row.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)?.map { it.label }
        assertEquals(listOf("设为高优先级", "标记为已完成"), labels)
        row.performCustomAccessibilityActionWithLabel("设为高优先级")
        compose.runOnIdle { assertEquals(Priority.HIGH, priority) }

        val checkbox = compose.onNodeWithContentDescription("完成：写周报")
        checkbox.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "未完成"))
        checkbox.assertIsOff()
        checkbox.performClick()
        compose.runOnIdle { assertEquals(true, completed) }
    }

    @Test
    fun aTaskInTheFog_saysItIsInTheFogAndOffersARevive() {
        val foggy = TaskItem(
            id = "t1", title = "还没想好", categoryId = work.id, priority = Priority.NORMAL,
            createdAt = now, updatedAt = now, isFog = true,
        )
        var revived: Boolean? = null
        compose.setContent {
            DriftTheme {
                DriftStructurePage(
                    tasks = listOf(foggy),
                    categories = listOf(work),
                    busy = false,
                    onTaskClick = {},
                    onToggleComplete = { _, _ -> },
                    onSetPriority = { _, _ -> },
                    onSetFog = { _, fog -> revived = !fog },
                    onDismiss = {},
                )
            }
        }

        val row = compose.onNodeWithContentDescription("还没想好")
        row.assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                "工作，未完成，普通优先级，还未安排时间，在雾里",
            ),
        )
        val labels = row.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)?.map { it.label }
        assertEquals(listOf("设为高优先级", "标记为已完成", "从雾里转正"), labels)
        row.performCustomAccessibilityActionWithLabel("从雾里转正")
        compose.runOnIdle { assertEquals(true, revived) }
    }

    @Test
    fun lowPriorityTaskSpeaksLowPriorityNotNormal() {
        val low = TaskItem(
            id = "t-low", title = "顺手整理", categoryId = work.id, priority = Priority.LOW,
            createdAt = now, updatedAt = now,
        )
        compose.setContent {
            DriftTheme(darkTheme = false) {
                DriftStructurePage(
                    tasks = listOf(low),
                    categories = listOf(work),
                    busy = false,
                    onTaskClick = {},
                    onToggleComplete = { _, _ -> },
                    onSetPriority = { _, _ -> },
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithContentDescription("顺手整理").assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                "工作，未完成，低优先级，还未安排时间",
            ),
        )
    }
}
