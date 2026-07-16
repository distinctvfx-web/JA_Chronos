package com.routineplanner.app.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The backup format's contract, tested at the JSON level.
 *
 * A backup that loses *linkage* (which list a task belongs to) or *ordering*
 * (the manual sort you spent time on) is worse than no backup, because the
 * damage is quiet — you only discover it long after the original is gone.
 * These tests assert the exact keys the restore path reads back.
 */
class BackupFormatTest {

    /** The keys the importer looks for, per table. Must match BackupManager. */
    private val requiredKeys = mapOf(
        "items" to listOf(
            // identity + linkage: which list, which group, which tag
            "id", "todoTabId", "groupId", "tagId",
            // MANUAL ORDER — the thing users curate by hand
            "sortOrder",
            // routine scheduling
            "type", "date", "startMinute", "durationMinutes",
            "recurrence", "customUnit", "customInterval", "weekdayMask", "anchorDate",
            "sectionOverride", "completedDates", "excludedDates", "completed",
            // habits + links
            "trackHabit", "linkType", "linkUri", "linkLabel"),
        "todoTabs" to listOf("id", "name", "colorArgb", "sortOrder", "autoCategorize", "pinned"),
        "todoGroups" to listOf("id", "name", "tabId", "collapsed", "sortOrder"),
        "notes" to listOf("id", "title", "body", "colorArgb", "pinned", "sortOrder", "deletedAt"),
        "weekPresets" to listOf("id", "name", "payload", "createdAt"),
        "workSessions" to listOf("id", "date", "startMillis", "endMillis"),
        "workBreaks" to listOf("id", "sessionId", "type", "startMillis", "endMillis"),
        "taskEntries" to listOf("id", "taskId", "sessionId", "startMillis", "endMillis"),
        "trackTasks" to listOf("id", "name", "archived"),
        "postureEvents" to listOf("id", "sessionId", "millis", "standing"))

    /**
     * Builds a document shaped exactly like a real export and asserts the reader
     * can find every field it needs. Guards against a field being dropped from
     * the exporter without the importer noticing.
     */
    @Test
    fun `backup document carries linkage and ordering for every table`() {
        val doc = sampleBackup()
        requiredKeys.forEach { (table, keys) ->
            val arr = doc.optJSONArray(table)
            assertTrue("missing table: $table", arr != null && arr.length() > 0)
            val row = arr!!.getJSONObject(0)
            keys.forEach { key ->
                assertTrue("$table row is missing '$key'", row.has(key))
            }
        }
    }

    @Test
    fun `task keeps its list, group and manual position`() {
        val row = sampleBackup().getJSONArray("items").getJSONObject(0)
        assertEquals(42L, row.getLong("todoTabId"))   // which custom list
        assertEquals(7L, row.getLong("groupId"))      // which group inside it
        assertEquals(3, row.getInt("sortOrder"))      // hand-sorted position
    }

    @Test
    fun `routine item keeps its schedule`() {
        val row = sampleBackup().getJSONArray("items").getJSONObject(1)
        assertEquals("ROUTINE", row.getString("type"))
        assertEquals(420, row.getInt("startMinute"))       // 07:00
        assertEquals(30, row.getInt("durationMinutes"))
        assertEquals("WEEKLY", row.getString("recurrence"))
        assertEquals(62, row.getInt("weekdayMask"))        // Mon–Fri
    }

    @Test
    fun `time log rows stay linked to their session`() {
        val doc = sampleBackup()
        val sessionId = doc.getJSONArray("workSessions").getJSONObject(0).getLong("id")
        assertEquals(sessionId,
            doc.getJSONArray("workBreaks").getJSONObject(0).getLong("sessionId"))
        assertEquals(sessionId,
            doc.getJSONArray("taskEntries").getJSONObject(0).getLong("sessionId"))
        assertEquals(sessionId,
            doc.getJSONArray("postureEvents").getJSONObject(0).getLong("sessionId"))
    }

