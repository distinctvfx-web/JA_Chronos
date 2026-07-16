package com.routineplanner.app.data.dao

import androidx.room.*
import com.routineplanner.app.data.entity.*
import kotlinx.coroutines.flow.Flow

@Dao
interface PlannerItemDao {
    @Query("SELECT * FROM planner_items ORDER BY startMinute IS NULL, startMinute, sortOrder")
    fun observeAll(): Flow<List<PlannerItem>>
    @Query("SELECT * FROM planner_items") suspend fun getAll(): List<PlannerItem>
    @Query("SELECT * FROM planner_items WHERE id = :id") suspend fun getById(id: Long): PlannerItem?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(item: PlannerItem): Long
    @Update suspend fun update(item: PlannerItem)
    @Delete suspend fun delete(item: PlannerItem)
    @Query("DELETE FROM planner_items WHERE sourceType = :type AND sourceId = :id")
    suspend fun deleteBySource(type: String, id: Long)
    @Query("SELECT * FROM planner_items WHERE sourceType = :type AND sourceId = :id")
    suspend fun getBySource(type: String, id: Long): List<PlannerItem>
    @Query("UPDATE planner_items SET sortOrder = :order WHERE id = :id")
    suspend fun setSortOrder(id: Long, order: Int)
    /** Applies a full reorder in ONE transaction so observers see a single
     *  emission — per-row updates each emitted, making the list re-animate a
     *  cascade of partial orders right after a drag-and-drop ended. */
    @Transaction
    suspend fun setSortOrders(orderedIds: List<Long>) {
        orderedIds.forEachIndexed { index, id -> setSortOrder(id, index) }
    }
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tags ORDER BY sortOrder, label")
    fun observeAll(): Flow<List<TagEntity>>
    @Query("SELECT * FROM tags ORDER BY sortOrder, label") suspend fun getAll(): List<TagEntity>
    @Query("SELECT COUNT(*) FROM tags") suspend fun count(): Int
    @Query("SELECT * FROM tags WHERE label = :label LIMIT 1") suspend fun findByLabel(label: String): TagEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(tag: TagEntity): Long
    @Update suspend fun update(tag: TagEntity)
    @Delete suspend fun delete(tag: TagEntity)
}

@Dao
interface CardioDao {
    @Query("SELECT * FROM cardio_plan WHERE weekStart = :week ORDER BY dayIndex") fun observeWeek(week: String): Flow<List<CardioPlan>>
    @Query("SELECT * FROM cardio_plan WHERE weekStart = :week ORDER BY dayIndex") suspend fun getWeek(week: String): List<CardioPlan>
    @Query("SELECT * FROM cardio_plan") suspend fun getAll(): List<CardioPlan>
    @Query("SELECT * FROM cardio_plan WHERE enabled = 1") fun observeAllEnabled(): Flow<List<CardioPlan>>
    @Query("SELECT * FROM cardio_plan WHERE weekStart = :week AND dayIndex = :day LIMIT 1") suspend fun getByDay(week: String, day: Int): CardioPlan?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(plan: CardioPlan): Long
    @Delete suspend fun delete(plan: CardioPlan)
    @Query("DELETE FROM cardio_plan WHERE weekStart = :week") suspend fun deleteWeek(week: String)
}

@Dao
interface StrengthDao {
    @Query("SELECT * FROM strength_plan WHERE weekStart = :week ORDER BY dayIndex") fun observeWeek(week: String): Flow<List<StrengthPlan>>
    @Query("SELECT * FROM strength_plan WHERE weekStart = :week ORDER BY dayIndex") suspend fun getWeek(week: String): List<StrengthPlan>
    @Query("SELECT * FROM strength_plan") suspend fun getAll(): List<StrengthPlan>
    @Query("SELECT * FROM strength_plan WHERE enabled = 1") fun observeAllEnabled(): Flow<List<StrengthPlan>>
    @Query("SELECT * FROM strength_plan WHERE weekStart = :week AND dayIndex = :day LIMIT 1") suspend fun getByDay(week: String, day: Int): StrengthPlan?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(plan: StrengthPlan): Long
    @Delete suspend fun delete(plan: StrengthPlan)
    @Query("DELETE FROM strength_plan WHERE weekStart = :week") suspend fun deleteWeek(week: String)
}

@Dao
interface MealDao {
    @Query("SELECT * FROM meal_plan WHERE weekStart = :week") fun observeWeek(week: String): Flow<List<MealPlan>>
    @Query("SELECT * FROM meal_plan WHERE weekStart = :week") suspend fun getWeek(week: String): List<MealPlan>
    @Query("SELECT * FROM meal_plan") suspend fun getAll(): List<MealPlan>
    @Query("SELECT * FROM meal_plan WHERE weekStart = :week AND kind = :kind LIMIT 1") suspend fun getByKind(week: String, kind: String): MealPlan?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(plan: MealPlan): Long
    @Delete suspend fun delete(plan: MealPlan)
    @Query("DELETE FROM meal_plan WHERE weekStart = :week") suspend fun deleteWeek(week: String)
}

@Dao
interface BigReminderDao {
    @Query("SELECT * FROM big_reminders ORDER BY dueDate") fun observeAll(): Flow<List<BigReminder>>
    @Query("SELECT * FROM big_reminders") suspend fun getAll(): List<BigReminder>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(reminder: BigReminder): Long
    @Update suspend fun update(reminder: BigReminder)
    @Delete suspend fun delete(reminder: BigReminder)
}

