package com.routineplanner.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.routineplanner.app.data.dao.*
import com.routineplanner.app.data.entity.*

@Database(
    entities = [
        PlannerItem::class,
        TagEntity::class,
        CardioPlan::class,
        StrengthPlan::class,
        MealPlan::class,
        BigReminder::class,
        WeekPreset::class,
        TodoTab::class,
        TodoGroup::class,
        ExternalEventEntity::class,
        NoteEntity::class,
        HabitMark::class,
        HabitReminder::class,
        WorkSession::class,
        WorkBreak::class,
        TrackTask::class,
        TaskEntry::class,
        PostureEvent::class
    ],
    version = 21,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun plannerItemDao(): PlannerItemDao
    abstract fun tagDao(): TagDao
    abstract fun cardioDao(): CardioDao
    abstract fun strengthDao(): StrengthDao
    abstract fun mealDao(): MealDao
    abstract fun bigReminderDao(): BigReminderDao
    abstract fun weekPresetDao(): WeekPresetDao
    abstract fun todoTabDao(): TodoTabDao
    abstract fun todoGroupDao(): TodoGroupDao
    abstract fun externalEventDao(): ExternalEventDao
    abstract fun noteDao(): NoteDao
    abstract fun habitMarkDao(): HabitMarkDao
    abstract fun habitReminderDao(): HabitReminderDao
    abstract fun workSessionDao(): WorkSessionDao
    abstract fun workBreakDao(): WorkBreakDao
    abstract fun trackTaskDao(): TrackTaskDao
    abstract fun taskEntryDao(): TaskEntryDao
    abstract fun postureEventDao(): PostureEventDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        // Real migrations preserve user data across upgrades. Add one entry per
        // schema change from here on so data is never wiped on update.
        // 8 → 9: MealPlan gained a `daySections` column (per-day time of day).
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE meal_plan ADD COLUMN daySections TEXT NOT NULL DEFAULT ''")
            }
        }
        // 9 → 10: To-Do tabs — new table + a todoTabId column on planner_items.
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE planner_items ADD COLUMN todoTabId INTEGER")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS todo_tab (
                        id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
                        name TEXT NOT NULL,
                        colorArgb INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }
        // 10 → 11: to-do priority + group fields, and a todo_group table.
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE planner_items ADD COLUMN priority INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE planner_items ADD COLUMN groupId INTEGER")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS todo_group (
                        id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
                        name TEXT NOT NULL,
                        tabId INTEGER,
                        collapsed INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }

        // 11 → 12: add indices on planner_items columns used for frequent
        // filtering (date, type, todoTabId, groupId). Index names MUST match
        // Room's convention (index_<table>_<column>) so the validated schema
        // lines up and the migration is accepted.
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_planner_items_date ON planner_items(date)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_planner_items_type ON planner_items(type)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_planner_items_todoTabId ON planner_items(todoTabId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_planner_items_groupId ON planner_items(groupId)")
            }
        }

        // 12 → 13: add the external_events table (persisted Google events so the
        // notification worker can read them). Column types/nullability and the
        // index name MUST match what Room generates for ExternalEventEntity.
        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS external_events (" +
                        "id TEXT NOT NULL, " +
                        "title TEXT NOT NULL, " +
                        "date TEXT NOT NULL, " +
                        "startMinute INTEGER, " +
                        "source TEXT NOT NULL, " +
                        "notified INTEGER NOT NULL DEFAULT 0, " +
                        "PRIMARY KEY(id))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_external_events_date ON external_events(date)")
            }
        }

        // 13 → 14: add optional link columns to planner_items (file/app/URL to
        // open from a task and its notification). Nullable TEXT, default null.
        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE planner_items ADD COLUMN linkType TEXT")
                db.execSQL("ALTER TABLE planner_items ADD COLUMN linkUri TEXT")
                db.execSQL("ALTER TABLE planner_items ADD COLUMN linkLabel TEXT")
            }
        }

        // 14 → 15: add the notes table.
        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS notes (" +
                        "id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, " +
                        "title TEXT NOT NULL DEFAULT '', " +
                        "body TEXT NOT NULL DEFAULT '', " +
                        "colorArgb INTEGER NOT NULL DEFAULT 0, " +
                        "pinned INTEGER NOT NULL DEFAULT 0, " +
                        "updatedAt INTEGER NOT NULL DEFAULT 0, " +
                        "sortOrder INTEGER NOT NULL DEFAULT 0)"
                )
            }
        }

        // 15 → 16: per-tab auto-categorise mode on todo_tab.
        private val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE todo_tab ADD COLUMN autoCategorize TEXT NOT NULL DEFAULT 'GENERIC'")
            }
        }

        // 16 → 17: habit tracking — add trackHabit to items + habit_mark table.
        private val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE planner_items ADD COLUMN trackHabit INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS habit_mark (habitKey TEXT NOT NULL, date TEXT NOT NULL, status TEXT NOT NULL, PRIMARY KEY(habitKey, date))")
            }
        }

        // 17 → 18: notes trash — nullable deletedAt column for soft delete.
        private val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notes ADD COLUMN deletedAt INTEGER")
            }
        }

        // 18 → 19: pinnable to-do lists (Keep-style grid "Pinned" section).
        private val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE todo_tab ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
            }
        }

        // 19 → 20: per-habit reminder times.
        private val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS habit_reminder (habitKey TEXT NOT NULL PRIMARY KEY, minuteOfDay INTEGER NOT NULL)")
            }
        }

        // 20 → 21: work time tracking (sessions, breaks, tasks, posture).
        private val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS work_session (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, date TEXT NOT NULL, startMillis INTEGER NOT NULL, endMillis INTEGER)")
                db.execSQL("CREATE TABLE IF NOT EXISTS work_break (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, sessionId INTEGER NOT NULL, type TEXT NOT NULL, startMillis INTEGER NOT NULL, endMillis INTEGER)")
                db.execSQL("CREATE TABLE IF NOT EXISTS track_task (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, archived INTEGER NOT NULL DEFAULT 0)")
                db.execSQL("CREATE TABLE IF NOT EXISTS task_entry (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, taskId INTEGER NOT NULL, sessionId INTEGER, startMillis INTEGER NOT NULL, endMillis INTEGER)")
                db.execSQL("CREATE TABLE IF NOT EXISTS posture_event (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, sessionId INTEGER NOT NULL, millis INTEGER NOT NULL, standing INTEGER NOT NULL)")
            }
        }

        private val ALL_MIGRATIONS = arrayOf(MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21)

        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "routine_planner.db"
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    // Destructive fallback is allowed ONLY for the ancient
                    // pre-migration schemas (v1–v7) that never shipped a real
                    // upgrade path. For every version from 8 onward we provide a
                    // proper migration, so a MISSING migration on a future bump
                    // will crash in testing (caught immediately) instead of
                    // silently wiping a real user's data on update.
                    .fallbackToDestructiveMigrationFrom(1, 2, 3, 4, 5, 6, 7)
                    .build().also { INSTANCE = it }
            }
    }
}
