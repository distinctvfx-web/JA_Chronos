package com.routineplanner.app.notification

import android.content.Context
import com.routineplanner.app.data.TrackPrefs

/**
 * Schedules the working-day nudge series as exact alarms, from a given start
 * moment up to a bounded horizon. Called on Start work / break end / posture
 * switch (rescheduling from "now"), cancelled on Break / End work.
 *
 * Evidence behind the defaults (all user-adjustable):
 *  - Sit↔stand alternation (default 40/20) rather than prolonged either.
 *  - Movement micro-break every ~45 min of sedentary time.
 *  - Brief "exercise snack" (pushups/squats/curls…) every ~2 h.
 *  - Water roughly hourly toward ~2–2.5 L/day.
 *  - Optional 20-20-20 eye rule (off by default — it's noisy).
 */
object TrackNudger {
    /** Concrete, do-it-now phrasing for each exercise. */
    private val MOVE_LABEL = mapOf(
        "pushups" to "Do 10 pushups",
        "squats" to "Do 15 squats",
        "curls" to "Do a set of curls",
        "stretch" to "Stretch for 2 minutes",
        "walk" to "Take a 3-minute walk",
        "lunges" to "Do 10 lunges each side")

    private const val ID_BASE = 810000
    private const val MAX_ALARMS = 120           // hard cap on the id space
    private const val HORIZON_MIN = 10 * 60      // schedule at most 10h ahead

    /** Cancels every nudge alarm in our id space. */
    fun cancelAll(context: Context) {
        for (i in 0 until MAX_ALARMS) ExactAlarmScheduler.cancel(context, ID_BASE + i)
        // Clocking out / going on break also clears anything still outstanding.
        PendingNudges.clear(context)
        NudgeNotifier.refresh(context)
    }

    /**
     * (Re)schedules all enabled nudges starting from [fromMillis].
     * [standingNow] seeds the posture cycle phase; [habitLinkItemId] (feature G)
     * lets the exercise-snack notification carry a Complete action that ticks
     * the linked habit's underlying item.
     */
    fun schedule(
        context: Context,
        prefs: TrackPrefs,
        fromMillis: Long,
        standingNow: Boolean,
        habitLinkItemId: Long? = null
    ) {
        cancelAll(context)
        var id = ID_BASE
        fun next(): Int? = if (id < ID_BASE + MAX_ALARMS) id++ else null

        // Posture alternation: alternate switch prompts from the current phase.
        if (prefs.sitStandOn) {
            var standing = standingNow
            var t = fromMillis + (if (standing) prefs.standMin else prefs.sitMin) * 60_000L
            while (t <= fromMillis + HORIZON_MIN * 60_000L) {
                val rid = next() ?: break
                if (standing) ExactAlarmScheduler.schedule(context, rid, t,
                    "Time to sit", "You've stood ${prefs.standMin} min.",
                    nudgeKind = PendingNudges.SIT)
                else ExactAlarmScheduler.schedule(context, rid, t,
                    "Stand up", "You've sat ${prefs.sitMin} min.",
                    nudgeKind = PendingNudges.STAND)
                standing = !standing
                t += (if (standing) prefs.standMin else prefs.sitMin) * 60_000L
            }
        }
        // Movement micro-breaks. "Move for two minutes" is vague and easy to
        // ignore — name an actual exercise from the user's enabled list instead,
        // rotating so it isn't the same one every time.
        if (prefs.moveOn) {
            val moves = prefs.exercises.ifEmpty { listOf("stretch", "walk") }
            var t = fromMillis + prefs.moveMin * 60_000L
            var mi = 0
            while (t <= fromMillis + HORIZON_MIN * 60_000L) {
                val rid = next() ?: break
                val ex = moves[mi % moves.size]
                ExactAlarmScheduler.schedule(context, rid, t,
                    MOVE_LABEL[ex] ?: "Move for 2 minutes",
                    "Two minutes is enough to break up the sitting.",
                    nudgeKind = PendingNudges.MOVE,
                    nudgeDetail = MOVE_LABEL[ex] ?: "Move")
                mi++
                t += prefs.moveMin * 60_000L
            }
        }
        // Water.
        if (prefs.waterOn) {
            var t = fromMillis + prefs.waterMin * 60_000L
            while (t <= fromMillis + HORIZON_MIN * 60_000L) {
                val rid = next() ?: break
                ExactAlarmScheduler.schedule(context, rid, t,
                    "Water break", "A glass now keeps you on ~2–2.5 L for the day.",
                    nudgeKind = PendingNudges.WATER)
                t += prefs.waterMin * 60_000L
            }
        }
        // Exercise snacks, rotating through the user's enabled list.
        if (prefs.snackOn && prefs.exercises.isNotEmpty()) {
            val label = mapOf(
                "pushups" to "10 pushups", "squats" to "15 bodyweight squats",
                "curls" to "a set of bicep curls", "stretch" to "2 minutes of stretching",
                "walk" to "a 3-minute walk", "lunges" to "10 lunges each side")
            var t = fromMillis + prefs.snackMin * 60_000L
            var k = 0
            while (t <= fromMillis + HORIZON_MIN * 60_000L) {
                val rid = next() ?: break
                val ex = prefs.exercises[k % prefs.exercises.size]
                ExactAlarmScheduler.schedule(context, rid, t,
                    "Exercise snack", "Try ${label[ex] ?: ex} — 1–2 minutes is enough.",
                    completeItemId = habitLinkItemId,
                    nudgeKind = PendingNudges.SNACK, nudgeDetail = label[ex] ?: ex)
                k++; t += prefs.snackMin * 60_000L
            }
        }
        // Optional 20-20-20 eye rule.
        if (prefs.eyeOn) {
            var t = fromMillis + 20 * 60_000L
            while (t <= fromMillis + HORIZON_MIN * 60_000L) {
                val rid = next() ?: break
                ExactAlarmScheduler.schedule(context, rid, t,
                    "20-20-20", "Look at something 20 ft away for 20 seconds.",
                    nudgeKind = PendingNudges.EYE)
                t += 20 * 60_000L
            }
        }
    }
}
