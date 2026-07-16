package com.routineplanner.app.di

import android.content.Context
import com.routineplanner.app.data.AppDatabase
import com.routineplanner.app.data.PlannerRepository
import com.routineplanner.app.data.SettingsStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Provides app-wide singletons (database, settings, repository) to Hilt.
 *
 * The repository is built from the database's DAOs so its constructor stays
 * unchanged. Everything here is application-scoped (@Singleton) — there's one
 * database, one settings store, one repository for the whole process.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        AppDatabase.get(context)

    @Provides
    @Singleton
    fun provideSettingsStore(@ApplicationContext context: Context): SettingsStore =
        SettingsStore(context)

    @Provides
    @Singleton
    fun provideRepository(db: AppDatabase): PlannerRepository =
        PlannerRepository(
            db.plannerItemDao(), db.tagDao(), db.cardioDao(),
            db.strengthDao(), db.mealDao(), db.bigReminderDao(), db.weekPresetDao(),
            db.todoTabDao(), db.todoGroupDao(), db.externalEventDao(), db.noteDao(), db.habitMarkDao(), db.habitReminderDao(), db.workSessionDao(), db.workBreakDao(), db.trackTaskDao(), db.taskEntryDao(), db.postureEventDao()
        )
}
