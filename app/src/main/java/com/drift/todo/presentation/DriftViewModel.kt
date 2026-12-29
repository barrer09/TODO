package com.drift.todo.presentation

import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.drift.todo.data.BackupFormatException
import com.drift.todo.data.DriftBackup
import com.drift.todo.data.DriftBackupCodec
import com.drift.todo.data.DriftStore
import com.drift.todo.data.ImportReport
import com.drift.todo.domain.Category
import com.drift.todo.domain.DuplicateCategoryNameException
import com.drift.todo.domain.LaunchTargetMatch
import com.drift.todo.domain.LocationBinding
import com.drift.todo.domain.LocationRules
import com.drift.todo.domain.LocationSnapshot
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TaskQuery
import com.drift.todo.domain.TaskRules
import com.drift.todo.domain.TaskStatus
import com.drift.todo.domain.TrashedTask
import com.drift.todo.domain.UpdateRelease
import com.drift.todo.location.LocationTracker
import com.drift.todo.update.AppUpdater
import com.drift.todo.update.CurrentAppVersion
import com.drift.todo.update.UpdateCheckResult
import com.drift.todo.update.UpdateDownloadResult
import com.drift.todo.update.UpdateUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class DriftState(
    val allTasks: List<TaskItem> = emptyList(),
    val tasks: List<TaskItem> = emptyList(),
    val categories: List<Category> = emptyList(),
    val uncategorizedLocation: LocationBinding? = null,
    val query: TaskQuery = TaskQuery(),
    val currentLocation: LocationSnapshot? = null,
    val nearestMatch: LaunchTargetMatch? = null,
    val launchCategoryId: String? = null,
    val locating: Boolean = false,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val message: String? = null,
    val error: Boolean = false,
    val canUndo: Boolean = false,
    val trash: List<TrashedTask> = emptyList(),
)

data class BackupUiState(
    val busy: Boolean = false,
    val status: String? = null,
    val isError: Boolean = false,
)

data class LocationPickEvent(
    val requestId: Long,
    val targetCategoryId: String?,
    val snapshot: LocationSnapshot,
)

enum class UiCompletionKind {
    TASK_SAVED,
    TASK_DELETED,
    CATEGORY_SAVED,
    CATEGORY_DELETED,
}

data class UiCompletionEvent(
    val id: Long,
    val kind: UiCompletionKind,
)

private data class Operation(
    val initialized: Boolean = false,
    val busy: Boolean = false,
    val locating: Boolean = false,
    val message: String? = null,
    val error: Boolean = false,
    val dbErrorDismissed: Boolean = false,
    /** The id of the task that was just deleted; the task itself lives in the trash table. */
    val deletedId: String? = null,
)

