package com.routineplanner.app.data

import com.routineplanner.app.data.entity.CardioPlan
import com.routineplanner.app.data.entity.HabitMark
import com.routineplanner.app.data.entity.PlannerItem
import com.routineplanner.app.data.entity.StrengthPlan
import com.routineplanner.app.util.DateUtil
import java.time.LocalDate

/** The per-day state shown in a habit's day strip. */
enum class HabitDayState {
    NOT_SCHEDULED,  // gray, 1/3 width — not a habit day
    UPCOMING,       // yellow — scheduled, today or future, not yet done
    DONE,           // green — completed
    MISSED          // red — scheduled in the past, never done
}

data class HabitDay(val date: LocalDate, val state: HabitDayState)

/** A habit row shown on the Habits page, with computed history + stats. */
data class Habit(
    val key: String,
    val name: String,
    val kind: Kind,
    val colorArgb: Long,
    val days: List<HabitDay>,       // chronological, oldest → newest
    val streak: Int,
    val best: Int,
    val total: Int,
    val doneToday: Boolean,
    val scheduledToday: Boolean,
    // Current (Mon-start) week: how many scheduled days, and how many done.
    val thisWeekDone: Int = 0,
    val thisWeekScheduled: Int = 0
) {
    enum class Kind { CARDIO, STRENGTH, DAILY, ITEM }
}

object HabitsEngine {
    const val KEY_CARDIO = "cardio"
    const val KEY_STRENGTH = "strength"
    fun dailyKey(itemId: Long) = "daily:$itemId"
    fun itemKey(itemId: Long) = "item:$itemId"

    const val STATUS_DONE = "DONE"
    const val STATUS_SKIPPED = "SKIPPED"

    /** How many days of history to render in the strip. */
    private const val WINDOW_DAYS = 28

    /**
     * Builds the habit list. Workouts (cardio/strength) are aggregate habits
     * scheduled on any day their plan is enabled. Dailies and flagged items are
     * scheduled per their recurrence. Done/missed come from marks + item state.
     */
    fun build(
        items: List<PlannerItem>,
        cardio: List<CardioPlan>,
        strength: List<StrengthPlan>,
        marks: List<HabitMark>,
        trackWorkouts: Boolean,
        today: LocalDate,
        occursOn: (PlannerItem, LocalDate) -> Boolean,
        // Pause / holiday mode: dates in [pauseStart, pauseEnd] count as
        // NOT-scheduled for every habit — gray days that can't break a streak.
        pauseStart: LocalDate? = null,
        pauseEnd: LocalDate? = null
    ): List<Habit> {
        val out = ArrayList<Habit>()
        fun sched(raw: (LocalDate) -> Boolean): (LocalDate) -> Boolean =
            if (pauseStart == null || pauseEnd == null) raw
            else ({ d -> raw(d) && (d.isBefore(pauseStart) || d.isAfter(pauseEnd)) })
        // Window starts on a MONDAY at least WINDOW_DAYS back, ending today, so
        // the expanded calendar chunks into clean Mon–Sun weeks (28–34 days).
        val rawStart = today.minusDays((WINDOW_DAYS - 1).toLong())
        val start = rawStart.minusDays(DateUtil.mondayIndex(rawStart).toLong())
        val window = generateSequence(start) { it.plusDays(1) }
            .takeWhile { !it.isAfter(today) }.toList()
        val marksByKey = marks.groupBy { it.habitKey }

        if (trackWorkouts) {
            // Build the exact set of scheduled DATES from each enabled plan row:
            // a plan is keyed by weekStart (ISO Monday) + dayIndex (0=Mon..6=Sun),
            // so the actual date = weekStart + dayIndex. This is week-specific, so
            // a Monday cardio in one week does NOT mark every Monday.
            val cardioDates = cardio.filter { it.enabled }.mapNotNull { plan ->
                DateUtil.parseOrNull(plan.weekStart)?.plusDays(plan.dayIndex.toLong())
            }.map { DateUtil.format(it) }.toSet()
            if (cardioDates.isNotEmpty()) {
                out += buildHabit(KEY_CARDIO, "Cardio", Habit.Kind.CARDIO, 0xFFEF5350,
                    window, today, sched({ d -> cardioDates.contains(DateUtil.format(d)) }),
                    marksByKey[KEY_CARDIO].orEmpty(), null, occursOn)
            }
            val strengthDates = strength.filter { it.enabled }.mapNotNull { plan ->
                DateUtil.parseOrNull(plan.weekStart)?.plusDays(plan.dayIndex.toLong())
            }.map { DateUtil.format(it) }.toSet()
            if (strengthDates.isNotEmpty()) {
                out += buildHabit(KEY_STRENGTH, "Strength", Habit.Kind.STRENGTH, 0xFFFFB300,
                    window, today, sched({ d -> strengthDates.contains(DateUtil.format(d)) }),
                    marksByKey[KEY_STRENGTH].orEmpty(), null, occursOn)
            }
        }

        // Dailies (auto opt-in) + any item flagged trackHabit.
        items.filter { it.type == "TODO" || it.type == "ROUTINE" }.forEach { item ->
            val isDaily = item.sectionOverride == "DAILY"
            if (!isDaily && !item.trackHabit) return@forEach
            val key = if (isDaily) dailyKey(item.id) else itemKey(item.id)
            val kind = if (isDaily) Habit.Kind.DAILY else Habit.Kind.ITEM
            val color = 0xFF42A5F5
            out += buildHabit(key, item.title.ifBlank { "(untitled)" }, kind, color,
                window, today, sched({ d -> occursOn(item, d) }), marksByKey[key].orEmpty(), item, occursOn)
        }
        // Needs-attention first: scheduled today and not yet done float to the
        // top; the rest keep their existing relative order (stable sort).
        return out.sortedByDescending { it.scheduledToday && !it.doneToday }
    }

