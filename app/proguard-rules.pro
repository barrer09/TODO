# DRIFT Android R8 / ProGuard rules (S7)

# Keep Room database implementations instantiated via reflection by Room.databaseBuilder.
-keep class * extends androidx.room.RoomDatabase
-keep class com.drift.todo.data.DriftDatabase_Impl { *; }

# Keep domain enums serialized by name (Room TypeConverters, SavedStateHandle, JSON backup codec).
-keepclassmembers enum com.drift.todo.domain.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep Hilt / ViewModel entry points instantiated by Android framework / SavedState.
-keep class com.drift.todo.DriftApplication
-keep class com.drift.todo.MainActivity
-keep class com.drift.todo.presentation.DriftViewModel { *; }

# Preserve source file names and line numbers for readable crash diagnostics.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
