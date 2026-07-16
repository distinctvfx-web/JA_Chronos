package com.routineplanner.app.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A per-habit reminder: fire at [minuteOfDay] on every day the habit is
 * scheduled. Keyed by the habit's stable key ("cardio", "strength",
 * "daily:<id>", "item:<id>").
 */
@Entity(tableName = "habit_reminder")
data class HabitReminder(
    @PrimaryKey val habitKey: String,
    val minuteOfDay: Int
)
