package com.routineplanner.app.data

import java.time.LocalDate

/**
 * Flexible recurrence. The dropdown presets map onto a (unit, interval) pair so
 * we don't need a separate branch for each. CUSTOM lets the user pick any
 * interval 1–32 of DAY/WEEK/MONTH/YEAR. WEEKLY_DAYS uses a weekday bitmask
 * (e.g. "Mon/Wed/Fri") rather than a fixed interval.
 */
enum class RecurrenceUnit { DAY, WEEK, MONTH, YEAR }

enum class RecurrencePreset(
    val label: String,
    val unit: RecurrenceUnit?,
    val interval: Int
) {
    NONE("Does not repeat", null, 0),
    DAILY("Every day", RecurrenceUnit.DAY, 1),
    EVERY_SECOND_DAY("Every second day", RecurrenceUnit.DAY, 2),
    WEEKLY("Weekly", RecurrenceUnit.WEEK, 1),
    FORTNIGHTLY("Fortnightly", RecurrenceUnit.WEEK, 2),
    MONTHLY("Monthly", RecurrenceUnit.MONTH, 1),
    BIMONTHLY("Bimonthly", RecurrenceUnit.MONTH, 2),
    QUARTERLY("Quarterly", RecurrenceUnit.MONTH, 3),
    SIX_MONTHLY("Six monthly", RecurrenceUnit.MONTH, 6),
    ANNUALLY("Annually", RecurrenceUnit.YEAR, 1),
    WEEKLY_DAYS("Weekly on…", RecurrenceUnit.WEEK, 1),
    CUSTOM("Custom…", null, 0);

    companion object {
        fun fromName(name: String?): RecurrencePreset =
            entries.firstOrNull { it.name == name } ?: NONE
    }
}

/**
 * Resolved recurrence stored on an entity:
 *  - [preset]: the chosen preset name
 *  - [customUnit]/[customInterval]: only meaningful for CUSTOM
 *  - [weekdayMask]: only meaningful for WEEKLY_DAYS
 *  - [anchorDate]: the first occurrence date (yyyy-MM-dd), used to phase
 *    interval-based recurrences.
 */
object RecurrenceEngine {

    fun describe(
        preset: RecurrencePreset,
        customUnit: RecurrenceUnit?,
        customInterval: Int,
        weekdayMask: Int
    ): String = when (preset) {
        RecurrencePreset.WEEKLY_DAYS -> {
            val days = Weekdays.NAMES.filterIndexed { i, _ -> Weekdays.isSet(weekdayMask, i) }
            if (days.isEmpty()) "Weekly" else days.joinToString("/")
        }
        RecurrencePreset.CUSTOM -> {
            val u = (customUnit ?: RecurrenceUnit.DAY).name.lowercase()
            if (customInterval <= 1) "Every $u" else "Every $customInterval ${u}s"
        }
        else -> preset.label
    }

    /** Does an occurrence fall on [date] given the rule and its anchor? */
    fun occursOn(
        date: LocalDate,
        anchor: LocalDate?,
        preset: RecurrencePreset,
        customUnit: RecurrenceUnit?,
        customInterval: Int,
        weekdayMask: Int
    ): Boolean {
        when (preset) {
            RecurrencePreset.NONE -> return anchor != null && date == anchor
            RecurrencePreset.WEEKLY_DAYS -> {
                // An occurrence can't predate the rule. Without this, a Mon/Wed/Fri
                // task created on a Friday counted every PAST Monday as a missed
                // occurrence — silently wrecking habit streaks and history.
                if (anchor != null && date.isBefore(anchor)) return false
                return Weekdays.isSet(weekdayMask, DateUtilWeekday(date))
            }
            else -> { /* fall through to interval logic */ }
        }
        val a = anchor ?: return false
        if (date.isBefore(a)) return false
        val unit = if (preset == RecurrencePreset.CUSTOM) (customUnit ?: RecurrenceUnit.DAY) else preset.unit!!
        val interval = if (preset == RecurrencePreset.CUSTOM) customInterval.coerceAtLeast(1) else preset.interval
        return when (unit) {
            RecurrenceUnit.DAY -> {
                val days = java.time.temporal.ChronoUnit.DAYS.between(a, date)
                days % interval == 0L
            }
            RecurrenceUnit.WEEK -> {
                val days = java.time.temporal.ChronoUnit.DAYS.between(a, date)
                days % (interval * 7L) == 0L
            }
            RecurrenceUnit.MONTH -> {
                // Clamp to the last day of a short month: an anchor on the 31st
                // used to SKIP February and April entirely (a monthly bill would
                // fire only 7 times a year). The occurrence lands on the 28th/30th
                // instead, which is what every calendar app does.
                val target = a.dayOfMonth.coerceAtMost(date.lengthOfMonth())
                if (date.dayOfMonth != target) false
                else {
                    val months = java.time.temporal.ChronoUnit.MONTHS.between(
                        a.withDayOfMonth(1), date.withDayOfMonth(1)
                    )
                    months % interval == 0L
                }
            }
            RecurrenceUnit.YEAR -> {
                // Same clamp for 29 Feb on non-leap years (→ 28 Feb).
                if (date.monthValue != a.monthValue) false
                else {
                    val target = a.dayOfMonth.coerceAtMost(date.lengthOfMonth())
                    if (date.dayOfMonth != target) false
                    else {
                        val years = (date.year - a.year).toLong()
                        years % interval == 0L
                    }
                }
            }
        }
    }

    private fun DateUtilWeekday(date: LocalDate): Int = date.dayOfWeek.value - 1
}

/**
 * Weekday bitmask helpers. Bit 0 = Monday … bit 6 = Sunday.
 */
object Weekdays {
    val NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    const val ALL = 0b1111111
    const val WEEKDAYS_ONLY = 0b0011111

    fun isSet(mask: Int, dayIndex: Int): Boolean = (mask shr dayIndex) and 1 == 1
    fun toggle(mask: Int, dayIndex: Int): Int = mask xor (1 shl dayIndex)
    fun count(mask: Int): Int = (0..6).count { isSet(mask, it) }
}
