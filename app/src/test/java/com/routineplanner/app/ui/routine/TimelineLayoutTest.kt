package com.routineplanner.app.ui.routine

import com.routineplanner.app.data.entity.PlannerItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for the timeline layout math. These guard the adaptive scaling
 * and overlap packing against regressions as new features are added. They assert
 * INVARIANTS (monotonic mapping, reversibility, overlap -> distinct columns)
 * rather than brittle exact pixel counts, so harmless tuning of the density
 * constants won't break them.
 */
class TimelineLayoutTest {

    private fun item(id: Long, start: Int, durationMin: Int = 30, finish: Int? = null) =
        PlannerItem(id = id, title = "item$id", startMinute = start,
            durationMinutes = durationMin, finishMinute = finish)

    // ── endMinuteOf ──

    @Test fun endMinute_usesDuration_whenNoFinish() {
        assertEquals(540, TimelineLayout.endMinuteOf(item(1, 480, durationMin = 60)))
    }

    @Test fun endMinute_prefersExplicitFinish() {
        assertEquals(600, TimelineLayout.endMinuteOf(item(1, 480, durationMin = 60, finish = 600)))
    }

    @Test fun endMinute_enforcesMinimum15() {
        // A zero-length item must still be at least 15 minutes tall.
        assertEquals(495, TimelineLayout.endMinuteOf(item(1, 480, durationMin = 0)))
    }

    @Test fun endMinute_clampsToEndOfDay() {
        assertTrue(TimelineLayout.endMinuteOf(item(1, 1430, durationMin = 120)) <= 1440)
    }

    // ── visibleRange ──

    @Test fun visibleRange_emptyDay_hasSaneDefault() {
        val (lo, hi) = TimelineLayout.visibleRange(emptyList())
        assertTrue(lo in 0..360)
        assertTrue(hi in 1320..1440)
        assertTrue(hi > lo)
    }

    @Test fun visibleRange_coversEarlyAndLateItems() {
        val items = listOf(item(1, 60), item(2, 1410))  // 1:00 and 23:30
        val (lo, hi) = TimelineLayout.visibleRange(items)
        assertTrue("lo should include 1:00", lo <= 60)
        assertTrue("hi should include late item end", hi >= TimelineLayout.endMinuteOf(items[1]))
    }

    @Test fun visibleRange_snapsToHourBoundaries() {
        val (lo, hi) = TimelineLayout.visibleRange(listOf(item(1, 487)))
        assertEquals(0, lo % 60)
        assertEquals(0, hi % 60)
    }

    // ── buildScale: monotonicity & reversibility ──

    @Test fun scale_yForMinute_isMonotonic() {
        val items = listOf(item(1, 480, 60), item(2, 720, 30))
        val scale = TimelineLayout.buildScale(items, 360, 1320)
        var prev = -1f
        var m = 360
        while (m <= 1320) {
            val y = scale.yForMinute(m)
            assertTrue("y must not decrease as time advances (m=$m)", y >= prev)
            prev = y
            m += 15
        }
    }

    @Test fun scale_roundTrip_minuteToYtoMinute_isClose() {
        val items = listOf(item(1, 540, 90))
        val scale = TimelineLayout.buildScale(items, 360, 1320)
        for (m in listOf(360, 500, 540, 600, 900, 1320)) {
            val back = scale.minuteForY(scale.yForMinute(m))
            // Allow one step of slack from integer truncation.
            assertTrue("round trip off by too much at $m (got $back)",
                kotlin.math.abs(back - m) <= TimelineLayout.STEP)
        }
    }

    @Test fun scale_busyStretchesAreTallerThanEmptyOnes() {
        val items = listOf(item(1, 480, 60))  // busy 8:00–9:00
        val scale = TimelineLayout.buildScale(items, 360, 1320)
        val busyPx = scale.yForMinute(540) - scale.yForMinute(480)     // inside item
        val emptyPx = scale.yForMinute(1200) - scale.yForMinute(1140)  // empty evening hour
        assertTrue("busy hour should be taller than an empty hour", busyPx > emptyPx)
    }

