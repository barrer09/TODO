package com.drift.todo.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.drift.todo.domain.Category
import com.drift.todo.domain.LandingPoint
import com.drift.todo.domain.LocationBinding
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TimeRules
import com.drift.todo.domain.UpdateRelease
import com.drift.todo.ui.app.BackupChamber
import com.drift.todo.ui.app.CategoryStudio
import com.drift.todo.ui.app.TaskEditor
import com.drift.todo.ui.app.TimeOrbit
import com.drift.todo.ui.app.UpdateChamber
import com.drift.todo.ui.theme.DriftTheme
import com.drift.todo.update.UpdateUiState
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DriftUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun taskEditor_acceptsTitleAndSendsNewTaskToSaveCallback() {
        var saved: TaskItem? = null
        compose.setContent {
            DriftTheme {
                TaskEditor(
                    initial = null,
                    initialDue = null,
                    initialCategory = null,
                    categories = emptyList(),
                    busy = false,
                    onSave = { saved = it },
                    onComplete = {},
                    onDelete = {},
                    onManageCategories = {},
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithText("放入任务场 ↗").apply {
            performScrollTo()
            assertIsNotEnabled()
        }
        compose.onNodeWithContentDescription("这一刻，想做什么？")
            .apply {
                performScrollTo()
                performTextInput("  写 Compose 测试  ")
            }
        clickWhenEnabled("放入任务场 ↗")

        compose.runOnIdle {
            assertEquals("写 Compose 测试", saved?.title)
            assertEquals(Priority.NORMAL, saved?.priority)
        }
    }

    /** After text input the save button may briefly still be disabled; wait for it, then click. */
    private fun clickWhenEnabled(label: String) {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasText(label) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(label).apply {
            performScrollTo()
            performClick()
        }
    }

    @Test
    fun categoryStudio_editsCategoryAndExplainsDeletionWithoutDeletingOnCancel() {
        val category = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈")
        val task = TaskItem(
            id = "task-1", title = "准备报告", categoryId = category.id,
            createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis(),
        )
        var saved: Category? = null
        var deletedId: String? = null
        compose.setContent {
            DriftTheme {
                CategoryStudio(
                    categories = listOf(category),
                    tasks = listOf(task),
                    busy = false,
                    onSelect = { _, _ -> },
                    onSave = { value, _ -> saved = value },
                    onDelete = { id, _ -> deletedId = id },
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithContentDescription("编辑工作分类").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithContentDescription("领域名称，例如：健身")
            .apply {
                performScrollTo()
                performTextClearance()
                performTextInput("项目")
            }
        clickWhenEnabled("保存领域")
        compose.runOnIdle {
            assertEquals(category.id, saved?.id)
            assertEquals("项目", saved?.name)
        }

        // Restore the edit form to the original category so its deletion count is explicit.
        compose.onNodeWithContentDescription("编辑工作分类").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithText("删除这个领域").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithText(
            "这个领域中的 1 个任务将移入「未分类」。任务内容不会被删除。",
        ).assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle { assertNull(deletedId) }

        compose.onNodeWithText("删除这个领域").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithText("仅删除领域").apply {
            performScrollTo()
            performClick()
        }
        compose.runOnIdle { assertEquals(category.id, deletedId) }
    }

    @Test
    fun timeOrbit_selectsDateAndTimeAndReturnsLocalInstant() {
        val zone = ZoneId.systemDefault()
        val startingDate = LocalDate.of(2025, 3, 15)
        val initial = startingDate.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        var chosen: LandingPoint? = null
        compose.setContent {
            DriftTheme {
                TimeOrbit(current = initial, onChoose = { chosen = it }, onDismiss = {})
            }
        }

        compose.onNodeWithContentDescription("下个月").performClick()
        compose.onNodeWithText("2025 / 04").apply {
            performScrollTo()
            assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("2025年4月17日").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithContentDescription("时间 HH:mm，例如 18:30")
            .apply {
                performScrollTo()
                performTextClearance()
                performTextInput("09:45")
            }
        clickWhenEnabled("确定时间落点 ↗")

        val expected = LocalDate.of(2025, 4, 17).atTime(LocalTime.of(9, 45))
            .atZone(zone).toInstant().toEpochMilli()
        compose.runOnIdle {
            assertEquals(expected, chosen?.dueAt)
            assertEquals(LocalDate.of(2025, 4, 17).toEpochDay(), chosen?.dueDay)
            assertFalse(chosen?.isAllDay ?: true)
        }
    }

    @Test
    fun taskEditor_editingUnscheduledTaskDoesNotInheritCreateDefaults() {
        val initial = TaskItem(id = "existing", title = "待安排", createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis())
        val category = Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈")
        var saved: TaskItem? = null
        compose.setContent {
            DriftTheme {
                TaskEditor(
                    initial = initial,
                    initialDue = 123_000L,
                    initialCategory = category.id,
                    categories = listOf(category),
                    busy = false,
                    onSave = { saved = it },
                    onComplete = {},
                    onDelete = {},
                    onManageCategories = {},
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithText("保存这条轨迹 ↗").apply {
            performScrollTo()
            performClick()
        }

        compose.runOnIdle {
            assertEquals(initial.id, saved?.id)
            assertEquals(initial.createdAt, saved?.createdAt)
            assertNull(saved?.dueAt)
            assertNull(saved?.categoryId)
        }
    }

    @Test
    fun taskEditor_completingTaskSendsEditedTitleAndNotesWithoutAnExtraSave() {
        val initial = TaskItem(
            id = "complete-draft",
            title = "原来的标题",
            notes = "原来的备注",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
        )
        var saved: TaskItem? = null
        var completed: TaskItem? = null
        compose.setContent {
            DriftTheme {
                TaskEditor(
                    initial = initial,
                    initialDue = null,
                    initialCategory = null,
                    categories = emptyList(),
                    busy = false,
                    onSave = { saved = it },
                    onComplete = { completed = it },
                    onDelete = {},
                    onManageCategories = {},
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithContentDescription("这一刻，想做什么？").apply {
            performScrollTo()
            performTextClearance()
            performTextInput("  修改后的标题  ")
        }
        compose.onNodeWithContentDescription("为这件事留下一点线索…").apply {
            performScrollTo()
            performTextClearance()
            performTextInput("完成前修改的备注")
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasContentDescription("✓ 已完成") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("✓ 已完成").apply {
            performScrollTo()
            performClick()
        }

        compose.runOnIdle {
            assertNull("无需先点击保存按钮", saved)
            assertEquals(initial.id, completed?.id)
            assertEquals(initial.createdAt, completed?.createdAt)
            assertEquals("修改后的标题", completed?.title)
            assertEquals("完成前修改的备注", completed?.notes)
        }
    }

    @Test
    fun taskEditor_restoresUnsavedTitleAcrossSavedStateRecreation() {
        val restoration = StateRestorationTester(compose)
        var saved: TaskItem? = null
        restoration.setContent {
            DriftTheme {
                TaskEditor(
                    initial = null,
                    initialDue = null,
                    initialCategory = null,
                    categories = emptyList(),
                    busy = false,
                    onSave = { saved = it },
                    onComplete = {},
                    onDelete = {},
                    onManageCategories = {},
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithContentDescription("这一刻，想做什么？").performTextInput("尚未保存的草稿")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithContentDescription("这一刻，想做什么？").assertTextEquals("尚未保存的草稿")
        clickWhenEnabled("放入任务场 ↗")

        compose.runOnIdle { assertEquals("尚未保存的草稿", saved?.title) }
    }

    @Test
    fun categoryStudio_collapsedInvalidManualCoordinates_blocksSaveAndReopensInputs() {
        val category = Category(
            id = "work",
            name = "公司",
            color = 0xFF8587FFL,
            symbol = "◈",
            latitude = 31.2304,
            longitude = 121.4737,
            locationLabel = "张江",
        )
        var saved: Category? = null
        compose.setContent {
            DriftTheme {
                CategoryStudio(
                    categories = listOf(category),
                    tasks = emptyList(),
                    busy = false,
                    onSelect = { _, _ -> },
                    onSave = { value, _ -> saved = value },
                    onDelete = { _, _ -> },
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithContentDescription("编辑公司分类").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithText("手动坐标").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithContentDescription("纬度 -90~90").apply {
            performScrollTo()
            performTextClearance()
            performTextInput("999")
        }
        compose.onNodeWithText("收起坐标").apply {
            performScrollTo()
            performClick()
        }
        clickWhenEnabled("保存领域")

        compose.runOnIdle { assertNull(saved) }
        compose.onNodeWithText("请输入有效坐标（纬度 -90~90，经度 -180~180）").apply {
            performScrollTo()
            assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("纬度 -90~90").apply {
            performScrollTo()
            assertIsDisplayed()
        }
    }

    @Test
    fun categoryStudio_clearingManualCoordinates_clearsSavedLocation() {
        val category = Category(
            id = "work",
            name = "公司",
            color = 0xFF8587FFL,
            symbol = "◈",
            latitude = 31.2304,
            longitude = 121.4737,
            locationLabel = "张江",
        )
        var saved: Category? = null
        compose.setContent {
            DriftTheme {
                CategoryStudio(
                    categories = listOf(category),
                    tasks = emptyList(),
                    busy = false,
                    onSelect = { _, _ -> },
                    onSave = { value, _ -> saved = value },
                    onDelete = { _, _ -> },
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithContentDescription("编辑公司分类").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithText("手动坐标").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithContentDescription("纬度 -90~90").apply {
            performScrollTo()
            performTextClearance()
        }
        compose.onNodeWithContentDescription("经度 -180~180").apply {
            performScrollTo()
            performTextClearance()
        }
        clickWhenEnabled("保存领域")

        compose.runOnIdle {
            assertNotNull(saved)
            assertNull(saved?.latitude)
            assertNull(saved?.longitude)
            assertNull(saved?.locationLabel)
        }
    }

    @Test
    fun timeOrbit_acceptsSingleDigitHourAndFullWidthColon() {
        val zone = ZoneId.systemDefault()
        val startingDate = LocalDate.of(2025, 3, 15)
        val initial = startingDate.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        var chosen: LandingPoint? = null
        compose.setContent {
            DriftTheme {
                TimeOrbit(current = initial, onChoose = { chosen = it }, onDismiss = {})
            }
        }

        compose.onNodeWithContentDescription("时间 HH:mm，例如 18:30").apply {
            performScrollTo()
            performTextClearance()
            performTextInput("9：05")
        }
        clickWhenEnabled("确定时间落点 ↗")

        val expected = LocalDate.of(2025, 3, 15).atTime(LocalTime.of(9, 5))
            .atZone(zone).toInstant().toEpochMilli()
        compose.runOnIdle { assertEquals(expected, chosen?.dueAt) }
    }

    @Test
    fun taskEditor_wholeDayLandingSavesTheDayWithoutAClock() {
        var saved: TaskItem? = null
        compose.setContent {
            DriftTheme {
                TaskEditor(
                    initial = null,
                    initialDue = null,
                    initialCategory = null,
                    categories = emptyList(),
                    busy = false,
                    onSave = { saved = it },
                    onComplete = {},
                    onDelete = {},
                    onManageCategories = {},
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithContentDescription("这一刻，想做什么？").performTextInput("体检")
        compose.onNodeWithText("还未安排时间").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithText("整天 · 只落到某一天").apply {
            performScrollTo()
            performClick()
        }
        clickWhenEnabled("确定时间落点 ↗")
        clickWhenEnabled("放入任务场 ↗")

        compose.runOnIdle {
            val task = saved
            assertNotNull(task)
            assertEquals("体检", task?.title)
            assertTrue("整天必须没有具体时刻", task?.dueAt == null)
            assertTrue(task?.isAllDay == true)
            assertNotNull(task?.dueDay)
            assertTrue(TimeRules.dueLabel(task!!).endsWith("整天"))
        }
    }

    @Test
    fun backupChamber_keepsLocationsOffByDefaultAndSendsTheChoiceToTheExporter() {
        var exported: Boolean? = null
        var imported = 0
        compose.setContent {
            DriftTheme {
                BackupChamber(
                    taskCount = 3,
                    categoryCount = 2,
                    busy = false,
                    status = null,
                    statusIsError = false,
                    onExport = { exported = it },
                    onImport = { imported++ },
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithText("CARGO HOLD / 备份与迁移").assertIsDisplayed()
        compose.onNodeWithText("现在有 3 件任务、2 个分类。回收站里的任务不进备份。").assertIsDisplayed()
        compose.onNodeWithContentDescription("包含分类坐标").assertIsOff()

        compose.onNodeWithContentDescription("导出为 JSON 文件").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(false, exported) }

        compose.onNodeWithContentDescription("包含分类坐标").performScrollTo().performClick()
        compose.onNodeWithContentDescription("包含分类坐标").assertIsOn()
        compose.onNodeWithContentDescription("导出为 JSON 文件").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(true, exported) }

        compose.onNodeWithContentDescription("从 JSON 文件导入").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, imported) }
    }

    @Test
    fun backupChamber_showsTheImportReportTextAsItWasGiven() {
        compose.setContent {
            DriftTheme {
                BackupChamber(
                    taskCount = 1,
                    categoryCount = 1,
                    busy = false,
                    status = "导入完成：任务新增 0 件、更新 0 件、跳过 1 件；分类新增 0 个、更新 0 个、沿用同名 0 个。 跳过的任务：旧任务",
                    statusIsError = false,
                    onExport = {},
                    onImport = {},
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithText("导入完成：任务新增 0 件、更新 0 件、跳过 1 件；分类新增 0 个、更新 0 个、沿用同名 0 个。 跳过的任务：旧任务")
            .assertIsDisplayed()
    }

    @Test
    fun updateChamber_manualCheckAndDownloadAndInstallStatesWorkEndToEnd() {
        val sampleRelease = UpdateRelease(
            tagName = "v0.2.0",
            versionName = "0.2.0",
            title = "DRIFT 0.2.0",
            notes = "新增在线更新与性能优化",
            htmlUrl = "https://github.com/barrer09/TODO/releases/tag/v0.2.0",
            apkName = "drift-0.2.0.apk",
            apkDownloadUrl = "https://github.com/barrer09/TODO/releases/download/v0.2.0/drift-0.2.0.apk",
            apkSizeBytes = 1_200_000L,
            expectedSha256 = "a".repeat(64),
            checksumAssetUrl = null,
            publishedAt = "2026-12-29T12:00:00Z",
            isPrerelease = false,
        )
        var uiState by mutableStateOf<UpdateUiState>(UpdateUiState.Idle)
        var canInstall by mutableStateOf(false)
        var checked = 0
        var downloadedRelease: UpdateRelease? = null
        var openedPerm = 0
        var installedFile: File? = null

        compose.setContent {
            DriftTheme {
                UpdateChamber(
                    currentVersionLabel = "v0.1.0-beta.4 (vc4)",
                    state = uiState,
                    canInstallPackages = canInstall,
                    onCheck = { checked++ },
                    onDownload = { downloadedRelease = it },
                    onCancelDownload = {},
                    onInstall = { installedFile = it },
                    onOpenInstallPermission = { openedPerm++ },
                    onOpenBrowser = {},
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithText("UPDATE BAY / 在线更新").assertIsDisplayed()
        compose.onNodeWithContentDescription("检查 GitHub Releases 新版本").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, checked) }

        compose.runOnIdle { uiState = UpdateUiState.Available(sampleRelease) }
        compose.onNodeWithText("发现新版本：v0.2.0").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("新增在线更新与性能优化").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("下载新版本安装包 drift-0.2.0.apk").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("v0.2.0", downloadedRelease?.tagName) }

        val fakeApk = File("/tmp/drift-0.2.0.apk")
        compose.runOnIdle {
            uiState = UpdateUiState.ReadyToInstall(
                release = sampleRelease,
                apkFile = fakeApk,
                actualSha256 = "a".repeat(64),
                sha256Verified = true,
            )
        }
        compose.onNodeWithText("安装包下载完成，SHA-256 校验通过。").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("前往系统设置开启安装未知应用权限").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, openedPerm) }

        compose.runOnIdle { canInstall = true }
        compose.onNodeWithContentDescription("调用系统安装器安装更新").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(fakeApk, installedFile) }
    }

    @Test
    fun taskEditor_savingPassivelyDriftedTaskWithNewDeadlineDoesNotLockIntoManualFog() {
        val thirtyDaysAgo = System.currentTimeMillis() - 30L * 24L * 60L * 60L * 1000L
        val drifted = TaskItem(
            id = "drifted-1",
            title = "自然沉雾任务",
            createdAt = thirtyDaysAgo,
            updatedAt = thirtyDaysAgo,
            isFog = false,
        )
        var saved: TaskItem? = null
        compose.setContent {
            DriftTheme(darkTheme = false) {
                TaskEditor(
                    initial = drifted,
                    initialDue = null,
                    initialCategory = null,
                    categories = emptyList(),
                    busy = false,
                    onSave = { saved = it },
                    onComplete = {},
                    onDelete = {},
                    onManageCategories = {},
                    onDismiss = {},
                )
            }
        }

        // Add a whole-day landing point and save without toggling the fog button.
        compose.onNodeWithText("还未安排时间").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithText("整天 · 只落到某一天").apply {
            performScrollTo()
            performClick()
        }
        clickWhenEnabled("确定时间落点 ↗")
        clickWhenEnabled("保存这条轨迹 ↗")

        compose.runOnIdle {
            assertNotNull(saved)
            assertFalse("Passively drifted task must not be locked into manual isFog=true", saved!!.isFog)
            assertTrue(saved!!.isAllDay)
        }
    }

    @Test
    fun categoryStudio_editsAndClearsUncategorizedLocation() {
        var uncatLocation by mutableStateOf<LocationBinding?>(null)
        var saveCalls = 0
        var selectedUncategorized = false
        compose.setContent {
            DriftTheme {
                CategoryStudio(
                    categories = emptyList(),
                    tasks = listOf(
                        TaskItem(id = "u1", title = "随手记的事", createdAt = 1L, updatedAt = 1L),
                    ),
                    busy = false,
                    uncategorizedLocation = uncatLocation,
                    onSelect = { id, uncategorized ->
                        if (id == null && uncategorized) selectedUncategorized = true
                    },
                    onSave = { _, _ -> },
                    onSaveUncategorizedLocation = { binding, reset ->
                        saveCalls++
                        uncatLocation = binding
                        reset()
                    },
                    onDelete = { _, _ -> },
                    onDismiss = {},
                )
            }
        }

        // Duplicate top button "○ 未分类" was removed in favor of the counted "◇ 随手记 · N" row.
        compose.onNodeWithText("○ 未分类").assertDoesNotExist()
        compose.onNodeWithText("◇ 随手记 · 1").apply {
            performScrollTo()
            performClick()
        }
        compose.runOnIdle { assertTrue(selectedUncategorized) }

        compose.onNodeWithContentDescription("编辑随手记定位").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithText("编辑「随手记」定位").apply {
            performScrollTo()
            assertIsDisplayed()
        }
        compose.onNodeWithText("手动坐标").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithContentDescription("纬度 -90~90").apply {
            performScrollTo()
            performTextInput("31.2304")
        }
        compose.onNodeWithContentDescription("经度 -180~180").apply {
            performScrollTo()
            performTextInput("121.4737")
        }
        compose.onNodeWithContentDescription("位置名称（可选，如：公司 / 家）").apply {
            performScrollTo()
            performTextInput("家里")
        }
        clickWhenEnabled("保存定位")

        compose.runOnIdle {
            assertEquals(1, saveCalls)
            assertEquals(LocationBinding(31.2304, 121.4737, "家里"), uncatLocation)
        }
        compose.onNodeWithText("📍 家里").apply {
            performScrollTo()
            assertIsDisplayed()
        }

        compose.onNodeWithContentDescription("编辑随手记定位").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithContentDescription("清除领域定位").apply {
            performScrollTo()
            performClick()
        }
        clickWhenEnabled("保存定位")

        compose.runOnIdle {
            assertEquals(2, saveCalls)
            assertNull(uncatLocation)
        }
    }

    @Test
    fun categoryStudio_uncategorizedLocationInvalidCoordinatesBlockSaveAndReopenInputs() {
        var saveCalls = 0
        compose.setContent {
            DriftTheme {
                CategoryStudio(
                    categories = emptyList(),
                    tasks = emptyList(),
                    busy = false,
                    onSelect = { _, _ -> },
                    onSave = { _, _ -> },
                    onSaveUncategorizedLocation = { _, _ -> saveCalls++ },
                    onDelete = { _, _ -> },
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithContentDescription("编辑随手记定位").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithText("手动坐标").apply {
            performScrollTo()
            performClick()
        }
        compose.onNodeWithContentDescription("纬度 -90~90").apply {
            performScrollTo()
            performTextInput("999")
        }
        compose.onNodeWithText("收起坐标").apply {
            performScrollTo()
            performClick()
        }
        clickWhenEnabled("保存定位")

        compose.runOnIdle { assertEquals(0, saveCalls) }
        compose.onNodeWithText("请输入有效坐标（纬度 -90~90，经度 -180~180）").apply {
            performScrollTo()
            assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("纬度 -90~90").apply {
            performScrollTo()
            assertIsDisplayed()
        }
    }
}
