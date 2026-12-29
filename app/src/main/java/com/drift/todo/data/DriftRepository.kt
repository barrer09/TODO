package com.drift.todo.data

import androidx.room.withTransaction
import com.drift.todo.domain.Category
import com.drift.todo.domain.DuplicateCategoryNameException
import com.drift.todo.domain.LocationBinding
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

interface DriftStore {
    val tasks: Flow<List<TaskItem>>
    val categories: Flow<List<Category>>
    val trash: Flow<List<TrashedTask>>
    val uncategorizedLocation: Flow<LocationBinding?>

    suspend fun initialize()
    suspend fun saveTask(task: TaskItem)
    suspend fun deleteTask(id: String, now: Long = System.currentTimeMillis())
    suspend fun restoreDeleted(id: String): Boolean
    suspend fun setCompleted(id: String, completed: Boolean, now: Long)
    suspend fun setPriority(id: String, priority: Priority, now: Long)
    suspend fun setFog(id: String, fog: Boolean, now: Long): Boolean
    suspend fun saveCategory(category: Category)
    suspend fun deleteCategory(id: String)
    suspend fun saveUncategorizedLocation(location: LocationBinding?)
    suspend fun exportBackup(includeLocations: Boolean, now: Long = System.currentTimeMillis()): DriftBackup
    suspend fun importBackup(backup: DriftBackup): ImportReport
}

class DriftRepository(private val db: DriftDatabase) : DriftStore {
    override val tasks: Flow<List<TaskItem>> = db.taskDao().observeAll().map { entities ->
        entities.map(TaskEntity::toDomain)
    }

    override val categories: Flow<List<Category>> = db.categoryDao().observeAll().map { entities ->
        entities.map(CategoryEntity::toDomain)
    }

    /** Tasks waiting in the trash, the most recently deleted first. */
    override val trash: Flow<List<TrashedTask>> = db.trashDao().observeAll().map { entities ->
        entities.map(DeletedTaskEntity::toTrashedTask)
    }

    override val uncategorizedLocation: Flow<LocationBinding?> =
        db.categoryDao().observeUncategorizedLocation().map { entity -> entity?.toDomain() }

    /** Seeds on the first initialization only; deleting default categories is permanent. */
    override suspend fun initialize() {
        db.withTransaction {
            // Anything older than the retention window is let go on every app start.
            db.trashDao().purgeOlderThan(System.currentTimeMillis() - TRASH_RETENTION_MILLIS)
            if (!db.categoryDao().hasSeedMarker()) {
                DEFAULT_CATEGORIES.forEach { category -> db.categoryDao().insertIgnore(category) }
                db.categoryDao().insertSeedMarker(SeedMarkerEntity())
            }
        }
    }

