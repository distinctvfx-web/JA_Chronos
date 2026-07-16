package com.routineplanner.app.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A user-defined tab in the To-Do list. The built-in "To-Do" tab is represented
 * by items with todoTabId == null, so tabs here are the EXTRA ones the user adds.
 */
@Entity(tableName = "todo_tab")
data class TodoTab(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorArgb: Long = 0xFF6B7280,
    val sortOrder: Int = 0,
    /** Which auto-categoriser applies to tasks added to this tab:
     *  "NONE", "GENERIC" (default), or "GROCERIES". */
    val autoCategorize: String = "GENERIC",
    /** Pinned lists show in the "Pinned" section at the top of the Tasks grid. */
    val pinned: Boolean = false
)
