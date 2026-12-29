package com.drift.todo.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.drift.todo.domain.Category
import com.drift.todo.domain.LocationBinding
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TaskItem
import com.drift.todo.domain.TimeKind
import com.drift.todo.domain.UncategorizedTerritory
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
import org.junit.Assert.fail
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
        assertTrue("restoreTask must also clear deleted_tasks", repository.trash.first().isEmpty())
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
            .addMigrations(DriftDatabase.MIGRATION_1_2, DriftDatabase.MIGRATION_2_3, DriftDatabase.MIGRATION_3_4, DriftDatabase.MIGRATION_4_5, DriftDatabase.MIGRATION_5_6)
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
            .addMigrations(DriftDatabase.MIGRATION_2_3, DriftDatabase.MIGRATION_3_4, DriftDatabase.MIGRATION_4_5, DriftDatabase.MIGRATION_5_6)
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
            .addMigrations(DriftDatabase.MIGRATION_3_4, DriftDatabase.MIGRATION_4_5, DriftDatabase.MIGRATION_5_6)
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

    @Test
    fun exportThenImportIntoAnEmptyLibrary_restoresEveryField() = runTest {
        val zone = ZoneId.systemDefault()
        val day = LocalDate.of(2025, 3, 14).toEpochDay()
        val instant = LocalDate.of(2025, 3, 14).atTime(18, 30).atZone(zone).toInstant().toEpochMilli()
        repository.saveCategory(
            Category(
                id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈", sortOrder = 0,
                latitude = 31.2304, longitude = 121.4737, locationLabel = "上海市黄浦区",
            ),
        )
        repository.saveCategory(Category(id = "life", name = "生活", color = 0xFFFF987CL, symbol = "○", sortOrder = 1))
        repository.saveTask(
            TaskItem(
                id = "weekly", title = "写周报", notes = "带着会议本", categoryId = "work",
                priority = Priority.HIGH, dueAt = instant, createdAt = 10, updatedAt = 20,
                completedAt = 30, dueDay = day, isAllDay = false, timeKind = TimeKind.DEADLINE,
            ),
        )
        repository.saveTask(
            TaskItem(
                id = "checkup", title = "体检", categoryId = "life", createdAt = 40, updatedAt = 50,
                dueDay = day + 1, isAllDay = true, timeKind = TimeKind.APPOINTMENT,
            ),
        )
        repository.saveTask(TaskItem(id = "someday", title = "整理书架", createdAt = 60, updatedAt = 70))

        val backup = repository.exportBackup(includeLocations = true, now = 999)

        val freshDb = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(), DriftDatabase::class.java,
        ).build()
        try {
            val fresh = DriftRepository(freshDb)
            val report = fresh.importBackup(backup)

            assertEquals(repository.categories.first().toSet(), fresh.categories.first().toSet())
            assertEquals(repository.tasks.first().toSet(), fresh.tasks.first().toSet())
            assertEquals(3, fresh.tasks.first().size)
            assertEquals(2, fresh.categories.first().size)
            assertEquals(2, report.categoriesAdded)
            assertEquals(3, report.tasksAdded)
            assertEquals(0, report.tasksUpdated)
            assertEquals(0, report.tasksSkipped)
            assertTrue(report.skippedTaskTitles.isEmpty())
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun exportingWithoutLocations_omitsThemFromTheSnapshotButNotFromTheDatabase() = runTest {
        repository.saveCategory(
            Category(
                id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈",
                latitude = 31.2304, longitude = 121.4737, locationLabel = "上海市黄浦区",
            ),
        )
        repository.saveTask(TaskItem(id = "t", title = "封信", categoryId = "work", createdAt = 1, updatedAt = 1))

        val backup = repository.exportBackup(includeLocations = false)

        assertFalse(backup.includeLocations)
        val exported = backup.categories.single()
        assertNull(exported.latitude)
        assertNull(exported.longitude)
        assertNull(exported.locationLabel)
        assertEquals(1, backup.tasks.size)
        assertEquals(31.2304, repository.categories.first().single().latitude!!, 0.0)
        assertEquals("上海市黄浦区", repository.categories.first().single().locationLabel)
    }

    @Test
    fun importingABackupThatLeftLocationsOut_keepsWhatTheDeviceAlreadyHas() = runTest {
        repository.saveCategory(
            Category(
                id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈",
                latitude = 31.2304, longitude = 121.4737, locationLabel = "上海市黄浦区",
            ),
        )
        repository.saveTask(TaskItem(id = "t", title = "封信", categoryId = "work", createdAt = 1, updatedAt = 1))

        val report = repository.importBackup(repository.exportBackup(includeLocations = false))

        val category = repository.categories.first().single()
        assertEquals(31.2304, category.latitude!!, 0.0)
        assertEquals(121.4737, category.longitude!!, 0.0)
        assertEquals("上海市黄浦区", category.locationLabel)
        assertEquals(1, report.categoriesUpdated)
        assertEquals(0, report.tasksUpdated)
        assertEquals(1, report.tasksSkipped)
    }

    @Test
    fun importingABackupWithLocations_usesItsCoordinates() = runTest {
        repository.saveCategory(
            Category(
                id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈",
                latitude = 31.2304, longitude = 121.4737, locationLabel = "上海市黄浦区",
            ),
        )
        val backup = repository.exportBackup(includeLocations = true).let { snapshot ->
            snapshot.copy(
                categories = snapshot.categories.map {
                    it.copy(latitude = 39.9042, longitude = 116.4074, locationLabel = "北京市")
                },
            )
        }

        repository.importBackup(backup)

        val category = repository.categories.first().single()
        assertEquals(39.9042, category.latitude!!, 0.0)
        assertEquals("北京市", category.locationLabel)
    }

    @Test
    fun newerCopyWinsForTheSameTitleUnderADifferentId_andTheOlderIsReportedSkipped() = runTest {
        repository.saveTask(TaskItem(id = "local-1", title = "写周报", notes = "旧", createdAt = 10, updatedAt = 200))
        val backup = DriftBackup(
            exportedAt = 1,
            includeLocations = true,
            categories = emptyList(),
            tasks = listOf(
                TaskItem(id = "remote-old", title = "写周报", notes = "更旧", createdAt = 5, updatedAt = 100),
                TaskItem(id = "remote-new", title = "写周报", notes = "更新", createdAt = 5, updatedAt = 300),
            ),
        )

        val report = repository.importBackup(backup)

        val tasks = repository.tasks.first()
        assertEquals(1, tasks.size)
        assertEquals("local-1", tasks.single().id)
        assertEquals("更新", tasks.single().notes)
        assertEquals(300, tasks.single().updatedAt)
        assertEquals(1, report.tasksUpdated)
        assertEquals(1, report.tasksSkipped)
        assertEquals(listOf("写周报"), report.skippedTaskTitles)
    }

    @Test
    fun sameIdOlderCopyDoesNotOverwrite_andNewerCopyDoes() = runTest {
        repository.saveTask(TaskItem(id = "t1", title = "本地", notes = "本地内容", createdAt = 1, updatedAt = 500))

        val older = repository.importBackup(
            DriftBackup(
                1, true, emptyList(),
                listOf(TaskItem(id = "t1", title = "远端", notes = "远端内容", createdAt = 1, updatedAt = 400)),
            ),
        )
        assertEquals("本地", repository.tasks.first().single().title)
        assertEquals(1, older.tasksSkipped)
        assertEquals(listOf("远端"), older.skippedTaskTitles)

        val newer = repository.importBackup(
            DriftBackup(
                1, true, emptyList(),
                listOf(TaskItem(id = "t1", title = "更新的标题", notes = "更新的内容", createdAt = 1, updatedAt = 600)),
            ),
        )
        assertEquals("更新的标题", repository.tasks.first().single().title)
        assertEquals(1, newer.tasksUpdated)
        assertEquals(0, newer.tasksSkipped)
    }

    @Test
    fun categoryWithTheSameNameButAnotherIdIsLinkedInsteadOfDuplicated() = runTest {
        repository.saveCategory(Category(id = "local-work", name = " 工作 ", color = 0xFF8587FFL, symbol = "◈"))
        val backup = DriftBackup(
            exportedAt = 1,
            includeLocations = false,
            categories = listOf(Category(id = "remote-work", name = "工作", color = 0xFF000000, symbol = "△")),
            tasks = listOf(
                TaskItem(id = "t", title = "排序", categoryId = "remote-work", createdAt = 1, updatedAt = 1),
            ),
        )

        val report = repository.importBackup(backup)

        val category = repository.categories.first().single()
        assertEquals("local-work", category.id)
        assertEquals(0xFF8587FFL, category.color)
        assertEquals("local-work", repository.tasks.first().single().categoryId)
        assertEquals(1, report.categoriesLinked)
        assertEquals(0, report.categoriesAdded)
        assertEquals(0, report.categoriesUpdated)
    }

    @Test
    fun importedTaskWhoseCategoryIsNotInTheBackup_landsInUncategorised() = runTest {
        repository.importBackup(
            DriftBackup(
                1, true, emptyList(),
                listOf(TaskItem(id = "t", title = "找不到领域", categoryId = "ghost", createdAt = 1, updatedAt = 1)),
            ),
        )

        val task = repository.tasks.first().single()
        assertEquals("找不到领域", task.title)
        assertNull(task.categoryId)
        assertTrue(repository.categories.first().isEmpty())
    }

    @Test
    fun importingTheSameBackupTwice_skipsEveryTaskTheSecondTime() = runTest {
        repository.saveCategory(Category(id = "work", name = "工作", color = 0xFF8587FFL, symbol = "◈"))
        repository.saveTask(TaskItem(id = "a", title = "甲", categoryId = "work", createdAt = 1, updatedAt = 10))
        repository.saveTask(TaskItem(id = "b", title = "乙", createdAt = 2, updatedAt = 20))
        val backup = repository.exportBackup(includeLocations = true)
        val before = repository.tasks.first()

        val second = repository.importBackup(backup)

        assertEquals(before.toSet(), repository.tasks.first().toSet())
        assertEquals(0, second.tasksAdded)
        assertEquals(0, second.tasksUpdated)
        assertEquals(2, second.tasksSkipped)
        assertEquals(setOf("甲", "乙"), second.skippedTaskTitles.toSet())
    }

    @Test
    fun exportNeverIncludesWhatIsWaitingInTheTrash() = runTest {
        repository.saveTask(task(id = "gone", title = "旧任务"))
        repository.deleteTask(id = "gone")

        val backup = repository.exportBackup(includeLocations = false, now = 5)

        assertTrue(backup.tasks.isEmpty())
        assertFalse(backup.tasks.any { it.title == "旧任务" })
        assertEquals(1, repository.trash.first().size)
    }

    @Test
    fun migration4To5_addsTheFogColumnAndKeepsEveryTask() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration-4-5-${UUID.randomUUID()}.db"
        val helperConfig = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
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
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `deleted_tasks` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                            "`notes` TEXT NOT NULL, `categoryId` TEXT, `priority` TEXT NOT NULL, `dueAt` INTEGER, " +
                            "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `completedAt` INTEGER, " +
                            "`dueDay` INTEGER, `isAllDay` INTEGER NOT NULL DEFAULT 0, " +
                            "`timeKind` TEXT NOT NULL DEFAULT 'PLAN', `deletedAt` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                            "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_tasks_categoryId` ON `deleted_tasks` (`categoryId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_tasks_deletedAt` ON `deleted_tasks` (`deletedAt`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `initialization_state` (`id` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("INSERT INTO `categories` VALUES ('c1', '工作', '工作', 4286941183, '◈', 0, NULL, NULL, NULL)")
                    db.execSQL(
                        "INSERT INTO `tasks` VALUES ('t1', '旧版任务', '备注', 'c1', 'NORMAL', NULL, 10, 10, NULL, " +
                            "NULL, 0, 'PLAN')",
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
            .addMigrations(DriftDatabase.MIGRATION_4_5, DriftDatabase.MIGRATION_5_6)
            .build()
        try {
            val migratedRepo = DriftRepository(migratedDb)
            val kept = migratedRepo.tasks.first().single()
            assertEquals("t1", kept.id)
            assertEquals("旧版任务", kept.title)
            assertFalse("旧任务没有雾标记", kept.isFog)

            // The trash table gained the same column, so a deleted task can be restored with its flag.
            migratedRepo.setFog("t1", fog = true, now = 500L)
            migratedRepo.deleteTask("t1", now = 600L)
            val trashed = migratedRepo.trash.first().single()
            assertTrue(trashed.task.isFog)
            assertTrue(migratedRepo.restoreDeleted("t1"))
            assertTrue(migratedRepo.tasks.first().single().isFog)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun puttingATaskIntoTheFogAndBack_isRemembered() = runTest {
        repository.saveTask(task(id = "fog", title = "还没想好"))
        val now = 1_000L

        assertTrue(repository.setFog("fog", fog = true, now = now))
        val fogged = repository.tasks.first().single()
        assertTrue(fogged.isFog)
        assertEquals(now, fogged.updatedAt)

        assertTrue(repository.setFog("fog", fog = false, now = now + 10))
        val revived = repository.tasks.first().single()
        assertFalse(revived.isFog)
        assertEquals(now + 10, revived.updatedAt)
    }

    @Test
    fun aTaskInTheFogTravelsWithTheBackup() = runTest {
        repository.saveTask(task(id = "fog", title = "还没想好").copy(isFog = true))
        repository.saveTask(task(id = "clear", title = "有安排"))

        val backup = repository.exportBackup(includeLocations = false, now = 5)

        assertTrue(backup.tasks.first { it.id == "fog" }.isFog)
        assertFalse(backup.tasks.first { it.id == "clear" }.isFog)

        val freshDb = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(), DriftDatabase::class.java,
        ).build()
        try {
            val fresh = DriftRepository(freshDb)
            fresh.importBackup(backup)
            assertTrue(fresh.tasks.first().single { it.id == "fog" }.isFog)
            assertFalse(fresh.tasks.first().single { it.id == "clear" }.isFog)
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun exportAndCleanImportPreservesMultipleSameTitledTasks() = runTest {
        repository.saveTask(TaskItem(id = "milk-1", title = "买牛奶", notes = "超市", createdAt = 10, updatedAt = 200))
        repository.saveTask(TaskItem(id = "milk-2", title = "买牛奶", notes = "便利店", createdAt = 5, updatedAt = 100))
        val backup = repository.exportBackup(includeLocations = false)

        val freshDb = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(), DriftDatabase::class.java,
        ).build()
        try {
            val fresh = DriftRepository(freshDb)
            val report = fresh.importBackup(backup)

            assertEquals(2, fresh.tasks.first().size)
            assertEquals(setOf("milk-1", "milk-2"), fresh.tasks.first().map { it.id }.toSet())
            assertEquals(2, report.tasksAdded)
            assertEquals(0, report.tasksSkipped)
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun importBackupSameIdRenameAndNewTaskReusingOldTitleDoNotClobber() = runTest {
        repository.saveTask(TaskItem(id = "id-y", title = "旧标题", notes = "原笔记", createdAt = 10, updatedAt = 100))
        val backup = DriftBackup(
            exportedAt = 500,
            includeLocations = false,
            categories = emptyList(),
            tasks = listOf(
                TaskItem(id = "id-x", title = "旧标题", notes = "全新任务", createdAt = 20, updatedAt = 300),
                TaskItem(id = "id-y", title = "新标题", notes = "已改名", createdAt = 10, updatedAt = 200),
            ),
        )

        val report = repository.importBackup(backup)
        val byId = repository.tasks.first().associateBy { it.id }
        assertEquals(2, byId.size)
        assertEquals("新标题", byId.getValue("id-y").title)
        assertEquals("已改名", byId.getValue("id-y").notes)
        assertEquals("旧标题", byId.getValue("id-x").title)
        assertEquals("全新任务", byId.getValue("id-x").notes)
        assertEquals(1, report.tasksUpdated)
        assertEquals(1, report.tasksAdded)
        assertEquals(0, report.tasksSkipped)
    }

    @Test
    fun importBackupCategoryNameSwapAndInitializeWithPreExistingDefaultsSucceed() = runTest {
        // Pre-existing "工作" before initialize() must not break seeding or trash purge.
        repository.saveCategory(Category(id = "cat-a", name = "工作", color = 0xFF8587FFL, symbol = "◈"))
        repository.saveCategory(Category(id = "cat-b", name = "生活", color = 0xFFFF987CL, symbol = "○"))
        repository.initialize()
        val namesAfterInit = repository.categories.first().map(Category::name).toSet()
        assertTrue(namesAfterInit.containsAll(setOf("工作", "生活", "学习")))

        // Swapping names of cat-a and cat-b in one backup must not hit UNIQUE(normalizedName).
        val swapBackup = DriftBackup(
            exportedAt = 100,
            includeLocations = false,
            categories = listOf(
                Category(id = "cat-a", name = "生活", color = 0xFF8587FFL, symbol = "◈"),
                Category(id = "cat-b", name = "工作", color = 0xFFFF987CL, symbol = "○"),
            ),
            tasks = emptyList(),
        )
        val report = repository.importBackup(swapBackup)
        val byId = repository.categories.first().associateBy { it.id }
        assertEquals("生活", byId.getValue("cat-a").name)
        assertEquals("工作", byId.getValue("cat-b").name)
        assertEquals(2, report.categoriesUpdated)
    }

    @Test
    fun setCompletedIgnoresNoOpStateWithoutBumpingUpdatedAt() = runTest {
        val id = UUID.randomUUID().toString()
        repository.saveTask(task(id = id, title = "No-op complete"))
        repository.setCompleted(id = id, completed = true, now = 1000L)
        repository.setCompleted(id = id, completed = true, now = 9999L)
        val after = repository.tasks.first().single()
        assertEquals(1000L, after.completedAt)
        assertEquals(1000L, after.updatedAt)
    }

    @Test
    fun importBackupCategoryRenameBlockedByOutsiderDoesNotReleaseItsOldName() = runTest {
        repository.saveCategory(Category(id = "cat-1", name = "工作", color = 0xFF8587FFL, symbol = "◈"))
        repository.saveCategory(Category(id = "cat-2", name = "生活", color = 0xFFFF987CL, symbol = "○"))
        repository.saveCategory(Category(id = "cat-3", name = "学习", color = 0xFF67DDC3L, symbol = "△"))
        repository.saveTask(TaskItem(id = "t-1", title = "跟着走", categoryId = "cat-2", createdAt = 1, updatedAt = 1))

        // cat-1 wants a name owned by cat-3 (not in the file), so it must stay; cat-2 then wants cat-1's name.
        val backup = DriftBackup(
            exportedAt = 100,
            includeLocations = false,
            categories = listOf(
                Category(id = "cat-1", name = "学习", color = 0xFF8587FFL, symbol = "◈"),
                Category(id = "cat-2", name = "工作", color = 0xFFFF987CL, symbol = "○"),
            ),
            tasks = listOf(
                TaskItem(id = "t-2", title = "新任务", categoryId = "cat-2", createdAt = 2, updatedAt = 2),
            ),
        )

        val report = repository.importBackup(backup)
        val byId = repository.categories.first().associateBy { it.id }
        assertEquals("工作", byId.getValue("cat-1").name)
        assertEquals("生活", byId.getValue("cat-2").name)
        assertEquals("学习", byId.getValue("cat-3").name)
        assertEquals(0, report.categoriesUpdated)
        assertEquals(2, report.categoriesLinked)
        // The incoming task follows the surviving owner of the name it asked for.
        assertEquals("cat-1", repository.tasks.first().first { it.id == "t-2" }.categoryId)
    }

    @Test
    fun saveUncategorizedLocationRoundTripsAndClears() = runTest {
        assertNull(repository.uncategorizedLocation.first())
        repository.saveUncategorizedLocation(LocationBinding(31.2304, 121.4737, "  家里  "))
        val saved = repository.uncategorizedLocation.first()
        assertEquals(31.2304, saved!!.latitude, 0.0001)
        assertEquals(121.4737, saved.longitude, 0.0001)
        assertEquals("家里", saved.locationLabel)

        repository.saveUncategorizedLocation(null)
        assertNull(repository.uncategorizedLocation.first())
    }

    @Test
    fun invalidCoordinatesAndReservedCategoryIdThrowWithoutClearingExistingLocations() = runTest {
        val localUncat = LocationBinding(31.2304, 121.4737, "家里")
        repository.saveUncategorizedLocation(localUncat)

        assertThrowsIllegalArgument {
            repository.saveUncategorizedLocation(LocationBinding(95.0, 121.4737, "越界纬度"))
        }
        assertThrowsIllegalArgument {
            repository.saveUncategorizedLocation(LocationBinding(Double.NaN, 121.4737, "非数字"))
        }
        assertEquals(localUncat, repository.uncategorizedLocation.first())

        val locatedCategory = Category(
            id = "cat-loc",
            name = "公司",
            color = 0xFF8587FFL,
            symbol = "◈",
            latitude = 31.2304,
            longitude = 121.4737,
            locationLabel = "张江",
        )
        repository.saveCategory(locatedCategory)
        assertThrowsIllegalArgument {
            repository.saveCategory(locatedCategory.copy(latitude = 31.2304, longitude = null))
        }
        assertThrowsIllegalArgument {
            repository.saveCategory(locatedCategory.copy(latitude = 99.0, longitude = 121.4737))
        }
        val storedCat = repository.categories.first().single { it.id == "cat-loc" }
        assertEquals(31.2304, storedCat.latitude!!, 0.0001)
        assertEquals(121.4737, storedCat.longitude!!, 0.0001)
        assertEquals("张江", storedCat.locationLabel)

        val reservedCategory = Category(
            id = UncategorizedTerritory.KEY,
            name = "非法保留名",
            color = 0xFF8587FFL,
            symbol = "◈",
        )
        assertThrowsIllegalArgument { repository.saveCategory(reservedCategory) }
        assertThrowsIllegalArgument {
            repository.importBackup(
                DriftBackup(
                    exportedAt = 1L,
                    includeLocations = false,
                    categories = listOf(reservedCategory),
                    tasks = emptyList(),
                ),
            )
        }
        assertTrue(repository.categories.first().none { it.id == UncategorizedTerritory.KEY })
    }

    private suspend fun assertThrowsIllegalArgument(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun uncategorizedLocationFollowsBackupIncludeLocationsSemantics() = runTest {
        val local = LocationBinding(31.2304, 121.4737, "家里")
        repository.saveUncategorizedLocation(local)

        val withoutLocations = repository.exportBackup(includeLocations = false)
        assertNull(withoutLocations.uncategorizedLocation)
        repository.importBackup(withoutLocations)
        assertEquals(local, repository.uncategorizedLocation.first())

        val olderWithLocations = repository.exportBackup(includeLocations = true).copy(uncategorizedLocation = null)
        repository.importBackup(olderWithLocations)
        assertEquals(local, repository.uncategorizedLocation.first())

        val withLocations = repository.exportBackup(includeLocations = true)
        assertEquals(local, withLocations.uncategorizedLocation)

        val freshDb = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(), DriftDatabase::class.java,
        ).build()
        try {
            val fresh = DriftRepository(freshDb)
            fresh.importBackup(withLocations)
            assertEquals(local, fresh.uncategorizedLocation.first())
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun migration5To6_addsUncategorizedLocationTableAndKeepsExistingData() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration-5-6-${UUID.randomUUID()}.db"
        val helperConfig = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(5) {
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
                            "`timeKind` TEXT NOT NULL DEFAULT 'PLAN', `isFog` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`), " +
                            "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_categoryId` ON `tasks` (`categoryId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_completedAt` ON `tasks` (`completedAt`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_dueAt` ON `tasks` (`dueAt`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_dueDay` ON `tasks` (`dueDay`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_createdAt` ON `tasks` (`createdAt`)")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `deleted_tasks` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                            "`notes` TEXT NOT NULL, `categoryId` TEXT, `priority` TEXT NOT NULL, `dueAt` INTEGER, " +
                            "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `completedAt` INTEGER, " +
                            "`dueDay` INTEGER, `isAllDay` INTEGER NOT NULL DEFAULT 0, " +
                            "`timeKind` TEXT NOT NULL DEFAULT 'PLAN', `isFog` INTEGER NOT NULL DEFAULT 0, `deletedAt` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                            "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_tasks_categoryId` ON `deleted_tasks` (`categoryId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_tasks_deletedAt` ON `deleted_tasks` (`deletedAt`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `initialization_state` (`id` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("INSERT INTO `categories` VALUES ('c1', '工作', '工作', 4286941183, '◈', 0, NULL, NULL, NULL)")
                    db.execSQL(
                        "INSERT INTO `tasks` VALUES ('t1', '随手记任务', '备注', NULL, 'NORMAL', NULL, 10, 10, NULL, " +
                            "NULL, 0, 'PLAN', 0)",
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
            .addMigrations(DriftDatabase.MIGRATION_5_6)
            .build()
        try {
            val migratedRepo = DriftRepository(migratedDb)
            assertEquals("t1", migratedRepo.tasks.first().single().id)
            assertNull(migratedRepo.uncategorizedLocation.first())

            migratedRepo.saveUncategorizedLocation(LocationBinding(39.9042, 116.4074, "北京"))
            assertEquals("北京", migratedRepo.uncategorizedLocation.first()?.locationLabel)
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