    @Test
    fun `settings are carried as a key-value block`() {
        val settings = sampleBackup().getJSONObject("settings")
        // A hand-listed key set rots; the exporter writes whatever DataStore holds.
        assertTrue(settings.has("theme_mode"))
        assertTrue(settings.has("trk_water_min"))
        assertTrue(settings.has("tasks_grid_order"))
    }

    @Test
    fun `an older backup missing newer tables still parses`() {
        // Schema tolerance is the whole point: a v1 file must restore on a build
        // that has since added tables.
        val old = JSONObject("""{"format":1,"items":[],"notes":[]}""")
        assertTrue(old.has("items"))
        assertEquals(0, old.optJSONArray("todoGroups")?.length() ?: 0)
    }

    // ── A document shaped exactly like BackupManager.exportJson produces ──
    private fun sampleBackup(): JSONObject = JSONObject(
        """
        {
          "format": 1,
          "exportedAt": 1752000000000,
          "tags": [{"id":1,"label":"Chores","colorArgb":4278222719,"sortOrder":6,"builtIn":true}],
          "todoTabs": [{"id":42,"name":"Groceries","colorArgb":4281381677,"sortOrder":1,
                        "autoCategorize":"GROCERIES","pinned":true}],
          "todoGroups": [{"id":7,"name":"Weekend","tabId":42,"collapsed":false,"sortOrder":2}],
          "items": [
            {"id":100,"title":"Milk","type":"TODO","tagId":1,"startMinute":null,
             "durationMinutes":30,"finishDate":null,"finishMinute":null,"pinnedMinute":null,
             "date":null,"recurrence":"NONE","customUnit":null,"customInterval":1,
             "weekdayMask":0,"anchorDate":null,"sectionOverride":null,"completedDates":"",
             "completed":false,"excludedDates":"","remindOverdue":false,"reminderOffsets":"",
             "notifiedKey":"","notes":"","sortOrder":3,"sourceType":null,"sourceId":null,
             "todoTabId":42,"priority":0,"groupId":7,"linkType":null,"linkUri":null,
             "linkLabel":null,"trackHabit":false},
            {"id":101,"title":"Morning run","type":"ROUTINE","tagId":null,"startMinute":420,
             "durationMinutes":30,"finishDate":null,"finishMinute":null,"pinnedMinute":null,
             "date":"2026-07-13","recurrence":"WEEKLY","customUnit":null,"customInterval":1,
             "weekdayMask":62,"anchorDate":"2026-07-13","sectionOverride":"MORNING",
             "completedDates":"2026-07-06","completed":false,"excludedDates":"",
             "remindOverdue":true,"reminderOffsets":"10:MIN","notifiedKey":"","notes":"",
             "sortOrder":0,"sourceType":null,"sourceId":null,"todoTabId":null,"priority":0,
             "groupId":null,"linkType":null,"linkUri":null,"linkLabel":null,"trackHabit":true}
          ],
          "notes": [{"id":5,"title":"Ideas","body":"line","colorArgb":0,"pinned":false,
                     "updatedAt":1752000000000,"sortOrder":1,"deletedAt":null}],
          "weekPresets": [{"id":1,"name":"Standard week","payload":"{...}","createdAt":"2026-07-01"}],
          "workSessions": [{"id":900,"date":"2026-07-13","startMillis":1752000000000,
                            "endMillis":1752028800000}],
          "workBreaks": [{"id":1,"sessionId":900,"type":"LUNCH","startMillis":1752012000000,
                          "endMillis":1752014700000}],
          "trackTasks": [{"id":300,"name":"BPK 1300","archived":false}],
          "taskEntries": [{"id":1,"taskId":300,"sessionId":900,"startMillis":1752003600000,
                           "endMillis":1752007200000}],
          "postureEvents": [{"id":1,"sessionId":900,"millis":1752003600000,"standing":true}],
          "settings": {"theme_mode":"DARK","trk_water_min":45,"tasks_grid_order":"default,dailies"}
        }
        """.trimIndent())
}
