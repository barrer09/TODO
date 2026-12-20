package com.drift.todo.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.drift.todo.domain.Category
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TimeKind
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DriftRepositoryTest {
    private lateinit var db: DriftDatabase
    private lateinit var repository: DriftRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DriftDatabase::class.java).build()
        repository = DriftRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun initializeSeedsDefaultsOnlyOnce_andDeletedCategoriesStayDeleted() = runTest {
        repository.initialize()
        val initial = repository.categories.first()
        assertEquals(setOf("工作", "生活", "学习"), initial.map(Category::name).toSet())
        val byName = initial.associateBy(Category::name)
        assertEquals(listOf(0, 1, 2), listOf("工作", "生活", "学习").map { byName.getValue(it).sortOrder })
        assertEquals(
            setOf(0xFF8587FFL, 0xFFFF987CL, 0xFF67DDC3L),
            initial.map(Category::color).toSet(),
        )
        assertEquals(setOf("◈", "○", "△"), initial.map(Category::symbol).toSet())

        initial.forEach { repository.deleteCategory(it.id) }
        repository.initialize()

        assertTrue(repository.categories.first().isEmpty())
    }

    @Test
    fun saveCategoryTrimsName_andRejectsCaseInsensitiveDuplicates() = runTest {
        repository.saveCategory(category(name = "  Deep Work  "))
        val saved = repository.categories.first().single()
        assertEquals("Deep Work", saved.name)

        val duplicateError = runCatching {
            repository.saveCategory(category(name = "  deep WORK "))
        }.exceptionOrNull()
        assertTrue("Duplicate names must be rejected by validation", duplicateError is IllegalArgumentException)
        assertEquals("Category name must be unique (case-insensitive)", duplicateError?.message)
        assertEquals(listOf(saved), repository.categories.first())
    }

    @Test
    fun deletingCategoryPreservesTasks_andForeignKeyClearsCategoryId() = runTest {
        repository.saveCategory(category(name = "Work"))
        val categoryId = repository.categories.first().single().id
        repository.saveTask(
            task(id = UUID.randomUUID().toString(), title = " Keep me ", categoryId = categoryId),
        )

        repository.deleteCategory(categoryId)

        val task = repository.tasks.first().single()
        assertEquals("Keep me", task.title)
        assertNull(task.categoryId)
    }

    @Test
    fun saveAndCompletionRoundTripStateAndTimestamps() = runTest {
        val id = UUID.randomUUID().toString()
        repository.saveTask(task(id = id, title = "Test", priority = Priority.HIGH))
        repository.setCompleted(id = id, completed = true, now = 1234L)
        val completed = repository.tasks.first().single()
        assertTrue(completed.isCompleted)
        assertEquals(1234L, completed.completedAt)
        assertEquals(1234L, completed.updatedAt)

        repository.setCompleted(id = id, completed = false, now = 2345L)
        val reopened = repository.tasks.first().single()
        assertNull(reopened.completedAt)
        assertEquals(2345L, reopened.updatedAt)

        repository.deleteTask(id)
        assertTrue(repository.tasks.first().isEmpty())
    }

    @Test
    fun saveCategoryRoundTripsAndClearsLocationFields() = runTest {
        val id = UUID.randomUUID().toString()
        repository.saveCategory(
            Category(
                id = id,
                name = "公司",
                color = 0xFF8587FFL,
                symbol = "◈",
                latitude = 31.2304,
                longitude = 121.4737,
                locationLabel = "  张江  ",
            ),
        )
        val saved = repository.categories.first().single()
        assertEquals(31.2304, saved.latitude!!, 0.0001)
        assertEquals(121.4737, saved.longitude!!, 0.0001)
        assertEquals("张江", saved.locationLabel)

        repository.saveCategory(saved.copy(latitude = null, longitude = null, locationLabel = "ignored"))
        val cleared = repository.categories.first().single()
        assertNull(cleared.latitude)
        assertNull(cleared.longitude)
        assertNull(cleared.locationLabel)
    }

    @Test
    fun setPriorityUpdatesAtomicallyAndIgnoresSameValue() = runTest {
        val id = UUID.randomUUID().toString()
        repository.saveTask(task(id = id, title = "Priority check", priority = Priority.NORMAL))

        repository.setPriority(id = id, priority = Priority.HIGH, now = 5000L)
        val promoted = repository.tasks.first().single()
        assertEquals(Priority.HIGH, promoted.priority)
        assertEquals(5000L, promoted.updatedAt)

        repository.setPriority(id = id, priority = Priority.HIGH, now = 9999L)
        val unchanged = repository.tasks.first().single()
        assertEquals(Priority.HIGH, unchanged.priority)
        assertEquals(5000L, unchanged.updatedAt)
    }

    @Test
    fun restoreTaskClearsDeletedCategoryIdInsteadOfFailingForeignKey() = runTest {
        repository.saveCategory(category(name = "Temp"))
        val catId = repository.categories.first().single().id
        val deletedTask = task(id = UUID.randomUUID().toString(), title = "Undo after cat delete", categoryId = catId)
        repository.saveTask(deletedTask)
        repository.deleteTask(deletedTask.id)
        repository.deleteCategory(catId)

        repository.restoreTask(deletedTask)
        val restored = repository.tasks.first().single()
        assertEquals(deletedTask.id, restored.id)
        assertEquals("Undo after cat delete", restored.title)
        assertNull(restored.categoryId)
    }

    @Test
    fun migration1To2PreservesExistingDataAndAddsLocationColumns() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration-test-${UUID.randomUUID()}.db"
        val helperConfig = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `categories` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                            "`normalizedName` TEXT NOT NULL, `color` INTEGER NOT NULL, `symbol` TEXT NOT NULL, " +
                            "`sortOrder` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                    )
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_normalizedName` ON `categories` (`normalizedName`)")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `tasks` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                            "`notes` TEXT NOT NULL, `categoryId` TEXT, `priority` TEXT NOT NULL, `dueAt` INTEGER, " +
                            "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `completedAt` INTEGER, " +
                            "PRIMARY KEY(`id`), FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_categoryId` ON `tasks` (`categoryId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_completedAt` ON `tasks` (`completedAt`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_dueAt` ON `tasks` (`dueAt`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_createdAt` ON `tasks` (`createdAt`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `initialization_state` (`id` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("INSERT INTO `categories` VALUES ('c1', '工作', '工作', 4286941183, '◈', 0)")
                    db.execSQL("INSERT INTO `tasks` VALUES ('t1', '旧版任务', '备注', 'c1', 'NORMAL', NULL, 10, 10, NULL)")
                    db.execSQL("INSERT INTO `initialization_state` VALUES (1)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        FrameworkSQLiteOpenHelperFactory().create(helperConfig).use { helper ->
            helper.writableDatabase.version
        }

        // The database is now version 3, so this v1 file has to walk the whole chain.
        val migratedDb = Room.databaseBuilder(context, DriftDatabase::class.java, dbName)
            .addMigrations(DriftDatabase.MIGRATION_1_2, DriftDatabase.MIGRATION_2_3, DriftDatabase.MIGRATION_3_4)
            .build()
        try {
            val migratedRepo = DriftRepository(migratedDb)
            val category = migratedRepo.categories.first().single()
            assertEquals("c1", category.id)
            assertNull(category.latitude)
            assertNull(category.longitude)
            assertNull(category.locationLabel)

            val task = migratedRepo.tasks.first().single()
            assertEquals("t1", task.id)
            assertEquals("旧版任务", task.title)
            // v2→v3 laid the old task down as an unscheduled plan, not an appointment.
            assertNull(task.dueAt)
            assertNull(task.dueDay)
            assertFalse(task.isAllDay)
            assertEquals(TimeKind.PLAN, task.timeKind)

            migratedRepo.saveCategory(category.copy(latitude = 31.23, longitude = 121.47, locationLabel = "公司"))
            val updatedCategory = migratedRepo.categories.first().single()
            assertEquals("公司", updatedCategory.locationLabel)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun category(name: String): Category = Category(
        id = UUID.randomUUID().toString(),
        name = name,
        color = 0xFF010203L,
        symbol = "*",
    )

    @Test
    fun migration2To3_backfillsTheLocalDayAndKeepsExistingTasks() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration-2-3-${UUID.randomUUID()}.db"
        val helperConfig = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `tasks` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                            "`notes` TEXT NOT NULL, `categoryId` TEXT, `priority` TEXT NOT NULL, `dueAt` INTEGER, " +
                            "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `completedAt` INTEGER, " +
                            "PRIMARY KEY(`id`), FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_categoryId` ON `tasks` (`categoryId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_completedAt` ON `tasks` (`completedAt`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_dueAt` ON `tasks` (`dueAt`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_createdAt` ON `tasks` (`createdAt`)")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `categories` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                            "`normalizedName` TEXT NOT NULL, `color` INTEGER NOT NULL, `symbol` TEXT NOT NULL, " +
                            "`sortOrder` INTEGER NOT NULL, `latitude` REAL, `longitude` REAL, `locationLabel` TEXT, " +
                            "PRIMARY KEY(`id`))",
                    )
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_normalizedName` ON `categories` (`normalizedName`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `initialization_state` (`id` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("INSERT INTO `categories` VALUES ('c1', '工作', '工作', 4286941183, '◈', 0, NULL, NULL, NULL)")
                    db.execSQL("INSERT INTO `initialization_state` VALUES (1)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val zone = ZoneId.systemDefault()
        val dueAt = LocalDate.of(2025, 3, 14).atTime(22, 30).atZone(zone).toInstant().toEpochMilli()
        FrameworkSQLiteOpenHelperFactory().create(helperConfig).use { helper ->
            helper.writableDatabase.execSQL(
                "INSERT INTO `tasks` VALUES ('t1', '旧版任务', '备注', 'c1', 'NORMAL', $dueAt, 10, 10, NULL)",
            )
        }

        val migratedDb = Room.databaseBuilder(context, DriftDatabase::class.java, dbName)
            .addMigrations(DriftDatabase.MIGRATION_2_3, DriftDatabase.MIGRATION_3_4)
            .build()
        try {
            val migratedRepo = DriftRepository(migratedDb)
            val migrated = migratedRepo.tasks.first().single()

            assertEquals("t1", migrated.id)
            assertEquals("旧版任务", migrated.title)
            assertEquals(dueAt, migrated.dueAt)
            assertEquals(LocalDate.of(2025, 3, 14).toEpochDay(), migrated.dueDay)
            assertFalse(migrated.isAllDay)
            assertEquals(TimeKind.PLAN, migrated.timeKind)
            assertEquals("c1", migrated.categoryId)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }
    @Test
    fun deletingMovesTheTaskToTrash_andRestoringReadsItBackUnchanged() = runTest {
        repository.saveCategory(category(name = "Work"))
        val work = repository.categories.first().single()
        repository.saveTask(
            task("t1", "写周报", work.id, Priority.HIGH).copy(
                notes = "周五前",
                dueAt = LocalDate.of(2027, 1, 15).atTime(10, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                timeKind = TimeKind.DEADLINE,
            ),
        )
        val saved = repository.tasks.first().single()

        repository.deleteTask("t1", now = 42L)

        assertTrue(repository.tasks.first().isEmpty())
        val trashed = repository.trash.first().single()
        assertEquals("t1", trashed.task.id)
        assertEquals(42L, trashed.deletedAt)
        assertEquals(work.id, trashed.task.categoryId)

        assertTrue(repository.restoreDeleted("t1"))

        assertEquals(saved, repository.tasks.first().single())
        assertTrue(repository.trash.first().isEmpty())
        assertFalse("A second undo must find nothing to restore", repository.restoreDeleted("t1"))
    }

    @Test
    fun restoringATrashedTaskWhoseCategoryIsGoneReturnsItUncategorised() = runTest {
        repository.saveCategory(category(name = "读完"))
        val read = repository.categories.first().single()
        repository.saveTask(task("t2", "读完这本书", read.id))

        repository.deleteTask("t2", now = 5L)
        repository.deleteCategory(read.id)

        assertNull(repository.trash.first().single().task.categoryId)
        assertTrue(repository.restoreDeleted("t2"))
        val restored = repository.tasks.first().single()
        assertEquals("读完这本书", restored.title)
        assertNull(restored.categoryId)
    }

    @Test
    fun trashOlderThanThirtyDaysIsLetGo_onTheBoundaryAndAtInitialize() = runTest {
        repository.saveTask(task("old", "很早的旧事"))
        repository.deleteTask("old", now = 1_000L)
        assertEquals(0, repository.purgeTrash(now = 1_000L + TRASH_RETENTION_MILLIS))
        assertEquals(listOf("old"), repository.trash.first().map { it.task.id })
        assertEquals(1, repository.purgeTrash(now = 1_000L + TRASH_RETENTION_MILLIS + 1))
        assertTrue(repository.trash.first().isEmpty())
        assertFalse(repository.restoreDeleted("old"))

        repository.saveTask(task("also-old", "也很旧的旧事"))
        repository.deleteTask("also-old", now = 1_000L)
        repository.saveTask(task("fresh", "刚刚删的"))
        repository.deleteTask("fresh", now = System.currentTimeMillis())
        repository.initialize()

        assertEquals(listOf("fresh"), repository.trash.first().map { it.task.id })
    }

    @Test
    fun theTrashIsOnDiskSoARestoreStillWorksFromANewDatabaseInstance() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "trash-${UUID.randomUUID()}.db"
        val first = Room.databaseBuilder(context, DriftDatabase::class.java, dbName).build()
        try {
            val firstRepo = DriftRepository(first)
            firstRepo.saveTask(task("on-disk", "跨进程也要找得回"))
            firstRepo.deleteTask("on-disk", now = 7L)
        } finally {
            first.close()
        }

        val second = Room.databaseBuilder(context, DriftDatabase::class.java, dbName).build()
        try {
            val secondRepo = DriftRepository(second)
            val trashed = secondRepo.trash.first().single()
            assertEquals("on-disk", trashed.task.id)
            assertEquals(7L, trashed.deletedAt)

            assertTrue(secondRepo.restoreDeleted("on-disk"))
            val restored = secondRepo.tasks.first().single()
            assertEquals("on-disk", restored.id)
            assertEquals("跨进程也要找得回", restored.title)
            assertEquals(1L, restored.createdAt)
        } finally {
            second.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migration3To4_addsTheTrashTableAndKeepsEveryTask() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration-3-4-${UUID.randomUUID()}.db"
        val helperConfig = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `categories` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                            "`normalizedName` TEXT NOT NULL, `color` INTEGER NOT NULL, `symbol` TEXT NOT NULL, " +
                            "`sortOrder` INTEGER NOT NULL, `latitude` REAL, `longitude` REAL, `locationLabel` TEXT, " +
                            "PRIMARY KEY(`id`))",
                    )
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_normalizedName` ON `categories` (`normalizedName`)")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `tasks` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                            "`notes` TEXT NOT NULL, `categoryId` TEXT, `priority` TEXT NOT NULL, `dueAt` INTEGER, " +
                            "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `completedAt` INTEGER, " +
                            "`dueDay` INTEGER, `isAllDay` INTEGER NOT NULL DEFAULT 0, " +
                            "`timeKind` TEXT NOT NULL DEFAULT 'PLAN', PRIMARY KEY(`id`), " +
                            "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_categoryId` ON `tasks` (`categoryId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_completedAt` ON `tasks` (`completedAt`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_dueAt` ON `tasks` (`dueAt`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_dueDay` ON `tasks` (`dueDay`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_createdAt` ON `tasks` (`createdAt`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `initialization_state` (`id` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("INSERT INTO `categories` VALUES ('c1', '工作', '工作', 4286941183, '◈', 0, NULL, NULL, NULL)")
                    db.execSQL(
                        "INSERT INTO `tasks` VALUES ('t1', '旧版任务', '备注', 'c1', 'NORMAL', NULL, 10, 10, NULL, " +
                            "20462, 1, 'APPOINTMENT')",
                    )
                    db.execSQL("INSERT INTO `initialization_state` VALUES (1)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        FrameworkSQLiteOpenHelperFactory().create(helperConfig).use { helper ->
            helper.writableDatabase.version
        }

        val migratedDb = Room.databaseBuilder(context, DriftDatabase::class.java, dbName)
            .addMigrations(DriftDatabase.MIGRATION_3_4)
            .build()
        try {
            val migratedRepo = DriftRepository(migratedDb)
            val kept = migratedRepo.tasks.first().single()
            assertEquals("t1", kept.id)
            assertEquals(20462L, kept.dueDay)
            assertTrue(kept.isAllDay)
            assertEquals(TimeKind.APPOINTMENT, kept.timeKind)
            assertTrue(migratedRepo.trash.first().isEmpty())

            migratedRepo.deleteTask("t1", now = 99L)
            assertEquals("t1", migratedRepo.trash.first().single().task.id)
            assertTrue(migratedRepo.restoreDeleted("t1"))
            assertEquals("t1", migratedRepo.tasks.first().single().id)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun task(
        id: String,
        title: String,
        categoryId: String? = null,
        priority: Priority = Priority.NORMAL,
    ): TaskItem = TaskItem(
        id = id,
        title = title,
        categoryId = categoryId,
        priority = priority,
        createdAt = 1L,
        updatedAt = 1L,
    )
}
