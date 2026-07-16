package com.routineplanner.app.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** One work day session: Start work → End work. endMillis null = clocked in. */
@Entity(tableName = "work_session")
data class WorkSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,                 // ISO date the session STARTED on
    val startMillis: Long,
    val endMillis: Long? = null
)

/** A break inside a session (lunch or misc). endMillis null = on break. */
@Entity(tableName = "work_break")
data class WorkBreak(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val type: String,                 // "LUNCH" | "MISC"
    val startMillis: Long,
    val endMillis: Long? = null
)

/** A named thing you log time against ("Client A", "Emails", …). */
@Entity(tableName = "track_task")
data class TrackTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val archived: Boolean = false
)

/** One timed stint on a task. endMillis null = currently running. */
@Entity(tableName = "task_entry")
data class TaskEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val sessionId: Long? = null,
    val startMillis: Long,
    val endMillis: Long? = null
)

/** A sit↔stand switch. Standing totals are derived by pairing these in order. */
@Entity(tableName = "posture_event")
data class PostureEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val millis: Long,
    val standing: Boolean            // true = switched TO standing at [millis]
)
