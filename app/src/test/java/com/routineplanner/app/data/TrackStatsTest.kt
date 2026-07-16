package com.routineplanner.app.data

import com.routineplanner.app.data.entity.PostureEvent
import com.routineplanner.app.data.entity.TaskEntry
import com.routineplanner.app.data.entity.WorkBreak
import com.routineplanner.app.data.entity.WorkSession
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Track page's numbers ARE the product — a quiet off-by-one here shows up as
 * a wrong week total that nobody can debug after the fact. All times are minutes
 * from an arbitrary epoch for readability.
 */
class TrackStatsTest {

    private fun min(m: Long) = m * 60_000L

    private fun session(start: Long, end: Long?, id: Long = 1L) =
        WorkSession(id = id, date = "2026-07-13", startMillis = min(start),
            endMillis = end?.let { min(it) })

    private fun brk(start: Long, end: Long?, sessionId: Long = 1L, type: String = "MISC") =
        WorkBreak(id = 0, sessionId = sessionId, type = type,
            startMillis = min(start), endMillis = end?.let { min(it) })

    private fun posture(at: Long, standing: Boolean, sessionId: Long = 1L) =
        PostureEvent(id = 0, sessionId = sessionId, millis = min(at), standing = standing)

    // ── workedNet ──

    @Test
    fun `worked time is span minus breaks`() {
        val s = session(0, 480)                       // 8h
        val breaks = listOf(brk(120, 165), brk(300, 315))   // 45m + 15m
        assertEquals(min(420), TrackStats.workedNet(s, breaks, min(480)))
    }

    @Test
    fun `open session counts up to now`() {
        val s = session(0, null)
        assertEquals(min(90), TrackStats.workedNet(s, emptyList(), min(90)))
    }

    @Test
    fun `open break is clamped to now`() {
        // Clocked in at 0, on a break since minute 60, it's now minute 90:
        // 90 worked minus 30 on break = 60.
        val s = session(0, null)
        val breaks = listOf(brk(60, null))
        assertEquals(min(60), TrackStats.workedNet(s, breaks, min(90)))
    }

    @Test
    fun `break overrunning the session end cannot subtract past it`() {
        // A forgotten open break must never drive worked time negative — this is
        // exactly what the stale-session guard produces before it's resolved.
        val s = session(0, 60)
        val breaks = listOf(brk(30, null))            // still open at now = 600
        val worked = TrackStats.workedNet(s, breaks, min(600))
        assertEquals(min(30), worked)                 // 60 span − 30 clamped break
    }

    @Test
    fun `breaks from other sessions are ignored`() {
        val s = session(0, 60, id = 1L)
        val breaks = listOf(brk(10, 30, sessionId = 2L))
        assertEquals(min(60), TrackStats.workedNet(s, breaks, min(60)))
    }

    @Test
    fun `worked time never goes negative`() {
        val s = session(100, 100)
        assertEquals(0L, TrackStats.workedNet(s, emptyList(), min(100)))
    }

    // ── standingMs ──

    @Test
    fun `standing pairs up and down switches`() {
        val s = session(0, 480)
        val events = listOf(
            posture(60, true), posture(90, false),    // 30m standing
            posture(200, true), posture(220, false))  // 20m standing
        assertEquals(min(50), TrackStats.standingMs(s, events, min(480)))
    }

    @Test
    fun `trailing stand runs to the session end`() {
        val s = session(0, 480)
        val events = listOf(posture(400, true))       // never sat back down
        assertEquals(min(80), TrackStats.standingMs(s, events, min(480)))
    }

    @Test
    fun `trailing stand in an open session runs to now`() {
        val s = session(0, null)
        val events = listOf(posture(60, true))
        assertEquals(min(30), TrackStats.standingMs(s, events, min(90)))
    }

    @Test
    fun `duplicate stand switches do not double count`() {
        // Two "stood up" events with no sit between them is one standing block.
        val s = session(0, 100)
        val events = listOf(posture(10, true), posture(20, true), posture(40, false))
        assertEquals(min(30), TrackStats.standingMs(s, events, min(100)))
    }

    @Test
    fun `no posture events means no standing time`() {
        val s = session(0, 480)
        assertEquals(0L, TrackStats.standingMs(s, emptyList(), min(480)))
    }

    // ── task totals ──

    @Test
    fun `task total sums its stints in range`() {
        val entries = listOf(
            TaskEntry(id = 1, taskId = 7, startMillis = min(10), endMillis = min(25)),
            TaskEntry(id = 2, taskId = 7, startMillis = min(40), endMillis = min(70)),
            TaskEntry(id = 3, taskId = 8, startMillis = min(10), endMillis = min(60)))
        val total = TrackStats.taskTotal(7, entries, min(0), min(480), min(480))
        assertEquals(min(45), total)
    }

    @Test
    fun `a running stint counts up to now`() {
        val entries = listOf(
            TaskEntry(id = 1, taskId = 7, startMillis = min(60), endMillis = null))
        assertEquals(min(30), TrackStats.taskTotal(7, entries, min(0), min(480), min(90)))
    }

    @Test
    fun `stints outside the range are excluded`() {
        val entries = listOf(
            TaskEntry(id = 1, taskId = 7, startMillis = min(500), endMillis = min(520)))
        assertEquals(0L, TrackStats.taskTotal(7, entries, min(0), min(480), min(600)))
    }

    // ── session ownership ──

    @Test
    fun `an undated stint inside the session belongs to it`() {
        val s = session(0, 480)
        val e = TaskEntry(id = 1, taskId = 7, sessionId = null,
            startMillis = min(100), endMillis = min(120))
        assertEquals(true, TrackStats.entryBelongsTo(e, s, min(480)))
    }

    @Test
    fun `a stint from another session does not belong`() {
        val s = session(0, 480, id = 1L)
        val e = TaskEntry(id = 1, taskId = 7, sessionId = 2L,
            startMillis = min(100), endMillis = min(120))
        assertEquals(false, TrackStats.entryBelongsTo(e, s, min(480)))
    }
}
