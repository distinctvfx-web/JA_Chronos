package com.routineplanner.app.sync

import java.time.LocalDate

/**
 * A calendar event imported from an external source (Google Calendar), in a
 * neutral shape so the rest of the app never depends on Google's types.
 * Read-only: these are displayed as overlays, never edited or written back
 * (in the current read-only sync mode).
 */
data class ExternalEvent(
    val id: String,
    val title: String,
    val date: LocalDate,
    val startMinute: Int?,        // minutes from midnight; null = all-day
    val endMinute: Int?,
    val allDay: Boolean,
    val location: String? = null,
    val source: String = "Google",
    val sourceColorArgb: Long? = null,   // calendar's own Google color, if known
    val htmlLink: String? = null         // link to open the event in Google Calendar
)

/** Direction of sync the user has chosen. */
enum class SyncMode {
    OFF,            // no syncing
    READ_ONLY,      // Google -> app (import/display only)
    TWO_WAY         // import + export (reserved; not yet implemented)
}
