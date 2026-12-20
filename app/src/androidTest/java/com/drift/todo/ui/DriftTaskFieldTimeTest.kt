package com.drift.todo.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.drift.todo.domain.Category
import com.drift.todo.domain.TaskItem
import com.drift.todo.ui.field.DriftTaskField
import com.drift.todo.ui.theme.DriftTheme
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DriftTaskFieldTimeTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone: ZoneId = ZoneId.systemDefault()
    private val work = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0)

    @Test
    fun wholeDayTask_showsTheDayWithoutInventingAClockTime() {
        val today = LocalDate.now(zone)
        val allDay = TaskItem(
            id = "all-day",
            title = "体检",
            categoryId = work.id,
            dueDay = today.toEpochDay(),
            isAllDay = true,
            createdAt = 1L,
            updatedAt = 1L,
        )
        val timed = TaskItem(
            id = "timed",
            title = "晨会",
            categoryId = work.id,
            dueAt = today.atTime(9, 30).atZone(zone).toInstant().toEpochMilli(),
            createdAt = 1L,
            updatedAt = 1L,
        )

        compose.setContent {
            DriftTheme {
                DriftTaskField(
                    tasks = listOf(allDay, timed),
                    categories = listOf(work),
                    onTaskClick = {},
                    onCreateAt = { _, _ -> },
                    onMoveTask = { _, _, _ -> },
                    onCompleteTask = {},
                )
            }
        }

        compose.onNodeWithContentDescription("整天", substring = true).assertExists()
        compose.onNodeWithContentDescription("09:30", substring = true).assertExists()

        val allDayDescription = compose.onNodeWithContentDescription("体检", substring = true)
            .fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.ContentDescription)
            ?.joinToString(" ")
        assertNotNull(allDayDescription)
        assertTrue(allDayDescription!!.contains("整天"))
        assertFalse("A whole-day task must not print a clock time", allDayDescription.contains(":"))
    }

    @Test
    fun draggingAWholeDayTask_keepsItWholeDayOnTheNewDate() {
        val today = LocalDate.now(zone)
        val tomorrow = today.plusDays(1)
        val allDay = TaskItem(
            id = "all-day-drag",
            title = "搬家",
            categoryId = work.id,
            dueDay = today.toEpochDay(),
            isAllDay = true,
            createdAt = 1L,
            updatedAt = 1L,
        )

        var landedDueAt: Long? = 1L
        var landedDay: Long? = null
        var landedAllDay = false

        compose.setContent {
            DriftTheme {
                DriftTaskField(
                    tasks = listOf(allDay),
                    categories = listOf(work),
                    onTaskClick = {},
                    onCreateAt = { _, _ -> },
                    onMoveTask = { _, landing, _ ->
                        landedDueAt = landing?.dueAt
                        landedDay = landing?.dueDay
                        landedAllDay = landing?.isAllDay == true
                    },
                    onCompleteTask = {},
                )
            }
        }

        val taskNode = compose.onNodeWithContentDescription("搬家", substring = true)
        val taskBounds = taskNode.fetchSemanticsNode().boundsInRoot
        val laneBounds = compose.onNodeWithContentDescription("工作日期轨道的空白处")
            .fetchSemanticsNode().boundsInRoot
        val targetX = laneBounds.right - with(compose.density) { 40.dp.toPx() }
        val delta = Offset(x = targetX - taskBounds.center.x, y = laneBounds.center.y - taskBounds.center.y)

        taskNode.performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 150L)
            moveBy(delta)
            up()
        }

        compose.runOnIdle {
            assertNull("A whole-day task must not gain a clock time", landedDueAt)
            assertNotNull(landedDay)
            assertTrue(landedAllDay)
            assertEquals(
                tomorrow.toEpochDay(),
                landedDay,
            )
        }
    }
}
