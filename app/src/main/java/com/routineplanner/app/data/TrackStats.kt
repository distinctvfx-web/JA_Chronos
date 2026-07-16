package com.routineplanner.app.data

import com.routineplanner.app.data.entity.PostureEvent
import com.routineplanner.app.data.entity.TaskEntry
import com.routineplanner.app.data.entity.WorkBreak
import com.routineplanner.app.data.entity.WorkSession

/**
 * Pure duration maths for the Track page. Extracted from the UI so it can be
 * unit-tested: these numbers are the whole point of time tracking, and an
 * off-by-one here is invisible until your week's totals are wrong.
 *
 * Every function takes [now] explicitly so open-ended (still running) sessions,
 * breaks and stints are deterministic under test.
 */
object TrackStats {

    /** Net worked time for a session: its span minus every break inside it. */
    fun workedNet(session: WorkSession, breaks: List<WorkBreak>, now: Long): Long {
        val end = session.endMillis ?: now
        val breakMs = breaks
            .filter { it.sessionId == session.id }
            .sumOf { b ->
                // A break that's still open (or overruns the session end) is
                // clamped to the session, so it can never subtract more than the
                // session actually spans.
                val bEnd = (b.endMillis ?: now).coerceAtMost(end)
                (bEnd - b.startMillis).coerceAtLeast(0)
            }
        return (end - session.startMillis - breakMs).coerceAtLeast(0)
    }

    /**
     * Total standing time inside a session, derived by pairing posture switches.
     * An unpaired trailing "stood up" runs to the session end (or [now]).
     */
    fun standingMs(session: WorkSession, events: List<PostureEvent>, now: Long): Long {
        val end = session.endMillis ?: now
        val ordered = events.filter { it.sessionId == session.id }.sortedBy { it.millis }
        var total = 0L
        var standingSince: Long? = null
        ordered.forEach { e ->
            val since = standingSince
            if (e.standing && since == null) standingSince = e.millis
            else if (!e.standing && since != null) {
                total += e.millis - since
                standingSince = null
            }
        }
        standingSince?.let { total += end - it }
        return total.coerceAtLeast(0)
    }

    /** Total time logged against a task within [from]..[to]. */
    fun taskTotal(taskId: Long, entries: List<TaskEntry>, from: Long, to: Long, now: Long): Long =
        entries
            .filter { it.taskId == taskId && it.startMillis in from..to }
            .sumOf { ((it.endMillis ?: now) - it.startMillis).coerceAtLeast(0) }

    /** Does this stint belong to the session (explicitly, or by falling inside it)? */
    fun entryBelongsTo(entry: TaskEntry, session: WorkSession, now: Long): Boolean =
        entry.sessionId == session.id ||
            (entry.sessionId == null &&
                entry.startMillis in session.startMillis..(session.endMillis ?: now))
}
