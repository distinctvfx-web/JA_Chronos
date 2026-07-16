package com.routineplanner.app.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A synced external (Google) calendar event, persisted so the notification
 * worker can read it (the in-memory copy in the ViewModel isn't visible to a
 * background WorkManager job). Rewritten wholesale on each sync.
 *
 * [date] is stored as an ISO yyyy-MM-dd string for easy querying by day.
 * [notified] flips true once we've raised a reminder for it, so we don't repeat.
 */
@Entity(
    tableName = "external_events",
    indices = [Index("date")]
)
data class ExternalEventEntity(
    @PrimaryKey val id: String,
    val title: String,
    val date: String,            // ISO yyyy-MM-dd
    val startMinute: Int?,       // null = all-day
    val source: String,
    val notified: Boolean = false
)
