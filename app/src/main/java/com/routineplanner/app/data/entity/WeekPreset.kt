package com.routineplanner.app.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A saved snapshot of the planner (cardio + strength + meals), re-applicable to
 * the current week. [payload] is a line-based encoding produced by
 * PresetCodec — robust and dependency-free.
 */
@Entity(tableName = "week_presets")
data class WeekPreset(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val payload: String,
    val createdAt: String = ""
)
