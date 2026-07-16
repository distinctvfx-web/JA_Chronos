package com.routineplanner.app.ui.routine

import com.routineplanner.app.data.DaySection
import com.routineplanner.app.data.entity.PlannerItem

/**
 * Continuous, time-proportional timeline model.
 *
 * The day is mapped to a vertical pixel scale where Y position is a monotonic
 * function of clock time, so every block sits at its true time and a block's
 * height is proportional to its duration. The scale is ADAPTIVE: busy stretches
 * get more pixels-per-minute (so tightly packed items have room and finer
 * gridlines make sense), while empty stretches compress to a calm minimum.
 *
 * Implementation: we sample the day in fixed [STEP] minute steps. Each step has
 * a base height; steps near item starts/ends or inside item spans get a density
 * bonus. We integrate these to a cumulative offset, giving a piecewise-linear
 * minute -> pixel map ([yForMinute]) that is smooth and reversible
 * ([minuteForY]).
 */

data class LaidOutItem(
    val item: PlannerItem,
    val startMin: Int,
    val endMin: Int,
    val column: Int,
    val columnCount: Int
)

/** Hour / half-hour gridline for drawing. */
data class GridLine(val minute: Int, val major: Boolean)

class TimeScale(
    private val startMin: Int,
    private val endMin: Int,
    private val cum: IntArray,     // cumulative px at each step boundary
    private val step: Int
) {
    val totalHeight: Int get() = cum.last()
    val rangeStart: Int get() = startMin
    val rangeEnd: Int get() = endMin

    fun yForMinute(minute: Int): Float {
        val m = minute.coerceIn(startMin, endMin)
        val idx = (m - startMin) / step
        val into = (m - startMin) - idx * step
        val a = cum[idx]
        val b = cum[(idx + 1).coerceAtMost(cum.size - 1)]
        val frac = if (step == 0) 0f else into.toFloat() / step
        return a + (b - a) * frac
    }

    fun minuteForY(y: Float): Int {
        val clamped = y.coerceIn(0f, cum.last().toFloat())
        // binary search the step whose cumulative range contains y
        var lo = 0; var hi = cum.size - 1
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (cum[mid] < clamped) lo = mid + 1 else hi = mid
        }
        val idx = (lo - 1).coerceIn(0, cum.size - 2)
        val a = cum[idx]; val b = cum[idx + 1]
        val frac = if (b == a) 0f else (clamped - a) / (b - a)
        return (startMin + idx * step + (frac * step)).toInt().coerceIn(startMin, endMin)
    }
}

object TimelineLayout {

    const val STEP = 15
    private const val BASE_PX_PER_STEP = 10       // calm empty density (per 15 min)
    private const val DAYTIME_MIN_PX_PER_STEP = 18 // steady minimum for 5am–10pm hours
    private const val BUSY_PX_PER_STEP = 42       // dense density near/inside items
    private const val STACK_ROW_PX = 38.0         // extra px per overlapping row
    private const val DRAG_EXPAND_PX = 7.0        // extra px/step at drag focus (subtle)
    private const val DRAG_CRAMP_BONUS = 4.0      // extra in already-busy areas
    private const val SECTION_GAP_PX = 16.0       // gap reserved at section boundaries
    private const val PAD_STEPS = 1               // density bonus radius around items

    fun endMinuteOf(item: PlannerItem): Int {
        val start = item.startMinute ?: return 0
        val end = item.finishMinute ?: (start + item.durationMinutes)
        return end.coerceAtLeast(start + 15).coerceAtMost(1440)
    }

    /** Visible time window: uses the user's day start/end, but always covers items. */
    fun visibleRange(items: List<PlannerItem>): Pair<Int, Int> {
        val dayStart = com.routineplanner.app.data.Boundaries.dayStart
        val dayEnd = com.routineplanner.app.data.Boundaries.dayEnd
        val timed = items.filter { it.startMinute != null }
        if (timed.isEmpty()) return dayStart to dayEnd
        var lo = timed.minOf { it.startMinute!! }
        var hi = timed.maxOf { endMinuteOf(it) }
        lo = minOf(lo, dayStart); hi = maxOf(hi, dayEnd)   // ensure the day window is shown
        lo = (lo / 60) * 60                                 // snap to hour
        hi = ((hi + 59) / 60) * 60
        return lo.coerceAtLeast(0) to hi.coerceAtMost(1440)
    }

