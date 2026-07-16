package com.routineplanner.app.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * User-manageable tag. Color stored as an ARGB Long so Room can persist it.
 * [builtIn] tags are seeded on first run and can be recolored/renamed but are
 * restored if all tags are deleted.
 */
@Entity(tableName = "tags")
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val colorArgb: Long,
    val sortOrder: Int = 0,
    val builtIn: Boolean = false
)
