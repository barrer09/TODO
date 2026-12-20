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