    private fun buildHabit(
        key: String, name: String, kind: Habit.Kind, color: Long,
        window: List<LocalDate>, today: LocalDate,
        scheduledOn: (LocalDate) -> Boolean,
        marks: List<HabitMark>,
        item: PlannerItem?,
        occursOn: (PlannerItem, LocalDate) -> Boolean
    ): Habit {
        val doneDates = HashSet<String>()
        val skipDates = HashSet<String>()
        marks.forEach { if (it.status == STATUS_DONE) doneDates.add(it.date) else skipDates.add(it.date) }
        // Items also carry their own completion history.
        item?.completedDates?.split(",")?.filter { it.isNotBlank() }?.forEach { doneDates.add(it) }

        val days = window.map { date ->
            val iso = DateUtil.format(date)
            val scheduled = scheduledOn(date)
            val done = doneDates.contains(iso)
            val state = when {
                done -> HabitDayState.DONE
                !scheduled -> HabitDayState.NOT_SCHEDULED
                skipDates.contains(iso) -> HabitDayState.MISSED
                date.isBefore(today) -> HabitDayState.MISSED
                else -> HabitDayState.UPCOMING
            }
            HabitDay(date, state)
        }

        // Streak: consecutive DONE scheduled days ending today/yesterday.
        var streak = 0
        run {
            var i = days.lastIndex
            // Allow today to be still-upcoming without breaking the streak.
            while (i >= 0) {
                val d = days[i]
                when (d.state) {
                    HabitDayState.DONE -> { streak++; i-- }
                    HabitDayState.UPCOMING, HabitDayState.NOT_SCHEDULED -> i--  // skip, doesn't break
                    HabitDayState.MISSED -> break
                }
            }
        }
        // Best streak across the window.
        var best = 0; var run2 = 0
        days.forEach { d ->
            when (d.state) {
                HabitDayState.DONE -> { run2++; if (run2 > best) best = run2 }
                HabitDayState.MISSED -> run2 = 0
                else -> {}
            }
        }
        val total = days.count { it.state == HabitDayState.DONE }
        val todayIso = DateUtil.format(today)
        // Current Mon-start week: scheduled days across the whole week vs done.
        val weekStart = today.minusDays(DateUtil.mondayIndex(today).toLong())
        var weekSched = 0; var weekDone = 0
        (0..6).forEach { i ->
            val d = weekStart.plusDays(i.toLong())
            if (scheduledOn(d)) {
                weekSched++
                if (doneDates.contains(DateUtil.format(d))) weekDone++
            }
        }
        return Habit(key, name, kind, color, days, streak, best, total,
            doneToday = doneDates.contains(todayIso),
            scheduledToday = scheduledOn(today),
            thisWeekDone = weekDone, thisWeekScheduled = weekSched)
    }
}
