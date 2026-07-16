package com.routineplanner.app.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Unified item replacing the old RoutineBlock. The [type] (ROUTINE / REMINDER /
 * TODO) governs where it shows:
 *  - ROUTINE: only the routine timeline (has a time).
 *  - REMINDER: date only (no time); shows at top of Routine + Reminders + To-Do.
 *  - TODO: always in To-Do; also at top of Routine if it has a [date].
 *
 * Time model: [startMinute] is minutes-from-midnight for ROUTINE items.
 * Duration via [durationMinutes]; optional explicit [finishDate]/[finishMinute]
 * for multi-day or fixed-finish tasks (Google-Tasks-like).
 *
 * Recurrence uses RecurrencePreset name + custom unit/interval + weekday mask,
 * phased from [anchorDate].
 *
 * Reminders: up to 3 lead-time notifications, each "offset value + unit"
 * (HOUR/DAY/WEEK) encoded in [reminderOffsets] as CSV like "1:DAY,2:HOUR".
 *
 * [completedDates] CSV marks done-dates for recurring completion.
 */
@Entity(
    tableName = "planner_items",
    indices = [
        Index("date"),
        Index("type"),
        Index("todoTabId"),
        Index("groupId")
    ]
)
data class PlannerItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val type: String = "ROUTINE",          // ROUTINE | REMINDER | TODO
    val tagId: Long? = null,

    val startMinute: Int? = null,          // ROUTINE start; null otherwise
    val durationMinutes: Int = 30,
    val finishDate: String? = null,        // optional explicit finish (yyyy-MM-dd)
    val finishMinute: Int? = null,

    // For planner-sourced blocks: once the user drags it, the chosen start is
    // pinned here so re-syncing the Planner keeps the dragged time ("drag wins").
    val pinnedMinute: Int? = null,

    val date: String? = null,              // anchor/display date (yyyy-MM-dd)

    // Recurrence
    val recurrence: String = "NONE",       // RecurrencePreset name
    val customUnit: String? = null,        // RecurrenceUnit name for CUSTOM
    val customInterval: Int = 1,
    val weekdayMask: Int = 0,
    val anchorDate: String? = null,

    // Section override (planner items pick a section; derived otherwise)
    val sectionOverride: String? = null,   // DaySection name or null

    // Completion
    val completedDates: String = "",       // CSV yyyy-MM-dd
    val completed: Boolean = false,        // for non-recurring TODO/REMINDER

    // Recurring instances the user deleted individually ("this instance only").
    val excludedDates: String = "",        // CSV yyyy-MM-dd

    // Notifications
    val remindOverdue: Boolean = false,
    val reminderOffsets: String = "",      // CSV "value:UNIT" e.g. "1:DAY,2:HOUR"
    val notifiedKey: String = "",          // guard for last fired occurrence

    val notes: String = "",
    val sortOrder: Int = 0,

    // Link back to a Planner source (cardio/strength/meal) for sync.
    val sourceType: String? = null,
    val sourceId: Long? = null,

    // Which to-do tab this item belongs to (null = default "To-Do" tab).
    val todoTabId: Long? = null,

    // To-do extras: priority (0 none, 1 low, 2 med, 3 high) and optional group.
    val priority: Int = 0,
    val groupId: Long? = null,

    // Optional attachment to open from the task / its notification.
    // linkType: null | "FILE" (content/file URI) | "APP" (package name) | "URL".
    val linkType: String? = null,
    val linkUri: String? = null,           // URI string, package name, or URL
    val linkLabel: String? = null,         // display label (file name / app name)

    // Habit tracking: when true, this item is shown on the Habits page and its
    // done/skipped history is tracked. Dailies default this on.
    val trackHabit: Boolean = false
)