    @Test fun scale_totalHeightPositive() {
        val scale = TimelineLayout.buildScale(emptyList(), 360, 1320)
        assertTrue(scale.totalHeight > 0)
    }

    @Test fun scale_dragFocus_addsHeightAroundTarget() {
        val items = listOf(item(1, 480, 30))
        val base = TimelineLayout.buildScale(items, 360, 1320)
        val dragged = TimelineLayout.buildScale(items, 360, 1320, dragFocusMin = 1080)
        // Around the drag focus (18:00), the dragged scale should be taller.
        val baseSpan = base.yForMinute(1140) - base.yForMinute(1020)
        val dragSpan = dragged.yForMinute(1140) - dragged.yForMinute(1020)
        assertTrue("drag focus should expand the local span", dragSpan > baseSpan)
    }

    @Test fun scale_rangeAccessors() {
        val scale = TimelineLayout.buildScale(emptyList(), 360, 1320)
        assertEquals(360, scale.rangeStart)
        assertEquals(1320, scale.rangeEnd)
    }

    // ── assignColumns ──

    @Test fun columns_nonOverlapping_shareColumnZero() {
        val items = listOf(item(1, 480, 30), item(2, 600, 30))  // 8:00 and 10:00
        val laid = TimelineLayout.assignColumns(items)
        assertEquals(2, laid.size)
        laid.forEach { assertEquals(0, it.column) }
        laid.forEach { assertEquals(1, it.columnCount) }
    }

    @Test fun columns_overlapping_getDistinctColumns() {
        val items = listOf(item(1, 480, 60), item(2, 510, 60))  // overlap 8:30
        val laid = TimelineLayout.assignColumns(items)
        val cols = laid.map { it.column }.toSet()
        assertEquals("two overlapping items need two columns", 2, cols.size)
        laid.forEach { assertEquals(2, it.columnCount) }
    }

    @Test fun columns_closeButNotTouching_stillSeparated_viaMinVisual() {
        // 8:00–8:10 and 8:15–8:25: real times don't overlap, but the min-visual
        // duration (30) makes them visually overlap, so they should be separated.
        val items = listOf(item(1, 480, 10), item(2, 495, 10))
        val laid = TimelineLayout.assignColumns(items)
        assertEquals(2, laid.map { it.column }.toSet().size)
    }

    @Test fun columns_emptyInput_returnsEmpty() {
        assertTrue(TimelineLayout.assignColumns(emptyList()).isEmpty())
    }

    @Test fun columns_preserveAllItems() {
        val items = (0 until 5).map { item(it.toLong(), 480 + it * 20, 30) }
        val laid = TimelineLayout.assignColumns(items)
        assertEquals(items.size, laid.size)
        assertEquals(items.map { it.id }.toSet(), laid.map { it.item.id }.toSet())
    }

    @Test fun columns_threeWayOverlap_usesThreeColumns() {
        val items = listOf(item(1, 480, 90), item(2, 500, 90), item(3, 520, 90))
        val laid = TimelineLayout.assignColumns(items)
        assertEquals(3, laid.map { it.column }.toSet().size)
        laid.forEach { assertEquals(3, it.columnCount) }
    }

    @Test fun columns_ignoresUntimedItems() {
        val items = listOf(item(1, 480, 30), PlannerItem(id = 9, title = "untimed", startMinute = null))
        val laid = TimelineLayout.assignColumns(items)
        assertEquals(1, laid.size)
        assertEquals(1L, laid.first().item.id)
    }

    // ── gridLines ──

    @Test fun gridLines_majorEveryHour_minorEveryHalf() {
        val lines = TimelineLayout.gridLines(360, 540)  // 6:00–9:00
        // Majors at 6,7,8,9 -> 4; minors at 6:30,7:30,8:30 -> 3
        assertEquals(4, lines.count { it.major })
        assertEquals(3, lines.count { !it.major })
        lines.filter { it.major }.forEach { assertEquals(0, it.minute % 60) }
    }

    @Test fun gridLines_withinRange() {
        val lines = TimelineLayout.gridLines(370, 530)
        lines.forEach {
            assertTrue(it.minute in 370..530)
        }
    }
}
