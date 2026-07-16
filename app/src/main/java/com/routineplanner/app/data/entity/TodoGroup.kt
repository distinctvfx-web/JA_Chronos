package com.routineplanner.app.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** A collapsible group of to-do items (created via multi-select → "Group"). */
@Entity(tableName = "todo_group")
data class TodoGroup(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val tabId: Long? = null,       // which tab the group lives in (null = default)
    val collapsed: Boolean = false,
    val sortOrder: Int = 0
)
