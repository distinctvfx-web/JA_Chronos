package com.routineplanner.app.util

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale

object DateUtil {
    val ISO: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** Global week-start preference. true = weeks start Monday (default),
     *  false = weeks start Sunday. Set at app start from the persisted setting.
     *  Affects week view, month grids, all calendar popups and the mini-calendar. */
    @Volatile var weekStartsMonday: Boolean = true

    fun today(): LocalDate = LocalDate.now()
    fun todayIso(): String = today().format(ISO)
    fun parse(iso: String): LocalDate = LocalDate.parse(iso, ISO)
    fun parseOrNull(iso: String?): LocalDate? =
        iso?.let { runCatching { LocalDate.parse(it, ISO) }.getOrNull() }
    fun format(date: LocalDate): String = date.format(ISO)

    /** Index of [date] within the week (0 = the week-start day). */
    fun weekdayIndex(date: LocalDate): Int {
        val v = date.dayOfWeek.value % 7   // Mon=1..Sun=7 → Sun=0
        return if (weekStartsMonday) (date.dayOfWeek.value - 1) else v
    }

    /** Monday-based weekday index (Mon=0 … Sun=6), independent of the user's
     *  week-start display preference. Activity plans (cardio/strength/meals) are
     *  always stored Monday-based, so reads must use this, not [weekdayIndex]. */
    fun mondayIndex(date: LocalDate): Int = date.dayOfWeek.value - 1

    /** The day-of-week names in the user's week order (length 7). */
    fun weekDayNames(): List<String> {
        val mon = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        val sun = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        return if (weekStartsMonday) mon else sun
    }

    fun prettyDate(iso: String): String =
        parseOrNull(iso)?.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy")) ?: iso

    /**
     * Start of the week containing [date] for DISPLAY, honouring the user's
     * week-start preference (may be a Sunday).
     *
     * Do NOT use this to key activity plans — see [planWeekStart].
     */
    fun monday(date: LocalDate): LocalDate =
        if (weekStartsMonday) date.with(java.time.DayOfWeek.MONDAY)
        else {
            // Sunday-start: step back to the most recent Sunday.
            val back = date.dayOfWeek.value % 7   // Sun=0, Mon=1..Sat=6
            date.minusDays(back.toLong())
        }

    /**
     * The TRUE Monday of [date]'s week, regardless of the display preference.
     *
     * Cardio/strength/meal plans are stored Monday-based (dayIndex 0 = Monday)
     * and their generated items are computed as weekStart + dayIndex. Keying them
     * off [monday] meant that for a SUNDAY-start user the key was a Sunday — so
     * every "Monday" workout was generated on Sunday and the whole plan grid was
     * shifted a day earlier.
     */
    fun planWeekStart(date: LocalDate): LocalDate =
        date.with(java.time.DayOfWeek.MONDAY)

    fun daysUntil(iso: String): Long? =
        parseOrNull(iso)?.let { ChronoUnit.DAYS.between(today(), it) }

    /** Number of leading blank cells before the 1st of a month in a calendar
     *  grid, honoring the week-start preference. */
    fun leadingBlanks(firstOfMonth: LocalDate): Int = weekdayIndex(firstOfMonth)

    /** ISO week number for the "Week N" header. */
    fun weekOfYear(date: LocalDate): Int =
        date.get(WeekFields.of(Locale.getDefault()).weekOfWeekBasedYear())
}

object TimeUtil {
    /** Global time-format preference. true = 24-hour (default), false = am/pm.
     *  Set once at app start from the persisted setting. */
    @Volatile var use24Hour: Boolean = true

    /** Primary label, honoring the user's 24h/am-pm preference. */
    fun label(minute: Int): String = if (use24Hour) label24(minute) else labelAmPm(minute)

    private fun labelAmPm(minute: Int): String {
        val h24 = (minute / 60) % 24
        val m = minute % 60
        val ampm = if (h24 < 12) "am" else "pm"
        var h = h24 % 12
        if (h == 0) h = 12
        return "%02d:%02d%s".format(h, m, ampm)
    }
    /** 24-hour label, e.g. "13:30" / "08:00". For the timeline axis. */
    fun label24(minute: Int): String {
        val h = (minute / 60) % 24
        val m = minute % 60
        return "%02d:%02d".format(h, m)
    }

    fun shortLabel(minute: Int): String {
        if (use24Hour) return label24(minute)
        val h24 = (minute / 60) % 24
        val m = minute % 60
        val ampm = if (h24 < 12) "am" else "pm"
        var h = h24 % 12; if (h == 0) h = 12
        // Always include minutes so it never contracts to e.g. "09pm".
        return "%02d:%02d%s".format(h, m, ampm)
    }
    fun snapToHalfHour(minute: Int): Int = (Math.round(minute / 30.0) * 30).toInt().coerceIn(0, 1410)
    fun snapTo15(minute: Int): Int = (Math.round(minute / 15.0) * 15).toInt().coerceIn(0, 1425)
}
