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
    entities = [TaskEntity::class, CategoryEntity::class, SeedMarkerEntity::class],
    version = 3,
    exportSchema = true,
)
@TypeConverters(DriftConverters::class)
abstract class DriftDatabase : RoomDatabase() {
    internal abstract fun taskDao(): TaskDao
    internal abstract fun categoryDao(): CategoryDao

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

        fun create(context: Context): DriftDatabase = Room.databaseBuilder(
            context.applicationContext,
            DriftDatabase::class.java,
            "drift.db",
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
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
