package com.drift.todo.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.drift.todo.domain.Category
import com.drift.todo.domain.TaskItem
import com.drift.todo.ui.field.DriftTaskField
import com.drift.todo.ui.theme.DriftTheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DriftTaskFieldDragTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun dragTaskAcrossDateAndLane_preservesTimeOfDayAndUpdatesCategory() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val tomorrow = today.plusDays(1)
        val work = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0)
        val life = Category(id = "life", name = "生活", color = 0xFFFF987CL, symbol = "○", sortOrder = 1)
        val dueToday = today.atTime(14, 30).atZone(zone).toInstant().toEpochMilli()
        val task = TaskItem(
            id = "drag-1",
            title = "跨轨任务",
            categoryId = work.id,
            dueAt = dueToday,
            createdAt = 1L,
            updatedAt = 1L,
        )

        var movedId: String? = null
        var movedDue: Long? = null
        var movedCategory: String? = null

        compose.setContent {
            DriftTheme {
                DriftTaskField(
                    tasks = listOf(task),
                    categories = listOf(work, life),
                    onTaskClick = {},
                    onCreateAt = { _, _ -> },
                    onMoveTask = { id, landing, cat ->
                        movedId = id
                        movedDue = landing?.dueAt
                        movedCategory = cat
                    },
                    onCompleteTask = {},
                )
            }
        }

        val taskNode = compose.onNodeWithText("跨轨任务")
        val taskBounds = taskNode.fetchSemanticsNode().boundsInRoot
        val lifeLaneBounds = compose.onNodeWithContentDescription("生活日期轨道的空白处")
            .fetchSemanticsNode().boundsInRoot
        val tomorrowX = lifeLaneBounds.right - with(compose.density) { 40.dp.toPx() }
        val delta = Offset(
            x = tomorrowX - taskBounds.center.x,
            y = lifeLaneBounds.center.y - taskBounds.center.y,
        )

        taskNode.performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 150L)
            moveBy(delta)
            up()
        }

        compose.runOnIdle {
            assertEquals(task.id, movedId)
            assertEquals(life.id, movedCategory)
            val result = Instant.ofEpochMilli(requireNotNull(movedDue)).atZone(zone)
            assertEquals(tomorrow, result.toLocalDate())
            assertEquals(LocalTime.of(14, 30), result.toLocalTime())
        }
    }

    @Test
    fun dragTaskToCompletionZone_completesWithoutMoving() {
        val zone = ZoneId.systemDefault()
        val work = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0)
        val dueToday = LocalDate.now(zone).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val task = TaskItem(
            id = "drag-complete",
            title = "待完成粒子",
            categoryId = work.id,
            dueAt = dueToday,
            createdAt = 1L,
            updatedAt = 1L,
        )

        var completedId: String? = null
        var moveCalled = false

        compose.setContent {
            DriftTheme {
                DriftTaskField(
                    tasks = listOf(task),
                    categories = listOf(work),
                    onTaskClick = {},
                    onCreateAt = { _, _ -> },
                    onMoveTask = { _, _, _ -> moveCalled = true },
                    onCompleteTask = { completedId = it },
                )
            }
        }

        val taskNode = compose.onNodeWithText("待完成粒子")
        val taskBounds = taskNode.fetchSemanticsNode().boundsInRoot
        val targetY = with(compose.density) { 32.dp.toPx() }
        val delta = Offset(0f, targetY - taskBounds.center.y)

        taskNode.performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 150L)
            moveBy(delta)
            up()
        }

        compose.runOnIdle {
            assertEquals(task.id, completedId)
            assertTrue(!moveCalled)
        }
        compose.onNodeWithText("已完成：待完成粒子").assertIsDisplayed()
    }

    @Test
    fun dragTaskToUnscheduledShelf_clearsDueDateAndPreservesCategory() {
        val zone = ZoneId.systemDefault()
        val work = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0)
        val dueToday = LocalDate.now(zone).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val task = TaskItem(
            id = "drag-shelf",
            title = "移回待安排",
            categoryId = work.id,
            dueAt = dueToday,
            createdAt = 1L,
            updatedAt = 1L,
        )

        var movedId: String? = null
        var movedDue: Long? = 1L
        var movedCategory: String? = null

        compose.setContent {
            DriftTheme {
                DriftTaskField(
                    tasks = listOf(task),
                    categories = listOf(work),
                    onTaskClick = {},
                    onCreateAt = { _, _ -> },
                    onMoveTask = { id, landing, cat ->
                        movedId = id
                        movedDue = landing?.dueAt
                        movedCategory = cat
                    },
                    onCompleteTask = {},
                )
            }
        }

        val taskNode = compose.onNodeWithText("移回待安排")
        val taskBounds = taskNode.fetchSemanticsNode().boundsInRoot
        val shelfBounds = compose.onNodeWithText("待安排").fetchSemanticsNode().boundsInRoot
        val delta = Offset(0f, shelfBounds.center.y - taskBounds.center.y)

        taskNode.performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 150L)
            moveBy(delta)
            up()
        }

        compose.runOnIdle {
            assertEquals(task.id, movedId)
            assertNull(movedDue)
            assertEquals(work.id, movedCategory)
        }
    }
}
