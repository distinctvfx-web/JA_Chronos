package com.routineplanner.app.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A free-form note (Google Keep style): a title and a long body. Notes are
 * independent of the planner/timeline — used for lists, lyrics, scratch text, etc.
 */
@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String = "",
    val body: String = "",
    val colorArgb: Long = 0,           // 0 = default surface
    val pinned: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val sortOrder: Int = 0,
    // Soft-delete: non-null = in the trash (millis when deleted). Trash keeps
    // notes until the user empties it manually.
    val deletedAt: Long? = null
)
