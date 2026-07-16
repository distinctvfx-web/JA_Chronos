package com.routineplanner.app.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A single day's status for a tracked habit. The habit is identified by a stable
 * [habitKey]:
 *   - "cardio"            → the Cardio workout habit (aggregate)
 *   - "strength"          → the Strength workout habit (aggregate)
 *   - "daily:<itemId>"    → a specific daily to-do item
 *   - "item:<itemId>"     → any item flagged "track as habit"
 *
 * [status] is "DONE" or "SKIPPED". Absence of a row for a scheduled day (in the
 * past) is treated as "missed" by the UI; a future scheduled day is "upcoming".
 */
@Entity(tableName = "habit_mark", primaryKeys = ["habitKey", "date"])
data class HabitMark(
    val habitKey: String,
    val date: String,        // yyyy-MM-dd
    val status: String       // DONE | SKIPPED
)
