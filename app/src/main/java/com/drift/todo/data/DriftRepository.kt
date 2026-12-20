package com.drift.todo.data

import androidx.room.withTransaction
import com.drift.todo.domain.Category
import com.drift.todo.domain.DuplicateCategoryNameException
import com.drift.todo.domain.LocationRules
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TaskRules
import com.drift.todo.domain.TimeRules
import com.drift.todo.domain.TrashedTask
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** How long a deleted task stays recoverable. */
const val TRASH_RETENTION_DAYS = 30

const val TRASH_RETENTION_MILLIS = TRASH_RETENTION_DAYS * 24L * 60L * 60L * 1000L

class DriftRepository(private val db: DriftDatabase) {
    val tasks: Flow<List<TaskItem>> = db.taskDao().observeAll().map { entities ->
        entities.map(TaskEntity::toDomain)
    }

    val categories: Flow<List<Category>> = db.categoryDao().observeAll().map { entities ->
        entities.map(CategoryEntity::toDomain)
    }

    /** Tasks waiting in the trash, the most recently deleted first. */
    val trash: Flow<List<TrashedTask>> = db.trashDao().observeAll().map { entities ->
        entities.map(DeletedTaskEntity::toTrashedTask)
    }

    /** Seeds on the first initialization only; deleting default categories is permanent. */
    suspend fun initialize() {
        db.withTransaction {
            // Anything older than the retention window is let go on every app start.
            db.trashDao().purgeOlderThan(System.currentTimeMillis() - TRASH_RETENTION_MILLIS)
            if (!db.categoryDao().hasSeedMarker()) {
                DEFAULT_CATEGORIES.forEach { category -> db.categoryDao().insert(category) }
                db.categoryDao().insertSeedMarker(SeedMarkerEntity())
            }
        }
    }

    suspend fun saveTask(task: TaskItem) {
        val validated = TimeRules.normalize(task.copy(title = TaskRules.validateTitle(task.title)))
        val entity = validated.toEntity()
        db.withTransaction {
            if (db.taskDao().update(
                    id = entity.id,
                    title = entity.title,
                    notes = entity.notes,
                    categoryId = entity.categoryId,
                    priority = entity.priority,
                    dueAt = entity.dueAt,
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt,
                    completedAt = entity.completedAt,
                    dueDay = entity.dueDay,
                    isAllDay = entity.isAllDay,
                    timeKind = entity.timeKind,
                    isFog = entity.isFog,
                ) == 0
            ) {
                db.taskDao().insert(entity)
            }
        }
    }

    /**
     * Deleting is a move, not a drop: the task is copied into `deleted_tasks` in the same
     * transaction that removes it from the field. [now] is the moment it leaves.
     */
    suspend fun deleteTask(id: String, now: Long = System.currentTimeMillis()) {
        db.withTransaction {
            val task = db.taskDao().findById(id) ?: return@withTransaction
            db.trashDao().insert(task.toDeletedTask(now))
            db.taskDao().deleteById(id)
        }
    }

    /**
     * Reads the task back out of the trash table by id — never from a copy kept in memory.
     * Returns false when nothing with this id is waiting there (already restored or purged).
     *
     * If the category has been deleted meanwhile the foreign key has already cleared the
     * trashed copy's `categoryId`; a missing category is also checked here before restoring.
     */
    suspend fun restoreDeleted(id: String): Boolean = db.withTransaction {
        val entry = db.trashDao().findById(id) ?: return@withTransaction false
        val stored = entry.toDomain()
        val restored = stored.copy(
            categoryId = stored.categoryId?.takeIf { db.categoryDao().existsById(it) },
        )
        val entity = restored.toEntity()
        val occupant = db.taskDao().findById(entity.id)
        db.taskDao().insert(if (occupant == null) entity else entity.copy(id = UUID.randomUUID().toString()))
        db.trashDao().deleteById(id)
        true
    }

    /** Lets go of trash entries older than the retention window. Returns how many were removed. */
    suspend fun purgeTrash(now: Long = System.currentTimeMillis()): Int =
        db.trashDao().purgeOlderThan(now - TRASH_RETENTION_MILLIS)

    suspend fun setCompleted(id: String, completed: Boolean, now: Long) {
        db.taskDao().setCompleted(id, completed, now)
    }

    suspend fun setPriority(id: String, priority: Priority, now: Long) {
        db.taskDao().setPriority(id, priority, now)
    }

    /**
     * Puts a task into the fog or brings it back. Bringing back always bumps `updatedAt`,
     * because a task that drifted in on quiet decay still has the stored flag false.
     */
    suspend fun setFog(id: String, fog: Boolean, now: Long): Boolean =
        db.taskDao().setFog(id, fog, now) > 0