    override suspend fun saveTask(task: TaskItem) {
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

    /**
     * Deleting is a move, not a drop: the task is copied into `deleted_tasks` in the same
     * transaction that removes it from the field. [now] is the moment it leaves.
     */
    override suspend fun deleteTask(id: String, now: Long) {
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
    override suspend fun restoreDeleted(id: String): Boolean = db.withTransaction {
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

    override suspend fun setCompleted(id: String, completed: Boolean, now: Long) {
        db.taskDao().setCompleted(id, completed, now)
    }

    override suspend fun setPriority(id: String, priority: Priority, now: Long) {
        db.taskDao().setPriority(id, priority, now)
    }

    /**
     * Puts a task into the fog or brings it back. Bringing back always bumps `updatedAt`,
     * because a task that drifted in on quiet decay still has the stored flag false.
     */
    override suspend fun setFog(id: String, fog: Boolean, now: Long): Boolean =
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
            db.trashDao().deleteById(entity.id)
        }
    }

    override suspend fun saveCategory(category: Category) {
        val id = TaskRules.validateCategoryId(category.id)
        val name = TaskRules.validateCategoryName(category.name)
        val coords = LocationRules.validateCoordinates(category.latitude, category.longitude)
        val locationLabel = if (coords != null) LocationRules.normalizeLocationLabel(category.locationLabel) else null
        val validated = category.copy(
            id = id,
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

    override suspend fun deleteCategory(id: String) {
        db.withTransaction {
            // The tasks.categoryId foreign key has ON DELETE SET NULL.
            db.categoryDao().deleteById(id)
        }
    }

    override suspend fun saveUncategorizedLocation(location: LocationBinding?) {
        val validated = location?.let(LocationRules::validateLocationBinding)
        db.withTransaction {
            if (validated == null) {
                db.categoryDao().clearUncategorizedLocation()
            } else {
                db.categoryDao().upsertUncategorizedLocation(
                    UncategorizedLocationEntity(
                        latitude = validated.latitude,
                        longitude = validated.longitude,
                        locationLabel = validated.locationLabel,
                    ),
                )
            }
        }
    }

    /** Reads the whole library in one transaction: a backup never sees a half-applied change. */
    override suspend fun exportBackup(
        includeLocations: Boolean,
        now: Long,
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
            uncategorizedLocation = if (includeLocations) {
                db.categoryDao().getUncategorizedLocation()?.toDomain()
            } else {
                null
            },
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
    override suspend fun importBackup(backup: DriftBackup): ImportReport {
        backup.categories.forEach { TaskRules.validateCategoryId(it.id) }
        val validatedUncategorizedLocation = if (backup.includeLocations && backup.uncategorizedLocation != null) {
            LocationRules.validateLocationBinding(backup.uncategorizedLocation)
        } else {
            null
        }
        return db.withTransaction {
        var categoriesAdded = 0
        var categoriesUpdated = 0
        var categoriesLinked = 0

        // incoming category id → local category id
        val categoryIdMap = HashMap<String, String>()
        val localCategories = db.categoryDao().getAll().associateBy { it.id }.toMutableMap()
        val idByName = HashMap<String, String>()
        localCategories.values.forEach { idByName[it.normalizedName] = it.id }

        // Pass 1 (categories): update categories matched by id first, handling renames and swaps cleanly.
        val (sameIdCategories, newIdCategories) = backup.categories.partition { it.id in localCategories }
        fun nameKey(category: Category): String = category.name.trim().lowercase(Locale.ROOT)

        // A rename only goes ahead when the name it wants is free, or is released by another
        // rename of the same batch. Candidates that cannot be satisfied are removed until the
        // set is stable, so a skipped category can never leave its old name "released" by mistake.
        val updating = LinkedHashMap<String, Category>()
        val seenTargets = HashSet<String>()
        for (incoming in sameIdCategories) {
            if (seenTargets.add(nameKey(incoming))) updating[incoming.id] = incoming
        }
        var settled = false
        while (!settled) {
            settled = true
            val iterator = updating.entries.iterator()
            while (iterator.hasNext()) {
                val (id, incoming) = iterator.next()
                val owner = idByName[nameKey(incoming)]
                if (owner != null && owner != id && owner !in updating) {
                    iterator.remove()
                    settled = false
                }
            }
        }

        // Which local category finally holds each name once the updates are applied.
        val finalNameOwner = HashMap<String, String>()
        localCategories.values.forEach { if (it.id !in updating) finalNameOwner[it.normalizedName] = it.id }
        updating.forEach { (id, category) -> finalNameOwner[nameKey(category)] = id }

        val categoriesToUpdate = mutableListOf<Pair<CategoryEntity, Category>>()
        for (incoming in sameIdCategories) {
            val local = localCategories.getValue(incoming.id)
            if (incoming.id in updating) {
                val merged = if (backup.includeLocations) {
                    incoming
                } else {
                    incoming.copy(
                        latitude = local.latitude,
                        longitude = local.longitude,
                        locationLabel = local.locationLabel,
                    )
                }
                categoriesToUpdate += local to merged
            } else {
                // Another surviving category owns this name; link incoming tasks to it without breaking UNIQUE.
                categoryIdMap[incoming.id] = finalNameOwner[nameKey(incoming)] ?: local.id
                categoriesLinked++
            }
        }

        // Release old unique names for categories whose names change in this batch so swaps cannot collide.
        val renaming = categoriesToUpdate.filter { (local, merged) ->
            local.normalizedName != merged.name.trim().lowercase(Locale.ROOT)
        }
        for ((local, _) in renaming) {
            val tempNorm = "__drift_swap_${UUID.randomUUID()}"
            db.categoryDao().update(
                id = local.id,
                name = local.name,
                normalizedName = tempNorm,
                color = local.color,
                symbol = local.symbol,
                sortOrder = local.sortOrder,
                latitude = local.latitude,
                longitude = local.longitude,
                locationLabel = local.locationLabel,
            )
            if (idByName[local.normalizedName] == local.id) {
                idByName.remove(local.normalizedName)
            }
        }

        for ((local, merged) in categoriesToUpdate) {
            val normalizedName = merged.name.trim().lowercase(Locale.ROOT)
            val updatedEntity = merged.toEntity().copy(id = local.id, normalizedName = normalizedName)
            db.categoryDao().update(
                id = updatedEntity.id,
                name = updatedEntity.name,
                normalizedName = updatedEntity.normalizedName,
                color = updatedEntity.color,
                symbol = updatedEntity.symbol,
                sortOrder = updatedEntity.sortOrder,
                latitude = updatedEntity.latitude,
                longitude = updatedEntity.longitude,
                locationLabel = updatedEntity.locationLabel,
            )
            localCategories[updatedEntity.id] = updatedEntity
            categoryIdMap[merged.id] = updatedEntity.id
            idByName[normalizedName] = updatedEntity.id
            categoriesUpdated++
        }

        // Pass 2 (categories): link new-id categories to existing names or insert as brand new.
        for (incoming in newIdCategories) {
            val normalizedName = incoming.name.trim().lowercase(Locale.ROOT)
            val sameNameId = idByName[normalizedName]
            if (sameNameId != null) {
                categoryIdMap[incoming.id] = sameNameId
                categoriesLinked++
            } else {
                val entity = incoming.toEntity()
                db.categoryDao().insert(entity)
                localCategories[entity.id] = entity
                categoryIdMap[incoming.id] = entity.id
                idByName[normalizedName] = entity.id
                categoriesAdded++
            }
        }

        var tasksAdded = 0
        var tasksUpdated = 0
        var tasksSkipped = 0
        val skippedTaskTitles = mutableListOf<String>()

        val preExistingById = db.taskDao().getAll().associateBy { it.id }.toMutableMap()
        val validCategoryIds = localCategories.keys
        val matchedLocalTaskIds = HashSet<String>()

        fun prepareIncoming(incoming: TaskItem): TaskItem {
            val mappedCategory = incoming.categoryId?.let { id ->
                categoryIdMap[id] ?: id.takeIf { it in validCategoryIds }
            }
            return TimeRules.normalize(incoming.copy(categoryId = mappedCategory))
        }

        val (sameIdTasks, otherIdTasks) = backup.tasks.partition { it.id in preExistingById }

        // Pass 1 (tasks): reconcile exact ID matches before any title-based matching.
        for (incoming in sameIdTasks) {
            val ready = prepareIncoming(incoming)
            val sameId = preExistingById.getValue(ready.id)
            matchedLocalTaskIds.add(sameId.id)
            if (ready.updatedAt > sameId.updatedAt) {
                writeTask(ready, sameId.id)
                preExistingById[sameId.id] = ready.toEntity().copy(id = sameId.id)
                tasksUpdated++
            } else {
                tasksSkipped++
                skippedTaskTitles += ready.title
            }
        }

        // Build title index ONLY from unmatched pre-existing local tasks so multiple same-titled
        // tasks in a backup are never folded/dropped against each other on a clean import.
        val unmatchedLocalByTitle = HashMap<String, TaskEntity>()
        preExistingById.values
            .filter { it.id !in matchedLocalTaskIds }
            .sortedByDescending { it.updatedAt }
            .forEach { task ->
                unmatchedLocalByTitle.putIfAbsent(titleKey(task.title), task)
            }

        // Pass 2 (tasks): match remaining incoming tasks against unmatched pre-existing local titles or insert.
        for (incoming in otherIdTasks) {
            val ready = prepareIncoming(incoming)
            val key = titleKey(ready.title)
            val sameTitle = unmatchedLocalByTitle[key]
            if (sameTitle != null) {
                if (ready.updatedAt > sameTitle.updatedAt) {
                    // The local task keeps its id; the newer copy brings the content.
                    writeTask(ready, sameTitle.id)
                    val stored = ready.toEntity().copy(id = sameTitle.id)
                    preExistingById[sameTitle.id] = stored
                    unmatchedLocalByTitle[key] = stored
                    tasksUpdated++
                } else {
                    tasksSkipped++
                    skippedTaskTitles += ready.title
                }
            } else {
                db.taskDao().insert(ready.toEntity())
                tasksAdded++
            }
        }

        if (validatedUncategorizedLocation != null) {
            db.categoryDao().upsertUncategorizedLocation(
                UncategorizedLocationEntity(
                    latitude = validatedUncategorizedLocation.latitude,
                    longitude = validatedUncategorizedLocation.longitude,
                    locationLabel = validatedUncategorizedLocation.locationLabel,
                ),
            )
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
