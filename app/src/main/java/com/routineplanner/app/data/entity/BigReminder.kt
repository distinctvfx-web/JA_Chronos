package com.routineplanner.app.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Big reminder / timeline event (mortgage, WoF, rego…). Has its own page with a
 * month calendar + countdown chips. Also surfaces at the top of Routine and in
 * To-Do per the item-type rules (these are conceptually "REMINDER" type but kept
 * in their own table since they carry cost + calendar semantics).
 *
 * Up to 3 lead notifications via [reminderOffsets] CSV ("value:UNIT").
 */
@Entity(tableName = "big_reminders")
data class BigReminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val dueDate: String,                 // yyyy-MM-dd
    val cost: Double? = null,
    val tagId: Long? = null,
    val notes: String = "",
    val recurrenceMonths: Int = 0,       // 0 one-off
    val reminderOffsets: String = "7:DAY", // CSV value:UNIT, up to 3
    val completed: Boolean = false,
    val notifiedKey: String = ""
)