    /** Build the adaptive time scale for [items] across [start,end].
     *  [dragFocusMin], when non-null, adds extra density centered on that minute
     *  with a soft falloff over a few hours, so the timeline stretches around the
     *  current drop target during a drag. */
    fun buildScale(items: List<PlannerItem>, start: Int, end: Int, dragFocusMin: Int? = null): TimeScale {
        val steps = ((end - start) / STEP).coerceAtLeast(1)
        val density = DoubleArray(steps) { BASE_PX_PER_STEP.toDouble() }
        // Daytime backbone: keep 5:00–22:00 at a steady minimum so empty hours stay
        // visible and don't collapse to nothing — this gives the scale a stable
        // baseline, which is what stops blocks "popping" when an item is dragged
        // out of an otherwise-empty hour.
        run {
            val dStart = com.routineplanner.app.data.Boundaries.dayStart
            val dEnd = com.routineplanner.app.data.Boundaries.dayEnd
            for (k in 0 until steps) {
                val minute = start + k * STEP
                if (minute in dStart until dEnd) density[k] = maxOf(density[k], DAYTIME_MIN_PX_PER_STEP.toDouble())
            }
        }
        val timed = items.filter { it.startMinute != null }
        // Count overlap depth per step: stacked full-width rows (see
        // assignColumns) need ~one row of extra vertical pixels per extra item
        // sharing the same time, or the stack would spill over later blocks.
        val overlap = IntArray(steps)
        timed.forEach { it ->
            val s = ((it.startMinute!! - start) / STEP)
            val e = ((endMinuteOf(it) - start) / STEP)
            for (k in (s - PAD_STEPS)..(e + PAD_STEPS)) {
                if (k in 0 until steps) {
                    density[k] = maxOf(density[k], BUSY_PX_PER_STEP.toDouble())
                    if (k in s..e) overlap[k]++
                }
            }
        }
        for (k in 0 until steps) {
            if (overlap[k] > 1) {
                density[k] = maxOf(density[k],
                    BUSY_PX_PER_STEP.toDouble() + (overlap[k] - 1) * STACK_ROW_PX)
            }
        }
        // Drag focus: bell-shaped boost around the target, soft falloff ~3h.
        if (dragFocusMin != null) {
            val focusStep = (dragFocusMin - start).toDouble() / STEP
            val falloffSteps = 8.0    // ~2 hours — keeps the stretch local to the finger
            val boostAtCenter = DRAG_EXPAND_PX
            for (k in 0 until steps) {
                val dist = kotlin.math.abs(k - focusStep)
                if (dist <= falloffSteps) {
                    // Smooth cosine falloff from full boost at center to 0 at edge.
                    val factor = 0.5 * (1 + kotlin.math.cos(Math.PI * dist / falloffSteps))
                    // Cramped (already-busy) areas get a touch more so items can slot in.
                    val crampBonus = if (density[k] >= BUSY_PX_PER_STEP) DRAG_CRAMP_BONUS else 0.0
                    density[k] += (boostAtCenter + crampBonus) * factor
                }
            }
        }
        // Reserve a little extra space at each section boundary so the on-top
        // section separator line has a visual gap and doesn't bisect a block.
        com.routineplanner.app.data.DaySection.entries.forEach { sec ->
            val k = (sec.startMinute - start) / STEP
            if (k in 0 until steps) density[k] += SECTION_GAP_PX
        }
        val cum = IntArray(steps + 1)
        for (i in 0 until steps) cum[i + 1] = cum[i] + density[i].toInt()
        return TimeScale(start, end, cum, STEP)
    }

    /** Hour (major) and half-hour (minor) gridlines within [start,end]. */
    fun gridLines(start: Int, end: Int): List<GridLine> {
        val out = mutableListOf<GridLine>()
        var m = (start / 30) * 30
        if (m < start) m += 30
        while (m <= end) {
            out.add(GridLine(m, major = m % 60 == 0))
            m += 30
        }
        return out
    }

    /** Column packing for overlapping items (side-by-side). */
    /** Column packing for overlapping items (side-by-side). Uses a minimum
     *  effective duration so items that are visually too close (given the block
     *  min-height) are also treated as overlapping and placed side-by-side,
     *  preventing blocks from visually clipping into each other. */
    private const val MIN_VISUAL_MIN = 30

    fun assignColumns(items: List<PlannerItem>): List<LaidOutItem> {
        if (items.isEmpty()) return emptyList()
        fun effEnd(it: PlannerItem): Int =
            maxOf(endMinuteOf(it), it.startMinute!! + MIN_VISUAL_MIN)
        val sorted = items.filter { it.startMinute != null }
            .sortedWith(compareBy({ it.startMinute }, { endMinuteOf(it) }))
        val result = mutableListOf<LaidOutItem>()
        var cluster = mutableListOf<PlannerItem>()
        var clusterEnd = -1
        fun flush() {
            if (cluster.isEmpty()) return
            // STACKED layout: every member of an overlapping cluster gets its own
            // full-width row (index within the cluster). Side-by-side columns
            // crushed the text once more than two items shared a period.
            val assigned = HashMap<Long, Int>()
            cluster.sortedWith(compareBy({ it.startMinute }, { it.sortOrder }, { it.id }))
                .forEachIndexed { i, it2 -> assigned[it2.id] = i }
            val count = cluster.size
            cluster.forEach { result.add(LaidOutItem(it, it.startMinute!!, endMinuteOf(it), assigned[it.id] ?: 0, count)) }
            cluster = mutableListOf(); clusterEnd = -1
        }
        sorted.forEach { item ->
            val s = item.startMinute!!
            if (cluster.isEmpty() || s < clusterEnd) { cluster.add(item); clusterEnd = maxOf(clusterEnd, effEnd(item)) }
            else { flush(); cluster.add(item); clusterEnd = effEnd(item) }
        }
        flush()
        return result
    }

    /** Which DaySection a minute falls in (for rail coloring). */
    fun sectionAt(minute: Int): DaySection = DaySection.fromMinute(minute)
}
