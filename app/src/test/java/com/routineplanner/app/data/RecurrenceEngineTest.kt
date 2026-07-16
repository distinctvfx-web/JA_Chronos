package com.routineplanner.app.data

import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The recurrence engine decides what appears on the timeline, what a habit was
 * "scheduled" for, and when reminders fire. A bug here is invisible in the UI
 * and corrupts history quietly — which is exactly what the first two tests below
 * caught in the wild.
 */
class RecurrenceEngineTest {

    private fun on(
        date: String,
        anchor: String?,
        preset: RecurrencePreset,
        unit: RecurrenceUnit? = null,
        interval: Int = 1,
        mask: Int = 0
    ) = RecurrenceEngine.occursOn(
        LocalDate.parse(date),
        anchor?.let { LocalDate.parse(it) },
        preset, unit, interval, mask)

    // Weekdays.isSet uses a ZERO-based index: DateUtilWeekday = dayOfWeek.value - 1,
    // so Monday is bit 0 … Sunday is bit 6.
    private fun maskOf(vararg days: java.time.DayOfWeek): Int {
        var m = 0
        days.forEach { m = m or (1 shl (it.value - 1)) }
        return m
    }

    // ── REGRESSION: an occurrence must never predate its own rule ──

    @Test
    fun `weekly-days does not occur before the anchor`() {
        // "Gym", Mon/Wed/Fri, created Friday 10 Jul 2026.
        val mask = maskOf(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.WEDNESDAY,
            java.time.DayOfWeek.FRIDAY)
        // A Monday BEFORE it existed must not count — this used to return true and
        // showed up as a "missed" day, wrecking habit streaks.
        assertFalse(on("2026-06-01", "2026-07-10", RecurrencePreset.WEEKLY_DAYS, mask = mask))
        // The anchor day itself, and later matching days, do occur.
        assertTrue(on("2026-07-10", "2026-07-10", RecurrencePreset.WEEKLY_DAYS, mask = mask))
        assertTrue(on("2026-07-13", "2026-07-10", RecurrencePreset.WEEKLY_DAYS, mask = mask))
    }

    @Test
    fun `weekly-days ignores non-selected weekdays`() {
        val mask = maskOf(java.time.DayOfWeek.MONDAY)
        assertFalse(on("2026-07-14", "2026-07-01", RecurrencePreset.WEEKLY_DAYS, mask = mask))
    }

    // ── REGRESSION: month-end anchors used to skip short months ──

    @Test
    fun `monthly on the 31st clamps to shorter months`() {
        // A bill anchored on 31 Jan must still fire in February and April,
        // clamped to the last day — it used to be skipped entirely.
        assertTrue(on("2026-02-28", "2026-01-31", RecurrencePreset.MONTHLY))
        assertTrue(on("2026-03-31", "2026-01-31", RecurrencePreset.MONTHLY))
        assertTrue(on("2026-04-30", "2026-01-31", RecurrencePreset.MONTHLY))
        // Mid-month days still don't match.
        assertFalse(on("2026-02-15", "2026-01-31", RecurrencePreset.MONTHLY))
    }

    @Test
    fun `monthly on a safe day is unaffected by the clamp`() {
        assertTrue(on("2026-08-15", "2026-01-15", RecurrencePreset.MONTHLY))
        assertFalse(on("2026-08-16", "2026-01-15", RecurrencePreset.MONTHLY))
    }

    @Test
    fun `annually on 29 Feb falls back to 28 Feb in a non-leap year`() {
        // 2028 is a leap year; 2027 is not.
        assertTrue(on("2027-02-28", "2024-02-29", RecurrencePreset.ANNUALLY))
        assertTrue(on("2028-02-29", "2024-02-29", RecurrencePreset.ANNUALLY))
    }

    // ── Core behaviour ──

    @Test
    fun `none occurs only on its own date`() {
        assertTrue(on("2026-07-13", "2026-07-13", RecurrencePreset.NONE))
        assertFalse(on("2026-07-14", "2026-07-13", RecurrencePreset.NONE))
    }

    @Test
    fun `nothing occurs before its anchor`() {
        assertFalse(on("2026-07-01", "2026-07-13", RecurrencePreset.DAILY))
        assertFalse(on("2026-07-01", "2026-07-13", RecurrencePreset.MONTHLY))
    }

    @Test
    fun `daily occurs every day from the anchor`() {
        assertTrue(on("2026-07-13", "2026-07-13", RecurrencePreset.DAILY))
        assertTrue(on("2026-07-14", "2026-07-13", RecurrencePreset.DAILY))
        assertTrue(on("2026-09-01", "2026-07-13", RecurrencePreset.DAILY))
    }

    @Test
    fun `custom every 3 days lands on multiples only`() {
        assertTrue(on("2026-07-13", "2026-07-13", RecurrencePreset.CUSTOM,
            RecurrenceUnit.DAY, 3))
        assertFalse(on("2026-07-14", "2026-07-13", RecurrencePreset.CUSTOM,
            RecurrenceUnit.DAY, 3))
        assertTrue(on("2026-07-16", "2026-07-13", RecurrencePreset.CUSTOM,
            RecurrenceUnit.DAY, 3))
    }

    @Test
    fun `custom every 2 weeks lands fortnightly`() {
        assertTrue(on("2026-07-27", "2026-07-13", RecurrencePreset.CUSTOM,
            RecurrenceUnit.WEEK, 2))
        assertFalse(on("2026-07-20", "2026-07-13", RecurrencePreset.CUSTOM,
            RecurrenceUnit.WEEK, 2))
    }

    @Test
    fun `a zero interval cannot divide by zero`() {
        // Defensive: a corrupt row must not crash the timeline.
        assertTrue(on("2026-07-13", "2026-07-13", RecurrencePreset.CUSTOM,
            RecurrenceUnit.DAY, 0))
    }

    @Test
    fun `a missing anchor never occurs for interval rules`() {
        assertFalse(on("2026-07-13", null, RecurrencePreset.DAILY))
        assertFalse(on("2026-07-13", null, RecurrencePreset.MONTHLY))
    }
}
