package com.routineplanner.app.data

import androidx.compose.ui.graphics.Color

/**
 * Named sections of the day. Section boundaries are CUSTOMIZABLE (persisted in
 * SettingsStore and pushed into [Boundaries] at startup / when changed). The enum
 * carries each section's default start minute, label and rail color; the live
 * start/end used everywhere comes from [Boundaries].
 *
 * Default boundaries (minutes from midnight):
 *   Morning   07:00
 *   Lunch     12:00
 *   Afternoon 13:00
 *   Dinner    17:00
 *   Evening   18:00
 *   Night     21:00
 */
enum class DaySection(
    val label: String,
    val defaultStart: Int,
    val rail: Color
) {
    MORNING("Morning", 420, Color(0xFF23A866)),
    LUNCH("Lunch", 720, Color(0xFFCA9C10)),
    AFTERNOON("Afternoon", 780, Color(0xFFEA7A26)),
    DINNER("Dinner", 1020, Color(0xFFE0526E)),
    EVENING("Evening", 1080, Color(0xFF8654D4)),
    NIGHT("Night", 1260, Color(0xFF3B6CA8));

    /** Live start minute (from customizable boundaries). */
    val startMinute: Int get() = Boundaries.start(this)
    /** Live end minute = next section's start, or day end for the last one. */
    val endMinute: Int get() = Boundaries.end(this)
    /** A sensible default start time when an item is assigned to this section. */
    val defaultMinute: Int get() = startMinute

    companion object {
        fun fromMinute(minute: Int): DaySection {
            val m = ((minute % 1440) + 1440) % 1440
            // Walk sections in start order; pick the last whose start <= m.
            val ordered = entries.sortedBy { it.startMinute }
            var sec = ordered.last()  // wrap: before first section counts as night
            for (s in ordered) { if (m >= s.startMinute) sec = s }
            return sec
        }

        fun fromName(name: String?): DaySection =
            entries.firstOrNull { it.name == name } ?: MORNING
    }
}

/**
 * Holds the live, user-customizable section boundaries plus the visible day
 * window (start/end). Updated from SettingsStore. Reads are cheap and lock-free
 * (volatile array); writes happen rarely (settings changes).
 */
object Boundaries {
    @Volatile private var starts: IntArray =
        DaySection.entries.map { it.defaultStart }.toIntArray()
    @Volatile var dayStart: Int = 300    // 05:00 default visible start
    @Volatile var dayEnd: Int = 1380     // 23:00 default visible end

    fun start(sec: DaySection): Int = starts[sec.ordinal]

    fun end(sec: DaySection): Int {
        val s = starts[sec.ordinal]
        // End = the smallest section-start greater than this one, else dayEnd.
        val next = starts.filter { it > s }.minOrNull() ?: dayEnd.coerceAtLeast(s + 30)
        return next
    }

    /**
     * Push new boundaries (one per section, in enum order).
     *
     * Sanitised: a persisted CSV from an older build (or a hand-edited backup)
     * could be out of order, which scrambles section identity — see [setStart].
     */
    fun setStarts(values: IntArray) {
        if (values.size != DaySection.entries.size) return
        val a = values.copyOf()
        for (i in a.indices) {
            a[i] = a[i].coerceIn(0, 1440)
            if (i > 0) a[i] = a[i].coerceAtLeast(a[i - 1] + 15)
        }
        starts = a
    }
    /**
     * Set one section's start, keeping the sequence MONOTONIC.
     *
     * Nothing validated the ordering before, so dragging (say) Evening earlier
     * than Morning left the starts out of order. `fromMinute` walks sections in
     * start order and picks the last one whose start <= the minute, so section
     * identity silently swapped: items assigned to Evening rendered in the
     * morning band, and a section could end before it began.
     *
     * A section is clamped between its neighbours, leaving each at least 15
     * minutes wide.
     */
    fun setStart(sec: DaySection, minute: Int) {
        val a = starts.copyOf()
        val i = sec.ordinal
        val lower = if (i == 0) 0 else a[i - 1] + 15
        val upper = if (i == a.lastIndex) 1440 else a[i + 1] - 15
        a[i] = minute.coerceIn(0, 1440).coerceIn(lower, maxOf(lower, upper))
        starts = a
    }
    fun setDayWindow(startMin: Int, endMin: Int) {
        dayStart = startMin.coerceIn(0, 1380)
        dayEnd = endMin.coerceIn(dayStart + 60, 1440)
    }
    fun startsCsv(): String = starts.joinToString(",")
    fun loadStartsCsv(csv: String?) {
        val parts = csv?.split(",")?.mapNotNull { it.trim().toIntOrNull() } ?: return
        if (parts.size == DaySection.entries.size) starts = parts.toIntArray()
    }
}
