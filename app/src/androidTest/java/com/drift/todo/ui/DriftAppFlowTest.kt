package com.drift.todo.ui

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import com.drift.todo.MainActivity
import com.drift.todo.ui.field.DriftMotionConfig
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Uses the production activity, application, ViewModel, and Room repository.
 * A unique search token isolates this test's task without clearing or relying on existing data.
 */
class DriftAppFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private var savedReduceMotion: Boolean = false
    private var savedThemeMode: String? = null

    @Before
    fun pauseAmbientDriftForEspresso() {
        DriftMotionConfig.enabled = false
        val prefs = compose.activity.getSharedPreferences("drift_preferences", Context.MODE_PRIVATE)
        savedReduceMotion = prefs.getBoolean("reduce_motion", false)
        savedThemeMode = prefs.getString("theme_mode", null)
    }

    @After
    fun restoreAmbientDrift() {
        val prefs = compose.activity.getSharedPreferences("drift_preferences", Context.MODE_PRIVATE)
        prefs.edit().apply {
            putBoolean("reduce_motion", savedReduceMotion)
            if (savedThemeMode != null) putString("theme_mode", savedThemeMode) else remove("theme_mode")
        }.apply()
        DriftMotionConfig.enabled = true
    }

    @Test
    fun createEditCompleteReopenDeleteAndUndoThroughAccessibleControls() {
        val token = "ui-flow-${UUID.randomUUID().toString().take(12)}"
        val originalTitle = "$token 新建"
        val editedTitle = "$token 已编辑"
        val editedNotes = "$token 完成前修改的备注"

        waitFor(hasContentDescription("新建任务") and isEnabled())
        setStatus("OPEN")
        compose.onNodeWithContentDescription("新建任务").performClick()
        replaceInput(TitleHint, originalTitle)
        clickScrollable("放入任务场 ↗")
        waitForEditorToClose()

        compose.onNodeWithContentDescription("搜索任务").performClick()
        replaceInput("搜索标题或备注", token)
        openTaskFromClearView(originalTitle, completed = false)
        replaceInput(TitleHint, editedTitle)
        replaceInput(NotesHint, editedNotes)
        clickScrollable("✓ 已完成")
        waitForEditorToClose()

        setStatus("DONE")
        openTaskFromClearView(editedTitle, completed = true)
        assertEditorContains(editedTitle, editedNotes)
        clickScrollable("重新开启")
        waitForEditorToClose()

        setStatus("OPEN")
        openTaskFromClearView(editedTitle, completed = false)
        assertEditorContains(editedTitle, editedNotes)
        deleteCurrentTask(editedTitle)

        waitFor(hasContentDescription("撤销") and isEnabled())
        compose.onNodeWithContentDescription("打开可线性浏览的任务视图").performClick()
        waitFor(hasText("暂无匹配任务。"))
        compose.onNodeWithText("暂无匹配任务。").assertIsDisplayed()
        compose.onNodeWithContentDescription("关闭STRUCTURE / 列表视图").performClick()
        compose.onNodeWithContentDescription("撤销").performClick()
        waitFor(hasText("任务已找回"))

        openTaskFromClearView(editedTitle, completed = false)
        assertEditorContains(editedTitle, editedNotes)

        // Clean up only the unique task created above; do not reset or inspect other users' data.
        deleteCurrentTask(editedTitle)
        waitFor(hasContentDescription("关闭消息"))
        compose.onNodeWithContentDescription("关闭消息").performClick()
    }

    @Test
    fun levelTwoSurvivesActivityRecreationAndBackReturnsToLevelOne() {
        waitFor(hasContentDescription("随手记", substring = true))
        compose.onNodeWithContentDescription("随手记", substring = true).performClick()
        waitFor(hasText("分类内事项"))
        compose.onNodeWithText("分类内事项").assertIsDisplayed()

        compose.activityRule.scenario.recreate()
        waitFor(hasText("分类内事项"))
        compose.onNodeWithText("分类内事项").assertIsDisplayed()

        Espresso.pressBack()
        waitFor(hasText("分类星环"))
        compose.onNodeWithText("分类星环").assertIsDisplayed()
    }

    @Test
    fun reduceMotionSwitchIsVisibleInHelpAndRemembersItsChoice() {
        val prefs = compose.activity.getSharedPreferences("drift_preferences", Context.MODE_PRIVATE)
        compose.onNodeWithContentDescription("使用指引").performClick()
        waitFor(hasContentDescription("减少动效"))
        compose.onNodeWithContentDescription("减少动效").assertIsOff()
        compose.onNodeWithContentDescription("减少动效").performClick()
        compose.onNodeWithContentDescription("减少动效").assertIsOn()
        compose.runOnIdle { assertTrue(prefs.getBoolean("reduce_motion", false)) }

        compose.onNodeWithContentDescription("关闭FLIGHT MANUAL / 使用指引").performClick()
        compose.onNodeWithContentDescription("使用指引").performClick()
        waitFor(hasContentDescription("减少动效"))
        compose.onNodeWithContentDescription("减少动效").assertIsOn()
        compose.onNodeWithContentDescription("减少动效").performClick()
        compose.onNodeWithContentDescription("减少动效").assertIsOff()
        compose.onNodeWithContentDescription("关闭FLIGHT MANUAL / 使用指引").performClick()
        compose.runOnIdle { assertFalse(prefs.getBoolean("reduce_motion", false)) }
    }

    @Test
    fun appearanceModeSwitchIsVisibleInHelpAndPersistsLightDarkSystem() {
        val prefs = compose.activity.getSharedPreferences("drift_preferences", Context.MODE_PRIVATE)
        compose.onNodeWithContentDescription("使用指引").performClick()
        waitFor(hasContentDescription("外观模式：白天"))

        compose.onNodeWithContentDescription("外观模式：白天").performClick()
        compose.runOnIdle { assertEquals("LIGHT", prefs.getString("theme_mode", null)) }

        compose.onNodeWithContentDescription("外观模式：暗黑").performClick()
        compose.runOnIdle { assertEquals("DARK", prefs.getString("theme_mode", null)) }

        compose.onNodeWithContentDescription("外观模式：跟随系统").performClick()
        compose.runOnIdle { assertEquals("SYSTEM", prefs.getString("theme_mode", null)) }
        compose.onNodeWithContentDescription("关闭FLIGHT MANUAL / 使用指引").performClick()
    }

    @Test
    fun deletedTaskWaitsInTheTrashPageAndComesBackWithoutTheInMemoryUndo() {
        val token = "trash-${UUID.randomUUID().toString().take(12)}"
        val title = "$token 待删掉"

        waitFor(hasContentDescription("新建任务") and isEnabled())
        setStatus("OPEN")
        compose.onNodeWithContentDescription("新建任务").performClick()
        replaceInput(TitleHint, title)
        clickScrollable("放入任务场 ↗")
        waitForEditorToClose()

        compose.onNodeWithContentDescription("搜索任务").performClick()
        replaceInput("搜索标题或备注", token)
        openTaskFromClearView(title, completed = false)
        deleteCurrentTask(title)
        waitFor(hasContentDescription("撤销") and isEnabled())
        compose.onNodeWithContentDescription("关闭消息").performClick()
        compose.waitUntil(timeoutMillis = TimeoutMillis) {
            compose.onAllNodes(hasContentDescription("撤销")).fetchSemanticsNodes().isEmpty()
        }

        // With the toast gone the only way back is the trash page, which reads the table.
        compose.onNodeWithContentDescription("打开回收站", substring = true).performClick()
        waitFor(hasText("RECOVERY BAY / 回收站"))
        compose.onNodeWithContentDescription("找回 $title").performClick()
        compose.waitUntil(timeoutMillis = TimeoutMillis) {
            compose.onAllNodes(hasContentDescription("找回 $title")).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithContentDescription("关闭RECOVERY BAY / 回收站").performClick()

        openTaskFromClearView(title, completed = false)
        deleteCurrentTask(title)
        waitFor(hasContentDescription("关闭消息"))
        compose.onNodeWithContentDescription("关闭消息").performClick()
    }

    private fun openTaskFromClearView(title: String, completed: Boolean) {
        compose.onNodeWithContentDescription("打开可线性浏览的任务视图").performClick()
        val status = if (completed) "已完成" else "未完成"
        val inStructurePage = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.IsDialog))
        val task = hasContentDescription(title) and inStructurePage and
            SemanticsMatcher("state contains $status") { node ->
                node.config.getOrNull(SemanticsProperties.StateDescription)?.contains("，$status，") == true
            }
        waitFor(task)
        compose.onNode(task).apply {
            performScrollTo()
            performClick()
        }
        waitFor(hasContentDescription(TitleHint))
    }

    private fun assertEditorContains(title: String, notes: String) {
        compose.onNodeWithContentDescription(TitleHint).apply {
            performScrollTo()
            assertTextEquals(title)
        }
        compose.onNodeWithContentDescription(NotesHint).apply {
            performScrollTo()
            assertTextEquals(notes)
        }
    }

    private fun deleteCurrentTask(title: String) {
        clickScrollable("移出任务场")
        compose.onNodeWithText("将删除「$title」。它会进入回收站保留 30 天，可随时找回。").apply {
            performScrollTo()
            assertIsDisplayed()
        }
        clickScrollable("删除任务")
        waitForEditorToClose()
    }

    private fun replaceInput(description: String, value: String) {
        compose.onNodeWithContentDescription(description).apply {
            if (description != "搜索标题或备注") performScrollTo()
            performTextClearance()
            performTextInput(value)
        }
    }

    private fun clickScrollable(description: String) {
        // A save button can still be exiting its text-input state for a moment; wait for it
        // to be enabled before clicking, otherwise the click is silently swallowed.
        compose.waitUntil(timeoutMillis = TimeoutMillis) {
            compose.onAllNodes(hasContentDescription(description) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(description).apply {
            performScrollTo()
            performClick()
        }
    }

    private fun setStatus(target: String) {
        val label = when (target) {
            "OPEN" -> "待办"
            "DONE" -> "已完成"
            else -> "全部"
        }
        if (compose.onAllNodes(hasContentDescription("切换任务状态：当前$label")).fetchSemanticsNodes().isNotEmpty()) return
        compose.onNodeWithContentDescription("切换到$label").performClick()
        waitFor(hasContentDescription("切换任务状态：当前$label"))
    }

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntil(timeoutMillis = TimeoutMillis) {
            compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForEditorToClose() {
        compose.waitUntil(timeoutMillis = TimeoutMillis) {
            compose.onAllNodes(hasContentDescription(TitleHint)).fetchSemanticsNodes().isEmpty()
        }
    }

    private companion object {
        const val TitleHint = "这一刻，想做什么？"
        const val NotesHint = "为这件事留下一点线索…"
        const val TimeoutMillis = 20_000L
    }
}