    suspend fun restoreTask(task: TaskItem) {
        val validated = TimeRules.normalize(task.copy(title = TaskRules.validateTitle(task.title)))
        db.withTransaction {
            val validCategoryId = validated.categoryId?.takeIf { db.categoryDao().existsById(it) }
            val entity = validated.copy(categoryId = validCategoryId).toEntity()
            if (db.taskDao().update(
                    id = entity.id,
                    title = entity.title,
                    notes = entity.notes,
                    categoryId = entity.categoryId,
                    priority = entity.priority,
                    dueAt = entity.dueAt,
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt,
                    completedAt = entity.completedAt,
                    dueDay = entity.dueDay,
                    isAllDay = entity.isAllDay,
                    timeKind = entity.timeKind,
                    isFog = entity.isFog,
                ) == 0
            ) {
                db.taskDao().insert(entity)
            }
        }
    }

    suspend fun saveCategory(category: Category) {
        val name = TaskRules.validateCategoryName(category.name)
        val coords = LocationRules.validateCoordinates(category.latitude, category.longitude)
        val locationLabel = if (coords != null) LocationRules.normalizeLocationLabel(category.locationLabel) else null
        val validated = category.copy(
            name = name,
            latitude = coords?.first,
            longitude = coords?.second,
            locationLabel = locationLabel,
        ).toEntity()
        db.withTransaction {
            val duplicate = db.categoryDao().findByNormalizedName(validated.normalizedName)
            if (duplicate != null && duplicate.id != validated.id) {
                throw DuplicateCategoryNameException()
            }
            if (db.categoryDao().update(
                    id = validated.id,
                    name = validated.name,
                    normalizedName = validated.normalizedName,
                    color = validated.color,
                    symbol = validated.symbol,
                    sortOrder = validated.sortOrder,
                    latitude = validated.latitude,
                    longitude = validated.longitude,
                    locationLabel = validated.locationLabel,
                ) == 0
            ) {
                db.categoryDao().insert(validated)
            }
        }
    }

    suspend fun deleteCategory(id: String) {
        db.withTransaction {
            // The tasks.categoryId foreign key has ON DELETE SET NULL.
            db.categoryDao().deleteById(id)
        }
    }

    /** Reads the whole library in one transaction: a backup never sees a half-applied change. */
    suspend fun exportBackup(
        includeLocations: Boolean,
        now: Long = System.currentTimeMillis(),
    ): DriftBackup = db.withTransaction {
        DriftBackup(
            exportedAt = now,
            includeLocations = includeLocations,
            categories = db.categoryDao().getAll().map(CategoryEntity::toDomain).map { category ->
                // The snapshot itself drops locations when they were not asked for, so no
                // later encoder can leak them by accident.
                if (includeLocations) category else category.copy(latitude = null, longitude = null, locationLabel = null)
            },
            tasks = db.taskDao().getAll().map(TaskEntity::toDomain),
        )
    }

