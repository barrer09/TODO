package com.drift.todo.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.drift.todo.data.DriftBackup
import com.drift.todo.data.DriftRepository
import com.drift.todo.data.ImportReport
import com.drift.todo.domain.Category
import com.drift.todo.domain.CategoryMatch
import com.drift.todo.domain.DuplicateCategoryNameException
import com.drift.todo.domain.LocationRules
import com.drift.todo.domain.LocationSnapshot
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TaskQuery
import com.drift.todo.domain.TaskRules
import com.drift.todo.domain.TaskStatus
import com.drift.todo.domain.TrashedTask
import com.drift.todo.location.LocationTracker
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class DriftState(
    val allTasks: List<TaskItem> = emptyList(),
    val tasks: List<TaskItem> = emptyList(),
    val categories: List<Category> = emptyList(),
    val query: TaskQuery = TaskQuery(),
    val currentLocation: LocationSnapshot? = null,
    val nearestMatch: CategoryMatch? = null,
    val launchCategoryId: String? = null,
    val locating: Boolean = false,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val message: String? = null,
    val error: Boolean = false,
    val canUndo: Boolean = false,
    val trash: List<TrashedTask> = emptyList(),
)

private data class Operation(
    val initialized: Boolean = false,
    val busy: Boolean = false,
    val locating: Boolean = false,
    val message: String? = null,
    val error: Boolean = false,
    /** The id of the task that was just deleted; the task itself lives in the trash table. */
    val deletedId: String? = null,
)

@HiltViewModel
class DriftViewModel @Inject constructor(
    private val repository: DriftRepository,
    private val locationTracker: LocationTracker,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val operation = MutableStateFlow(Operation())
    private val mutationMutex = Mutex()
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

    private val field = combine(
        repository.tasks,
        repository.categories,
        query,
        operation,
        locationContext,
    ) { tasks, categories, query, op, (location, handled) ->
        val nearest = location?.let {
            LocationRules.findNearestCategory(categories, it.latitude, it.longitude)
        }
        val launchId = if (op.initialized && !handled) nearest?.category?.id else null
        DriftState(
            allTasks = tasks,
            tasks = TaskRules.filterTasks(tasks, query, System.currentTimeMillis()),
            categories = categories,
            query = query,
            currentLocation = location,
            nearestMatch = nearest,
            launchCategoryId = launchId,
            locating = op.locating,
            loading = !op.initialized,
            busy = op.busy,
            message = op.message,
            error = op.error,
            canUndo = op.deletedId != null,
        )
    }

    val state: StateFlow<DriftState> = combine(field, repository.trash) { fieldState, trash ->
        fieldState.copy(trash = trash)
    }.catch {
        if (it is CancellationException) throw it
        emit(DriftState(loading = false, message = "本地数据库无法读取，请重启应用后重试。", error = true))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DriftState())

    init {
        viewModelScope.launch {
            try {
                repository.initialize()
                operation.update { it.copy(initialized = true) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                operation.update { it.copy(initialized = true, message = "初始化失败，请重启应用重试。", error = true) }
            }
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
    fun dismissMessage() { operation.update { it.copy(message = null, error = false, deletedId = null) } }
    fun clearError() { operation.update { if (it.error) it.copy(message = null, error = false) else it } }
    fun markLaunchNavigationHandled() { saved["launch_category_handled"] = true }
    fun startLocationUpdates() = locationTracker.startPeriodicUpdates()
    fun stopLocationUpdates() = locationTracker.stopPeriodicUpdates()

    fun fetchCurrentLocation(onSuccess: (LocationSnapshot) -> Unit) {
        markLaunchNavigationHandled()
        if (operation.value.locating) return
        operation.update { it.copy(locating = true, error = false, message = null) }
        viewModelScope.launch {
            try {
                locationTracker.fetchCurrentLocation()
                    .onSuccess { snapshot ->
                        onSuccess(snapshot)
                    }
                    .onFailure {
                        operation.update {
                            it.copy(message = "暂时无法获取当前位置，请检查定位权限和开关。", error = true)
                        }
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                operation.update { it.copy(locating = false) }
            }
        }
    }

    fun saveTask(task: TaskItem, onSuccess: () -> Unit) {
        markLaunchNavigationHandled()
        if (task.title.isBlank() || task.title.trim().length > 200) {
            operation.update { it.copy(message = "标题需为 1–200 个字符。", error = true) }
            return
        }
        perform(onSuccess = onSuccess) { repository.saveTask(task.copy(updatedAt = System.currentTimeMillis())) }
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

    fun deleteTask(task: TaskItem, onSuccess: () -> Unit) = perform(onSuccess) {
        repository.deleteTask(task.id)
        operation.update { it.copy(message = "任务已移出任务场", deletedId = task.id) }
    }

    fun undoDelete() {
        val id = operation.value.deletedId ?: return
        perform {
            val restored = repository.restoreDeleted(id)
            operation.update {
                if (restored) it.copy(deletedId = null, message = "任务已找回")
                else it.copy(deletedId = null, message = "这件任务已不在回收站", error = true)
            }
        }
    }

    /** Restores a task picked from the trash page; reads it back from the table, not from memory. */
    fun restoreFromTrash(id: String) = perform {
        val restored = repository.restoreDeleted(id)
        operation.update {
            if (restored) it.copy(message = "任务已找回")
            else it.copy(message = "这件任务已不在回收站", error = true)
        }
    }

    /** Reads the whole library for an export; serialized with edits so tasks and categories agree. */
    suspend fun exportBackup(includeLocations: Boolean): DriftBackup =
        mutationMutex.withLock { repository.exportBackup(includeLocations) }

    /** Merges a decoded backup into the local library and returns what happened to each entry. */
    suspend fun importBackup(backup: DriftBackup): ImportReport =
        mutationMutex.withLock { repository.importBackup(backup) }

    fun saveCategory(category: Category, onSuccess: () -> Unit) {
        markLaunchNavigationHandled()
        if (category.name.isBlank() || category.name.trim().length > 24) {
            operation.update { it.copy(message = "领域名称需为 1–24 个字符。", error = true) }
            return
        }
        perform(onSuccess) { repository.saveCategory(category) }
    }

    fun deleteCategory(categoryId: String, onSuccess: () -> Unit) {
        markLaunchNavigationHandled()
        perform(onSuccess) {
            repository.deleteCategory(categoryId)
            operation.update { it.copy(message = "领域已删除，任务已保留在未分类中") }
        }
    }

    private fun perform(
        onSuccess: () -> Unit = {},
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
                onSuccess()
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
