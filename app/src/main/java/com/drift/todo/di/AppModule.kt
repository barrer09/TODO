package com.drift.todo.di

import android.content.Context
import com.drift.todo.data.DriftDatabase
import com.drift.todo.data.DriftRepository
import com.drift.todo.location.AndroidLocationTracker
import com.drift.todo.location.LocationTracker
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): DriftDatabase = DriftDatabase.create(context)

    @Provides
    @Singleton
    fun repository(database: DriftDatabase): DriftRepository = DriftRepository(database)

    @Provides
    @Singleton
    fun locationTracker(@ApplicationContext context: Context): LocationTracker = AndroidLocationTracker(context)
}
