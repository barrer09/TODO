package com.drift.todo.presentation

import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import com.drift.todo.data.DriftBackup
import com.drift.todo.data.DriftStore
import com.drift.todo.data.ImportReport
import com.drift.todo.domain.Category
import com.drift.todo.domain.LocationBinding
import com.drift.todo.domain.LocationRules
import com.drift.todo.domain.LocationSnapshot
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TrashedTask
import com.drift.todo.domain.UncategorizedTerritory
import com.drift.todo.domain.UpdateRelease
import com.drift.todo.location.LocationTracker
import com.drift.todo.update.AppUpdater
import com.drift.todo.update.CurrentAppVersion
import com.drift.todo.update.UpdateCheckResult
import com.drift.todo.update.UpdateDownloadResult
import com.drift.todo.update.UpdateUiState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DriftViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun validationErrorsClearStaleUndoStateAndUndoSurvivesRestoreFailure() = runTest(dispatcher) {
        val store = FakeDriftStore()
        val task = TaskItem(id = "t1", title = "测试任务", createdAt = 1L, updatedAt = 1L)
        store.tasksFlow.value = listOf(task)
        val vm = DriftViewModel(store, FakeLocationTracker(), FakeAppUpdater(), SavedStateHandle())
        val collectJob = backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()

        vm.deleteTask(task)
        advanceUntilIdle()
        assertTrue("Delete should offer Undo", vm.state.value.canUndo)

        // If restoreDeleted throws, Undo must stay available instead of disappearing prematurely.
        store.failRestore = true
        vm.undoDelete()
        advanceUntilIdle()
        assertTrue("Restore failure must preserve canUndo", vm.state.value.canUndo)
        assertTrue(vm.state.value.error)

        // A blank-title validation error must clear the unrelated deletedId/canUndo button.
        vm.saveTask(task.copy(title = "   "))
        advanceUntilIdle()
        assertFalse("Validation error must not show stale Undo button", vm.state.value.canUndo)
        assertTrue(vm.state.value.error)

        collectJob.cancel()
    }

    @Test
    fun dbFlowErrorDoesNotFreezeDismissMessage() = runTest(dispatcher) {
        val store = FakeDriftStore(failTasksFlow = true)
        val vm = DriftViewModel(store, FakeLocationTracker(), FakeAppUpdater(), SavedStateHandle())
        val collectJob = backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()

        assertTrue(vm.state.value.error)
        assertEquals("本地数据库无法读取，请重启应用后重试。", vm.state.value.message)

        vm.dismissMessage()
        advanceUntilIdle()
        assertNull("Dismiss must still clear the error banner after DB stream failure", vm.state.value.message)
        assertFalse(vm.state.value.error)

        collectJob.cancel()
    }

    @Test
    fun checkForUpdateTransitionsSynchronouslyAndReusesCachedVerifiedApk() = runTest(dispatcher) {
        val release = UpdateRelease(
            tagName = "v0.2.0",
            versionName = "0.2.0",
            title = "DRIFT 0.2.0",
            notes = "修复",
            htmlUrl = "https://github.com/barrer09/TODO/releases/tag/v0.2.0",
            apkName = "drift-0.2.0.apk",
            apkDownloadUrl = "https://github.com/barrer09/TODO/releases/download/v0.2.0/drift-0.2.0.apk",
            apkSizeBytes = 1000L,
            expectedSha256 = "a".repeat(64),
            checksumAssetUrl = null,
            publishedAt = null,
            isPrerelease = false,
        )
        val fakeApk = File("drift-0.2.0.apk")
        val updater = FakeAppUpdater(
            checkResult = UpdateCheckResult.Available(release),
            cachedApk = UpdateDownloadResult.Ready(release, fakeApk, "a".repeat(64), true),
        )
        val vm = DriftViewModel(FakeDriftStore(), FakeLocationTracker(), updater, SavedStateHandle())
        advanceUntilIdle()

        vm.checkForUpdate()
        assertEquals(UpdateUiState.Checking, vm.updateState.value)

        advanceUntilIdle()
        val ready = vm.updateState.value as? UpdateUiState.ReadyToInstall
        assertNotNull("Cached verified APK should skip re-download", ready)
        assertEquals(fakeApk, ready?.apkFile)
        assertTrue(updater.clearedCache)
    }

    @Test
    fun requestLocationEmitsTargetTaggedEventAndConsumesCleanly() = runTest(dispatcher) {
        val snapshot = LocationSnapshot(31.23, 121.47, 1000L, "上海")
        val tracker = FakeLocationTracker(fetchResult = Result.success(snapshot))
        val vm = DriftViewModel(FakeDriftStore(), tracker, FakeAppUpdater(), SavedStateHandle())
        advanceUntilIdle()

        vm.requestLocationForCategory("cat-work")
        advanceUntilIdle()

        val event = vm.locationPick.value
        assertNotNull(event)
        assertEquals("cat-work", event?.targetCategoryId)
        assertEquals(snapshot, event?.snapshot)

        vm.consumeLocationPick(event!!.requestId)
        assertNull(vm.locationPick.value)
    }

    @Test
    fun nearestMatchAndLaunchCategoryIdSupportUncategorizedLocation() = runTest(dispatcher) {
        val store = FakeDriftStore()
        val tracker = FakeLocationTracker()
        val vm = DriftViewModel(store, tracker, FakeAppUpdater(), SavedStateHandle())
        val collectJob = backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()

        val binding = LocationBinding(31.2304, 121.4737, "随手记地点")
        vm.saveUncategorizedLocation(binding)
        tracker.locationFlow.value = LocationSnapshot(31.2310, 121.4737, 1000L, "附近")
        advanceUntilIdle()

        assertEquals(binding, vm.state.value.uncategorizedLocation)
        assertEquals(UncategorizedTerritory.KEY, vm.state.value.nearestMatch?.id)
        assertEquals(UncategorizedTerritory.NAME, vm.state.value.nearestMatch?.name)
        assertTrue(vm.state.value.nearestMatch?.isUncategorized == true)
        assertNull("saveUncategorizedLocation marks launch navigation handled", vm.state.value.launchCategoryId)

        val freshVm = DriftViewModel(store, tracker, FakeAppUpdater(), SavedStateHandle())
        val freshJob = backgroundScope.launch { freshVm.state.collect {} }
        advanceUntilIdle()
        assertEquals(UncategorizedTerritory.KEY, freshVm.state.value.launchCategoryId)

        // Saving invalid coordinates reports an error and leaves the existing binding intact.
        vm.saveUncategorizedLocation(LocationBinding(95.0, 121.4737, "越界"))
        advanceUntilIdle()
        assertTrue(vm.state.value.error)
        assertEquals(binding, vm.state.value.uncategorizedLocation)

        freshJob.cancel()
        collectJob.cancel()
    }

    private class FakeDriftStore(
        private val failTasksFlow: Boolean = false,
    ) : DriftStore {
        val tasksFlow = MutableStateFlow<List<TaskItem>>(emptyList())
        val categoriesFlow = MutableStateFlow<List<Category>>(emptyList())
        val trashFlow = MutableStateFlow<List<TrashedTask>>(emptyList())
        val uncategorizedLocationFlow = MutableStateFlow<LocationBinding?>(null)
        var failRestore = false

        override val tasks: Flow<List<TaskItem>> = if (failTasksFlow) {
            flow { throw IllegalStateException("disk corrupt") }
        } else {
            tasksFlow
        }
        override val categories: Flow<List<Category>> = categoriesFlow
        override val trash: Flow<List<TrashedTask>> = trashFlow
        override val uncategorizedLocation: Flow<LocationBinding?> = uncategorizedLocationFlow

        override suspend fun initialize() = Unit
        override suspend fun saveTask(task: TaskItem) {
            tasksFlow.value = tasksFlow.value.filterNot { it.id == task.id } + task
        }

        override suspend fun deleteTask(id: String, now: Long) {
            val victim = tasksFlow.value.firstOrNull { it.id == id } ?: return
            tasksFlow.value = tasksFlow.value.filterNot { it.id == id }
            trashFlow.value = trashFlow.value + TrashedTask(victim, now)
        }

        override suspend fun restoreDeleted(id: String): Boolean {
            if (failRestore) throw IllegalStateException("restore io error")
            val entry = trashFlow.value.firstOrNull { it.task.id == id } ?: return false
            trashFlow.value = trashFlow.value.filterNot { it.task.id == id }
            tasksFlow.value = tasksFlow.value + entry.task
            return true
        }

        override suspend fun setCompleted(id: String, completed: Boolean, now: Long) = Unit
        override suspend fun setPriority(id: String, priority: Priority, now: Long) = Unit
        override suspend fun setFog(id: String, fog: Boolean, now: Long): Boolean = true
        override suspend fun saveCategory(category: Category) {
            categoriesFlow.value = categoriesFlow.value.filterNot { it.id == category.id } + category
        }

        override suspend fun deleteCategory(id: String) {
            categoriesFlow.value = categoriesFlow.value.filterNot { it.id == id }
        }

        override suspend fun saveUncategorizedLocation(location: LocationBinding?) {
            uncategorizedLocationFlow.value = location?.let(LocationRules::validateLocationBinding)
        }

        override suspend fun exportBackup(includeLocations: Boolean, now: Long): DriftBackup =
            DriftBackup(now, includeLocations, categoriesFlow.value, tasksFlow.value, uncategorizedLocationFlow.value)

        override suspend fun importBackup(backup: DriftBackup): ImportReport = ImportReport()
    }

    private class FakeLocationTracker(
        private val fetchResult: Result<LocationSnapshot> = Result.failure(IllegalStateException("no fix")),
    ) : LocationTracker {
        val locationFlow = MutableStateFlow<LocationSnapshot?>(null)
        override val location: StateFlow<LocationSnapshot?> = locationFlow.asStateFlow()
        override fun hasPermission(): Boolean = true
        override fun startPeriodicUpdates() = Unit
        override fun stopPeriodicUpdates() = Unit
        override suspend fun fetchCurrentLocation(): Result<LocationSnapshot> = fetchResult
    }

    private class FakeAppUpdater(
        private val checkResult: UpdateCheckResult = UpdateCheckResult.UpToDate("0.1.0-beta.5"),
        private val cachedApk: UpdateDownloadResult.Ready? = null,
    ) : AppUpdater {
        var clearedCache = false
        override fun currentVersion(): CurrentAppVersion = CurrentAppVersion("0.1.0-beta.5", 5L)
        override suspend fun checkForUpdate(): UpdateCheckResult = checkResult
        override suspend fun downloadUpdate(
            release: UpdateRelease,
            onProgress: suspend (Long, Long) -> Unit,
        ): UpdateDownloadResult = UpdateDownloadResult.Failed("unused", release.htmlUrl)

        override suspend fun findCachedVerifiedApk(release: UpdateRelease): UpdateDownloadResult.Ready? = cachedApk
        override suspend fun clearStaleUpdateCache() {
            clearedCache = true
        }

        override fun canRequestPackageInstalls(): Boolean = true
        override fun buildUnknownSourcesSettingsIntent(): Intent = Intent()
        override fun buildInstallIntent(apkFile: File): Intent = Intent()
        override fun buildBrowserIntent(url: String): Intent = Intent()
    }
}
