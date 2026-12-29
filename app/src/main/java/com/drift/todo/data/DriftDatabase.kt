package com.drift.todo.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.drift.todo.domain.Priority
import com.drift.todo.domain.TimeKind
import java.time.Instant
import java.time.ZoneId

@Database(
    entities = [
        TaskEntity::class,
        CategoryEntity::class,
        SeedMarkerEntity::class,
        DeletedTaskEntity::class,
        UncategorizedLocationEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
@TypeConverters(DriftConverters::class)
abstract class DriftDatabase : RoomDatabase() {
    internal abstract fun taskDao(): TaskDao
    internal abstract fun categoryDao(): CategoryDao
    internal abstract fun trashDao(): TrashDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE categories ADD COLUMN latitude REAL")
                db.execSQL("ALTER TABLE categories ADD COLUMN longitude REAL")
                db.execSQL("ALTER TABLE categories ADD COLUMN locationLabel TEXT")
            }
        }

        /**
         * Splits the overloaded `dueAt` into a calendar day (`dueDay`), a whole-day flag and a
         * semantic tag (`timeKind`).
         *
         * The backfill is computed in Kotlin on purpose: SQLite's `date()` works in UTC, so a task
         * due at 08:00 in UTC+8 would be moved to the previous day.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN dueDay INTEGER")
                db.execSQL("ALTER TABLE tasks ADD COLUMN isAllDay INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN timeKind TEXT NOT NULL DEFAULT 'PLAN'")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tasks_dueDay ON tasks(dueDay)")

                val zone = ZoneId.systemDefault()
                val rows = mutableListOf<Pair<String, Long>>()
                db.query("SELECT id, dueAt FROM tasks WHERE dueAt IS NOT NULL").use { cursor ->
                    val idIndex = cursor.getColumnIndexOrThrow("id")
                    val dueIndex = cursor.getColumnIndexOrThrow("dueAt")
                    while (cursor.moveToNext()) {
                        rows += cursor.getString(idIndex) to cursor.getLong(dueIndex)
                    }
                }
                rows.forEach { (id, dueAt) ->
                    val epochDay = Instant.ofEpochMilli(dueAt).atZone(zone).toLocalDate().toEpochDay()
                    db.execSQL("UPDATE tasks SET dueDay = ? WHERE id = ?", arrayOf<Any>(epochDay, id))
                }
            }
        }

        /** Adds the trash: deleting becomes "move to deleted_tasks" instead of a hard delete. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `deleted_tasks` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                        "`notes` TEXT NOT NULL, `categoryId` TEXT, `priority` TEXT NOT NULL, `dueAt` INTEGER, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `completedAt` INTEGER, " +
                        "`dueDay` INTEGER, `isAllDay` INTEGER NOT NULL DEFAULT 0, " +
                        "`timeKind` TEXT NOT NULL DEFAULT 'PLAN', `deletedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`), FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE SET NULL )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_tasks_categoryId` ON `deleted_tasks` (`categoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_deleted_tasks_deletedAt` ON `deleted_tasks` (`deletedAt`)")
            }
        }

        /**
         * Adds the fog flag to both the live tasks and the trash, so a task that was in the
         * fog is still in the fog after being deleted and restored. Old rows are not in fog.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN isFog INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE deleted_tasks ADD COLUMN isFog INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Adds optional location binding storage for uncategorized tasks ("随手记"). */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `uncategorized_location` (" +
                        "`id` INTEGER NOT NULL, " +
                        "`latitude` REAL NOT NULL, " +
                        "`longitude` REAL NOT NULL, " +
                        "`locationLabel` TEXT, " +
                        "PRIMARY KEY(`id`))",
                )
            }
        }

        fun create(context: Context): DriftDatabase = Room.databaseBuilder(
            context.applicationContext,
            DriftDatabase::class.java,
            "drift.db",
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build()
    }
}

internal class DriftConverters {
    @TypeConverter
    fun priorityToString(priority: Priority): String = priority.name

    @TypeConverter
    fun stringToPriority(value: String): Priority = Priority.valueOf(value)

    @TypeConverter
    fun timeKindToString(timeKind: TimeKind): String = timeKind.name

    @TypeConverter
    fun stringToTimeKind(value: String): TimeKind = TimeKind.valueOf(value)
}