    /**
     * Merges a backup into the local library. Nothing local is deleted.
     *
     * - Categories match by id first. Same id → updated (coordinates are kept unless the
     *   backup carried them). A new id with an existing name is linked to that local category.
     * - Tasks match by id first, then by title. Between two copies of the same task the one
     *   with the larger `updatedAt` wins; the other is counted as skipped and named in the
     *   report. A timestamp tie is a skip too, which makes importing the same file twice safe.
     */
    suspend fun importBackup(backup: DriftBackup): ImportReport = db.withTransaction {
        var categoriesAdded = 0
        var categoriesUpdated = 0
        var categoriesLinked = 0

        // incoming category id → local category id
        val categoryIdMap = HashMap<String, String>()
        val localCategories = db.categoryDao().getAll().associateBy { it.id }
        val idByName = HashMap<String, String>()
        localCategories.values.forEach { idByName[it.normalizedName] = it.id }

        for (incoming in backup.categories) {
            val normalizedName = incoming.name.trim().lowercase(Locale.ROOT)
            val sameNameId = idByName[normalizedName]
            val local = localCategories[incoming.id]
            when {
                local != null && sameNameId != null && sameNameId != incoming.id -> {
                    // Another local category already owns this name. Point the incoming tasks
                    // at it instead of breaking the unique name.
                    categoryIdMap[incoming.id] = sameNameId
                    categoriesLinked++
                }
                local != null -> {
                    val merged = if (backup.includeLocations) {
                        incoming
                    } else {
                        // This export left locations out on purpose; keep what is already here.
                        incoming.copy(
                            latitude = local.latitude,
                            longitude = local.longitude,
                            locationLabel = local.locationLabel,
                        )
                    }
                    db.categoryDao().update(
                        id = local.id,
                        name = merged.name,
                        normalizedName = normalizedName,
                        color = merged.color,
                        symbol = merged.symbol,
                        sortOrder = merged.sortOrder,
                        latitude = merged.latitude,
                        longitude = merged.longitude,
                        locationLabel = merged.locationLabel,
                    )
                    categoryIdMap[incoming.id] = local.id
                    idByName[normalizedName] = local.id
                    categoriesUpdated++
                }
                sameNameId != null -> {
                    categoryIdMap[incoming.id] = sameNameId
                    categoriesLinked++
                }
                else -> {
                    db.categoryDao().insert(incoming.toEntity())
                    categoryIdMap[incoming.id] = incoming.id
                    idByName[normalizedName] = incoming.id
                    categoriesAdded++
                }
            }
        }

        var tasksAdded = 0
        var tasksUpdated = 0
        var tasksSkipped = 0
        val skippedTaskTitles = mutableListOf<String>()

        val tasksById = db.taskDao().getAll().associateBy { it.id }.toMutableMap()
        val newestByTitle = HashMap<String, TaskEntity>()
        tasksById.values.sortedByDescending { it.updatedAt }.forEach { task ->
            newestByTitle.putIfAbsent(titleKey(task.title), task)
        }
        fun note(task: TaskEntity) {
            val key = titleKey(task.title)
            val current = newestByTitle[key]
            if (current == null || task.updatedAt > current.updatedAt) newestByTitle[key] = task
        }

        for (incoming in backup.tasks) {
            val mappedCategory = incoming.categoryId?.let { id ->
                categoryIdMap[id] ?: id.takeIf { db.categoryDao().existsById(it) }
            }
            val ready = TimeRules.normalize(incoming.copy(categoryId = mappedCategory))
            val sameId = tasksById[ready.id]
            if (sameId != null) {
                if (ready.updatedAt > sameId.updatedAt) {
                    writeTask(ready, sameId.id)
                    val stored = ready.toEntity().copy(id = sameId.id)
                    tasksById[sameId.id] = stored
                    note(stored)
                    tasksUpdated++
                } else {
                    tasksSkipped++
                    skippedTaskTitles += ready.title
                }
                continue
            }

            val sameTitle = newestByTitle[titleKey(ready.title)]
            if (sameTitle != null && sameTitle.id != ready.id) {
                if (ready.updatedAt > sameTitle.updatedAt) {
                    // The local task keeps its id; the newer copy brings the content.
                    writeTask(ready, sameTitle.id)
                    val stored = ready.toEntity().copy(id = sameTitle.id)
                    tasksById[sameTitle.id] = stored
                    note(stored)
                    tasksUpdated++
                } else {
                    tasksSkipped++
                    skippedTaskTitles += ready.title
                }
                continue
            }

            db.taskDao().insert(ready.toEntity())
            val stored = ready.toEntity()
            tasksById[stored.id] = stored
            note(stored)
            tasksAdded++
        }

        ImportReport(
            categoriesAdded = categoriesAdded,
            categoriesUpdated = categoriesUpdated,
            categoriesLinked = categoriesLinked,
            tasksAdded = tasksAdded,
            tasksUpdated = tasksUpdated,
            tasksSkipped = tasksSkipped,
            skippedTaskTitles = skippedTaskTitles,
        )
    }

    private fun titleKey(title: String): String = title.trim().lowercase(Locale.ROOT)

    private suspend fun writeTask(task: TaskItem, id: String): Boolean =
        db.taskDao().update(
            id = id,
            title = task.title,
            notes = task.notes,
            categoryId = task.categoryId,
            priority = task.priority,
            dueAt = task.dueAt,
            createdAt = task.createdAt,
            updatedAt = task.updatedAt,
            completedAt = task.completedAt,
            dueDay = task.dueDay,
            isAllDay = task.isAllDay,
            timeKind = task.timeKind,
            isFog = task.isFog,
        ) > 0

    private companion object {
        val DEFAULT_WORK = Category(
            id = UUID.nameUUIDFromBytes("drift.category.work".toByteArray()).toString(),
            name = "工作",
            color = 0xFF8587FFL,
            symbol = "◈",
            sortOrder = 0,
        ).toEntity()
        val DEFAULT_LIFE = Category(
            id = UUID.nameUUIDFromBytes("drift.category.life".toByteArray()).toString(),
            name = "生活",
            color = 0xFFFF987CL,
            symbol = "○",
            sortOrder = 1,
        ).toEntity()
        val DEFAULT_STUDY = Category(
            id = UUID.nameUUIDFromBytes("drift.category.study".toByteArray()).toString(),
            name = "学习",
            color = 0xFF67DDC3L,
            symbol = "△",
            sortOrder = 2,
        ).toEntity()
        val DEFAULT_CATEGORIES = listOf(DEFAULT_WORK, DEFAULT_LIFE, DEFAULT_STUDY)
    }
}
