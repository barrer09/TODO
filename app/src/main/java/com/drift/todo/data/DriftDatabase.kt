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

@Database(
    entities = [TaskEntity::class, CategoryEntity::class, SeedMarkerEntity::class],
    version = 2,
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

        fun create(context: Context): DriftDatabase = Room.databaseBuilder(
            context.applicationContext,
            DriftDatabase::class.java,
            "drift.db",
        ).addMigrations(MIGRATION_1_2).build()
    }
}

internal class DriftConverters {
    @TypeConverter
    fun priorityToString(priority: Priority): String = priority.name

    @TypeConverter
    fun stringToPriority(value: String): Priority = Priority.valueOf(value)
}