@HiltViewModel
class DriftViewModel @Inject constructor(
    private val repository: DriftStore,
    private val locationTracker: LocationTracker,
    private val appUpdater: AppUpdater,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val operation = MutableStateFlow(Operation())
    private val mutationMutex = Mutex()
    private val eventIdGen = AtomicLong(0L)

    val currentAppVersion: CurrentAppVersion = appUpdater.currentVersion()

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _canInstallPackages = MutableStateFlow(appUpdater.canRequestPackageInstalls())
    val canInstallPackages: StateFlow<Boolean> = _canInstallPackages.asStateFlow()

    private val _backupState = MutableStateFlow(BackupUiState())
    val backupState: StateFlow<BackupUiState> = _backupState.asStateFlow()

    private val _locationPick = MutableStateFlow<LocationPickEvent?>(null)
    val locationPick: StateFlow<LocationPickEvent?> = _locationPick.asStateFlow()

    private val _uiCompletion = MutableStateFlow<UiCompletionEvent?>(null)
    val uiCompletion: StateFlow<UiCompletionEvent?> = _uiCompletion.asStateFlow()

    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null

    private val launchHandled = saved.getStateFlow("launch_category_handled", false)
    private val query = combine(
        saved.getStateFlow("search", ""),
        saved.getStateFlow("status", TaskStatus.OPEN.name),
    ) { text, status ->
        TaskQuery(
            text = text,
            status = runCatching { TaskStatus.valueOf(status) }.getOrDefault(TaskStatus.OPEN),
        )
    }

    private val locationContext = combine(
        locationTracker.location,
        launchHandled,
    ) { location, handled ->
        location to handled
    }

    // Wrap each DB stream individually so a read failure never terminates downstream `operation` collection.
    private val safeTasks = repository.tasks
        .map { Result.success(it) }
        .catch { err ->
            if (err is CancellationException) throw err
            emit(Result.failure(err))
        }

    private val safeCategories = repository.categories
        .map { Result.success(it) }
        .catch { err ->
            if (err is CancellationException) throw err
            emit(Result.failure(err))
        }

    private val safeUncategorizedLocation = repository.uncategorizedLocation
        .map { Result.success(it) }
        .catch { err ->
            if (err is CancellationException) throw err
            emit(Result.failure(err))
        }

    private val categoryData = combine(safeCategories, safeUncategorizedLocation) { categoriesRes, uncatRes ->
        categoriesRes to uncatRes
    }

    private val safeTrash = repository.trash
        .map { Result.success(it) }
        .catch { err ->
            if (err is CancellationException) throw err
            emit(Result.failure(err))
        }

    private val field = combine(
        safeTasks,
        categoryData,
        query,
        operation,
        locationContext,
    ) { tasksRes, (categoriesRes, uncatRes), query, op, (location, handled) ->
        val tasks = tasksRes.getOrElse { emptyList() }
        val categories = categoriesRes.getOrElse { emptyList() }
        val uncategorizedLocation = uncatRes.getOrNull()
        val dbFailed = tasksRes.isFailure || categoriesRes.isFailure || uncatRes.isFailure
        val nearest = location?.let {
            LocationRules.findNearestLaunchTarget(categories, uncategorizedLocation, it.latitude, it.longitude)
        }
        val launchId = if (op.initialized && !handled) nearest?.id else null
        val activeMessage = when {
            op.message != null -> op.message
            dbFailed && !op.dbErrorDismissed -> "本地数据库无法读取，请重启应用后重试。"
            else -> null
        }
        val activeError = op.error || (op.message == null && dbFailed && !op.dbErrorDismissed)
        DriftState(
            allTasks = tasks,
            tasks = TaskRules.filterTasks(tasks, query, System.currentTimeMillis()),
            categories = categories,
            uncategorizedLocation = uncategorizedLocation,
            query = query,
            currentLocation = location,
            nearestMatch = nearest,
            launchCategoryId = launchId,
            locating = op.locating,
            loading = !op.initialized && !dbFailed,
            busy = op.busy,
            message = activeMessage,
            error = activeError,
            canUndo = op.deletedId != null,
        )
    }

    val state: StateFlow<DriftState> = combine(field, safeTrash) { fieldState, trashRes ->
        val trash = trashRes.getOrElse { emptyList() }
        val showTrashErr = trashRes.isFailure && fieldState.message == null && !operation.value.dbErrorDismissed
        fieldState.copy(
            trash = trash,
            message = if (showTrashErr) "本地数据库无法读取，请重启应用后重试。" else fieldState.message,
            error = fieldState.error || showTrashErr,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DriftState())

    init {
        viewModelScope.launch {
            try {
                mutationMutex.withLock {
                    repository.initialize()
                }
                operation.update { it.copy(initialized = true) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                operation.update {
                    it.copy(
                        initialized = true,
                        message = "初始化失败，请重启应用重试。",
                        error = true,
                        deletedId = null,
                    )
                }
            }
        }
        viewModelScope.launch {
            runCatching { appUpdater.clearStaleUpdateCache() }
        }
    }

    fun search(text: String) {
        if (text.isNotEmpty()) markLaunchNavigationHandled()
        saved["search"] = text
    }

    fun status(status: TaskStatus) {
        if (saved.get<String>("status") != status.name) markLaunchNavigationHandled()
        saved["status"] = status.name
    }

    fun dismissMessage() {
        operation.update {
            it.copy(message = null, error = false, deletedId = null, dbErrorDismissed = true)
        }
    }

    fun clearError() {
        operation.update { if (it.error) it.copy(message = null, error = false) else it }
    }

    fun markLaunchNavigationHandled() {
        saved["launch_category_handled"] = true
    }

    fun startLocationUpdates() = locationTracker.startPeriodicUpdates()
    fun stopLocationUpdates() = locationTracker.stopPeriodicUpdates()

    fun refreshInstallPermission() {
        _canInstallPackages.value = appUpdater.canRequestPackageInstalls()
    }

    fun consumeLocationPick(requestId: Long) {
        _locationPick.update { current -> if (current?.requestId == requestId) null else current }
    }

    fun consumeUiCompletion(eventId: Long) {
        _uiCompletion.update { current -> if (current?.id == eventId) null else current }
    }

    fun requestLocationForCategory(targetCategoryId: String?) {
        markLaunchNavigationHandled()
        if (operation.value.locating) return
        val reqId = eventIdGen.incrementAndGet()
        operation.update { it.copy(locating = true, error = false, message = null, deletedId = null) }
        viewModelScope.launch {
            try {
                locationTracker.fetchCurrentLocation()
                    .onSuccess { snapshot ->
                        _locationPick.value = LocationPickEvent(
                            requestId = reqId,
                            targetCategoryId = targetCategoryId,
                            snapshot = snapshot,
                        )
                    }
                    .onFailure {
                        operation.update {
                            it.copy(
                                message = "暂时无法获取当前位置，请检查定位权限和开关。",
                                error = true,
                                deletedId = null,
                            )
                        }
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                operation.update { it.copy(locating = false) }
            }
        }
    }

    fun saveTask(task: TaskItem) {
        markLaunchNavigationHandled()
        if (task.title.isBlank() || task.title.trim().length > 200) {
            operation.update {
                it.copy(message = "标题需为 1–200 个字符。", error = true, deletedId = null)
            }
            return
        }
        perform(completionKind = UiCompletionKind.TASK_SAVED) {
            repository.saveTask(task.copy(updatedAt = System.currentTimeMillis()))
        }
    }

    fun complete(id: String, completed: Boolean) = performQuick {
        repository.setCompleted(id, completed, System.currentTimeMillis())
    }

    fun setPriority(id: String, priority: Priority) = performQuick {
        repository.setPriority(id, priority, System.currentTimeMillis())
    }

    fun setFog(id: String, fog: Boolean) = performQuick {
        repository.setFog(id, fog, System.currentTimeMillis())
        operation.update {
            it.copy(
                message = if (fog) "已放进雾里，不催你" else "已从雾里转正",
                error = false,
                deletedId = null,
            )
        }
    }

    fun deleteTask(task: TaskItem) = perform(completionKind = UiCompletionKind.TASK_DELETED) {
        repository.deleteTask(task.id)
        operation.update { it.copy(message = "任务已移出任务场", deletedId = task.id) }
    }

    fun undoDelete() {
        val id = operation.value.deletedId ?: return
        perform(clearDeleted = false) {
            val restored = repository.restoreDeleted(id)
            operation.update {
                if (restored) it.copy(deletedId = null, message = "任务已找回", error = false)
                else it.copy(deletedId = null, message = "这件任务已不在回收站", error = true)
            }
        }
    }

    /** Restores a task picked from the trash page; reads it back from the table, not from memory. */
    fun restoreFromTrash(id: String) = perform {
        val restored = repository.restoreDeleted(id)
        operation.update {
            if (restored) it.copy(message = "任务已找回", error = false)
            else it.copy(message = "这件任务已不在回收站", error = true)
        }
    }

    /** Reads the whole library for an export; serialized with edits so tasks and categories agree. */
    suspend fun exportBackup(includeLocations: Boolean): DriftBackup =
        mutationMutex.withLock { repository.exportBackup(includeLocations) }

    /** Merges a decoded backup into the local library and returns what happened to each entry. */
    suspend fun importBackup(backup: DriftBackup): ImportReport =
        mutationMutex.withLock { repository.importBackup(backup) }

    fun runExportBackup(includeLocations: Boolean, writeDocument: suspend (String) -> Unit) {
        if (_backupState.value.busy || operation.value.busy) return
        _backupState.value = BackupUiState(busy = true, status = "正在导出…", isError = false)
        viewModelScope.launch {
            try {
                val backup = exportBackup(includeLocations)
                writeDocument(DriftBackupCodec.encode(backup))
                _backupState.value = BackupUiState(
                    busy = false,
                    status = "已导出 ${backup.tasks.size} 件任务、${backup.categories.size} 个分类。",
                    isError = false,
                )
            } catch (cancelled: CancellationException) {
                _backupState.value = BackupUiState()
                throw cancelled
            } catch (error: Exception) {
                _backupState.value = BackupUiState(
                    busy = false,
                    status = "导出失败：${error.message ?: "无法写入这个文件。"}",
                    isError = true,
                )
            }
        }
    }

    fun runImportBackup(readDocument: suspend () -> String) {
        if (_backupState.value.busy || operation.value.busy) return
        _backupState.value = BackupUiState(busy = true, status = "正在读取文件…", isError = false)
        viewModelScope.launch {
            try {
                val text = readDocument()
                val backup = DriftBackupCodec.decode(text)
                val summary = importBackup(backup).summary()
                _backupState.value = BackupUiState(busy = false, status = summary, isError = false)
            } catch (cancelled: CancellationException) {
                _backupState.value = BackupUiState()
                throw cancelled
            } catch (error: BackupFormatException) {
                _backupState.value = BackupUiState(
                    busy = false,
                    status = "无法导入：${error.message}",
                    isError = true,
                )
            } catch (_: Exception) {
                _backupState.value = BackupUiState(
                    busy = false,
                    status = "导入失败，数据未更改。",
                    isError = true,
                )
            }
        }
    }

    fun clearBackupStatus() {
        if (!_backupState.value.busy) {
            _backupState.value = BackupUiState()
        }
    }

    fun checkForUpdate() {
        if (updateCheckJob?.isActive == true || updateDownloadJob?.isActive == true) return
        _updateState.value = UpdateUiState.Checking
        updateCheckJob = viewModelScope.launch {
            val result = appUpdater.checkForUpdate()
            _canInstallPackages.value = appUpdater.canRequestPackageInstalls()
            _updateState.value = when (result) {
                is UpdateCheckResult.UpToDate -> UpdateUiState.UpToDate(result.currentVersion)
                is UpdateCheckResult.Available -> {
                    val cached = appUpdater.findCachedVerifiedApk(result.release)
                    if (cached != null) {
                        UpdateUiState.ReadyToInstall(
                            release = cached.release,
                            apkFile = cached.apkFile,
                            actualSha256 = cached.actualSha256,
                            sha256Verified = cached.sha256Verified,
                        )
                    } else {
                        UpdateUiState.Available(result.release)
                    }
                }
                is UpdateCheckResult.Failed -> UpdateUiState.Failed(result.message, result.fallbackUrl)
            }
        }
    }

    fun downloadUpdate(release: UpdateRelease) {
        val previous = updateDownloadJob
        _updateState.value = UpdateUiState.Downloading(release, 0L, release.apkSizeBytes)
        updateDownloadJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            val result = appUpdater.downloadUpdate(release) { downloaded, total ->
                _updateState.value = UpdateUiState.Downloading(release, downloaded, total)
            }
            _canInstallPackages.value = appUpdater.canRequestPackageInstalls()
            _updateState.value = when (result) {
                is UpdateDownloadResult.Ready -> UpdateUiState.ReadyToInstall(
                    release = result.release,
                    apkFile = result.apkFile,
                    actualSha256 = result.actualSha256,
                    sha256Verified = result.sha256Verified,
                )
                is UpdateDownloadResult.Failed -> UpdateUiState.Failed(result.message, result.fallbackUrl)
            }
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
        // Keep the cancelled job: the next download joins it before starting, so two never overlap.
        val current = _updateState.value
        _updateState.value = if (current is UpdateUiState.Downloading) {
            UpdateUiState.Available(current.release)
        } else {
            UpdateUiState.Idle
        }
    }

    fun dismissUpdateChamber() {
        if (updateCheckJob?.isActive == true) {
            updateCheckJob?.cancel()
            updateCheckJob = null
            if (_updateState.value is UpdateUiState.Checking) {
                _updateState.value = UpdateUiState.Idle
            }
        }
        if (_updateState.value is UpdateUiState.Downloading) {
            cancelUpdateDownload()
        }
    }

    fun prepareInstallIntent(apkFile: File): Intent? {
        refreshInstallPermission()
        if (!_canInstallPackages.value) return null
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            val current = _updateState.value
            val fallback = (current as? UpdateUiState.ReadyToInstall)?.release?.htmlUrl
                ?: com.drift.todo.domain.UpdateRules.RELEASES_PAGE_URL
            _updateState.value = UpdateUiState.Failed("已下载的安装包已被系统清理，请重新下载。", fallback)
            return null
        }
        return runCatching { appUpdater.buildInstallIntent(apkFile) }
            .onFailure {
                _updateState.value = UpdateUiState.Failed("无法调起系统安装器，请改用浏览器下载安装。")
            }
            .getOrNull()
    }

    fun buildUnknownSourcesSettingsIntent(): Intent = appUpdater.buildUnknownSourcesSettingsIntent()

    fun buildBrowserIntent(url: String): Intent = appUpdater.buildBrowserIntent(url)

    fun reportUpdateError(message: String) {
        _updateState.value = UpdateUiState.Failed(message)
    }

    fun saveCategory(category: Category) {
        markLaunchNavigationHandled()
        if (category.name.isBlank() || category.name.trim().length > 24) {
            operation.update {
                it.copy(message = "领域名称需为 1–24 个字符。", error = true, deletedId = null)
            }
            return
        }
        perform(completionKind = UiCompletionKind.CATEGORY_SAVED) { repository.saveCategory(category) }
    }

    fun saveUncategorizedLocation(location: LocationBinding?) {
        markLaunchNavigationHandled()
        perform(completionKind = UiCompletionKind.CATEGORY_SAVED) {
            repository.saveUncategorizedLocation(location)
        }
    }

    fun deleteCategory(categoryId: String) {
        markLaunchNavigationHandled()
        perform(completionKind = UiCompletionKind.CATEGORY_DELETED) {
            repository.deleteCategory(categoryId)
            operation.update { it.copy(message = "领域已删除，任务已保留在未分类中") }
        }
    }

    private fun perform(
        completionKind: UiCompletionKind? = null,
        clearDeleted: Boolean = true,
        action: suspend () -> Unit,
    ) {
        if (operation.value.busy) return
        operation.update {
            it.copy(
                busy = true,
                error = false,
                message = null,
                deletedId = if (clearDeleted) null else it.deletedId,
            )
        }
        viewModelScope.launch {
            try {
                mutationMutex.withLock {
                    action()
                }
                if (completionKind != null) {
                    _uiCompletion.value = UiCompletionEvent(eventIdGen.incrementAndGet(), completionKind)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val message = if (error is DuplicateCategoryNameException) {
                    "这个领域名称已存在，请换一个名称。"
                } else "保存失败，数据未更改，请重试。"
                operation.update { it.copy(message = message, error = true) }
            } finally {
                operation.update { it.copy(busy = false) }
            }
        }
    }

    private fun performQuick(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                mutationMutex.withLock {
                    action()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                operation.update { it.copy(message = "保存失败，数据未更改，请重试。", error = true, deletedId = null) }
            }
        }
    }
}