@Dao
interface WeekPresetDao {
    @Query("SELECT * FROM week_presets ORDER BY name") fun observeAll(): Flow<List<WeekPreset>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(preset: WeekPreset): Long
    @Delete suspend fun delete(preset: WeekPreset)
}

@Dao
interface TodoTabDao {
    @Query("SELECT * FROM todo_tab ORDER BY sortOrder, id") fun observeAll(): Flow<List<TodoTab>>
    @Query("SELECT * FROM todo_tab ORDER BY sortOrder, id") suspend fun getAll(): List<TodoTab>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(tab: TodoTab): Long
    @Delete suspend fun delete(tab: TodoTab)
}

@Dao
interface TodoGroupDao {
    @Query("SELECT * FROM todo_group ORDER BY sortOrder, id") fun observeAll(): Flow<List<TodoGroup>>
    @Query("SELECT * FROM todo_group ORDER BY sortOrder, id") suspend fun getAll(): List<TodoGroup>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(group: TodoGroup): Long
    @Delete suspend fun delete(group: TodoGroup)
}

@Dao
interface ExternalEventDao {
    @Query("SELECT * FROM external_events WHERE date = :date") suspend fun getForDate(date: String): List<ExternalEventEntity>
    @Query("SELECT * FROM external_events") suspend fun getAll(): List<ExternalEventEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(events: List<ExternalEventEntity>)
    @Query("UPDATE external_events SET notified = 1 WHERE id = :id") suspend fun markNotified(id: String)
    // Replace the whole table contents with a fresh sync, preserving 'notified'
    // for events that still exist is handled in the repository layer.
    @Query("DELETE FROM external_events") suspend fun clear()
    @Query("DELETE FROM external_events WHERE date < :isoDate") suspend fun deleteBefore(isoDate: String)
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY pinned DESC, sortOrder, updatedAt DESC") fun observeAll(): Flow<List<NoteEntity>>
    @Query("SELECT * FROM notes WHERE id = :id") suspend fun getById(id: Long): NoteEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(note: NoteEntity): Long
    @Update suspend fun update(note: NoteEntity)
    @Delete suspend fun delete(note: NoteEntity)
    @Query("DELETE FROM notes WHERE deletedAt IS NOT NULL") suspend fun purgeDeleted()
}

@Dao
interface WorkSessionDao {
    @Query("SELECT * FROM work_session ORDER BY startMillis") fun observeAll(): Flow<List<WorkSession>>
    @Query("SELECT * FROM work_session WHERE endMillis IS NULL LIMIT 1") suspend fun open(): WorkSession?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(s: WorkSession): Long
    @Update suspend fun update(s: WorkSession)
    @Delete suspend fun delete(s: WorkSession)
}

@Dao
interface WorkBreakDao {
    @Query("SELECT * FROM work_break ORDER BY startMillis") fun observeAll(): Flow<List<WorkBreak>>
    @Query("SELECT * FROM work_break WHERE endMillis IS NULL LIMIT 1") suspend fun open(): WorkBreak?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(b: WorkBreak): Long
    @Update suspend fun update(b: WorkBreak)
    @Delete suspend fun delete(b: WorkBreak)
    @Query("DELETE FROM work_break WHERE sessionId = :sessionId") suspend fun deleteForSession(sessionId: Long)
}

@Dao
interface TrackTaskDao {
    @Query("SELECT * FROM track_task WHERE archived = 0 ORDER BY name") fun observeAll(): Flow<List<TrackTask>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(t: TrackTask): Long
    @Update suspend fun update(t: TrackTask)
    @Delete suspend fun delete(t: TrackTask)
}

@Dao
interface TaskEntryDao {
    @Query("SELECT * FROM task_entry ORDER BY startMillis") fun observeAll(): Flow<List<TaskEntry>>
    @Query("SELECT * FROM task_entry WHERE endMillis IS NULL LIMIT 1") suspend fun open(): TaskEntry?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: TaskEntry): Long
    @Update suspend fun update(e: TaskEntry)
    @Delete suspend fun delete(e: TaskEntry)
}

@Dao
interface PostureEventDao {
    @Query("SELECT * FROM posture_event ORDER BY millis") fun observeAll(): Flow<List<PostureEvent>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(p: PostureEvent): Long
    @Query("DELETE FROM posture_event WHERE sessionId = :sessionId") suspend fun deleteForSession(sessionId: Long)
}

@Dao
interface HabitReminderDao {
    @Query("SELECT * FROM habit_reminder") fun observeAll(): Flow<List<HabitReminder>>
    @Query("SELECT * FROM habit_reminder") suspend fun getAllOnce(): List<HabitReminder>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(r: HabitReminder)
    @Query("DELETE FROM habit_reminder WHERE habitKey = :key") suspend fun clear(key: String)
}

@Dao
interface HabitMarkDao {
    @Query("SELECT * FROM habit_mark") fun observeAll(): Flow<List<HabitMark>>
    @Query("SELECT * FROM habit_mark WHERE habitKey = :key") suspend fun forHabit(key: String): List<HabitMark>
    @Query("SELECT * FROM habit_mark") suspend fun getAllOnce(): List<HabitMark>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(mark: HabitMark)
    @Query("DELETE FROM habit_mark WHERE habitKey = :key AND date = :date") suspend fun clear(key: String, date: String)
}
