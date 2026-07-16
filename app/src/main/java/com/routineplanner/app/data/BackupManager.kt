package com.routineplanner.app.data

import android.content.Context
import android.net.Uri
import com.routineplanner.app.data.entity.BigReminder
import com.routineplanner.app.data.entity.CardioPlan
import com.routineplanner.app.data.entity.HabitMark
import com.routineplanner.app.data.entity.HabitReminder
import com.routineplanner.app.data.entity.MealPlan
import com.routineplanner.app.data.entity.NoteEntity
import com.routineplanner.app.data.entity.PlannerItem
import com.routineplanner.app.data.entity.PostureEvent
import com.routineplanner.app.data.entity.StrengthPlan
import com.routineplanner.app.data.entity.TagEntity
import com.routineplanner.app.data.entity.TaskEntry
import com.routineplanner.app.data.entity.TodoTab
import com.routineplanner.app.data.entity.TrackTask
import com.routineplanner.app.data.entity.WeekPreset
import com.routineplanner.app.data.entity.WorkBreak
import com.routineplanner.app.data.entity.WorkSession
import com.routineplanner.app.util.DateUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/**
 * Whole-app backup as a single JSON document.
 *
 * Deliberately schema-tolerant rather than clever: every row is a flat object,
 * and on import each field falls back to its entity default when absent. A
 * backup taken on an older build therefore still restores on a newer one —
 * which is the entire point of having a backup twenty migrations deep.
 *
 * Import REPLACES existing data: merging two divergent planners produces
 * garbage nobody can untangle, so we don't pretend to.
 *
 * Google Calendar events are intentionally NOT backed up — they're a cache that
 * re-syncs itself from the source of truth.
 */
object BackupManager {

    const val FORMAT_VERSION = 1

    // ───────────────────────── Export ─────────────────────────

    suspend fun exportJson(context: Context): String {
        val db = AppDatabase.get(context)
        val root = JSONObject()
        root.put("format", FORMAT_VERSION)
        root.put("exportedAt", System.currentTimeMillis())

        root.put("tags", db.tagDao().getAll().toJson { t ->
            obj("id" to t.id, "label" to t.label, "colorArgb" to t.colorArgb,
                "sortOrder" to t.sortOrder, "builtIn" to t.builtIn)
        })
        root.put("todoTabs", db.todoTabDao().getAll().toJson { t ->
            obj("id" to t.id, "name" to t.name, "colorArgb" to t.colorArgb,
                "sortOrder" to t.sortOrder, "autoCategorize" to t.autoCategorize,
                "pinned" to t.pinned)
        })
        root.put("items", db.plannerItemDao().getAll().toJson { i ->
            obj("id" to i.id, "title" to i.title, "type" to i.type, "tagId" to i.tagId,
                "startMinute" to i.startMinute, "durationMinutes" to i.durationMinutes,
                "finishDate" to i.finishDate, "finishMinute" to i.finishMinute,
                "pinnedMinute" to i.pinnedMinute, "date" to i.date,
                "recurrence" to i.recurrence, "customUnit" to i.customUnit,
                "customInterval" to i.customInterval, "weekdayMask" to i.weekdayMask,
                "anchorDate" to i.anchorDate, "sectionOverride" to i.sectionOverride,
                "completedDates" to i.completedDates, "completed" to i.completed,
                "excludedDates" to i.excludedDates, "remindOverdue" to i.remindOverdue,
                "reminderOffsets" to i.reminderOffsets, "notifiedKey" to i.notifiedKey,
                "notes" to i.notes, "sortOrder" to i.sortOrder,
                "sourceType" to i.sourceType, "sourceId" to i.sourceId,
                "todoTabId" to i.todoTabId, "priority" to i.priority,
                "groupId" to i.groupId, "linkType" to i.linkType,
                "linkUri" to i.linkUri, "linkLabel" to i.linkLabel,
                "trackHabit" to i.trackHabit)
        })
        root.put("todoGroups", db.todoGroupDao().getAll().toJson { g ->
            obj("id" to g.id, "name" to g.name, "tabId" to g.tabId,
                "collapsed" to g.collapsed, "sortOrder" to g.sortOrder)
        })
        root.put("notes", db.noteDao().observeAll().first().toJson { n ->
            obj("id" to n.id, "title" to n.title, "body" to n.body,
                "colorArgb" to n.colorArgb, "pinned" to n.pinned,
                "updatedAt" to n.updatedAt, "sortOrder" to n.sortOrder,
                "deletedAt" to n.deletedAt)
        })
        root.put("cardio", db.cardioDao().getAll().toJson { c ->
            obj("id" to c.id, "weekStart" to c.weekStart, "dayIndex" to c.dayIndex,
                "machine" to c.machine, "measureByDistance" to c.measureByDistance,
                "distanceKm" to c.distanceKm.toDouble(),
                "durationMinutes" to c.durationMinutes,
                "intensity" to c.intensity, "section" to c.section, "enabled" to c.enabled)
        })
        root.put("strength", db.strengthDao().getAll().toJson { s ->
            obj("id" to s.id, "weekStart" to s.weekStart, "dayIndex" to s.dayIndex,
                "workout" to s.workout, "section" to s.section, "enabled" to s.enabled)
        })
        root.put("meals", db.mealDao().getAll().toJson { m ->
            obj("id" to m.id, "weekStart" to m.weekStart, "kind" to m.kind,
                "dayNames" to m.dayNames, "section" to m.section,
                "daySections" to m.daySections, "enabled" to m.enabled)
        })
        root.put("bigReminders", db.bigReminderDao().getAll().toJson { r ->
            obj("id" to r.id, "title" to r.title, "dueDate" to r.dueDate,
                "cost" to r.cost, "tagId" to r.tagId, "notes" to r.notes,
                "recurrenceMonths" to r.recurrenceMonths,
                "reminderOffsets" to r.reminderOffsets, "completed" to r.completed,
                "notifiedKey" to r.notifiedKey)
        })
        root.put("weekPresets", db.weekPresetDao().observeAll().first().toJson { p ->
            obj("id" to p.id, "name" to p.name, "payload" to p.payload,
                "createdAt" to p.createdAt)
        })
        root.put("habitMarks", db.habitMarkDao().getAllOnce().toJson { m ->
            obj("habitKey" to m.habitKey, "date" to m.date, "status" to m.status)
        })
        root.put("habitReminders", db.habitReminderDao().getAllOnce().toJson { r ->
            obj("habitKey" to r.habitKey, "minuteOfDay" to r.minuteOfDay)
        })
        root.put("workSessions", db.workSessionDao().observeAll().first().toJson { s ->
            obj("id" to s.id, "date" to s.date, "startMillis" to s.startMillis,
                "endMillis" to s.endMillis)
        })
        root.put("workBreaks", db.workBreakDao().observeAll().first().toJson { b ->
            obj("id" to b.id, "sessionId" to b.sessionId, "type" to b.type,
                "startMillis" to b.startMillis, "endMillis" to b.endMillis)
        })
        root.put("trackTasks", db.trackTaskDao().observeAll().first().toJson { t ->
            obj("id" to t.id, "name" to t.name, "archived" to t.archived)
        })
        root.put("taskEntries", db.taskEntryDao().observeAll().first().toJson { e ->
            obj("id" to e.id, "taskId" to e.taskId, "sessionId" to e.sessionId,
                "startMillis" to e.startMillis, "endMillis" to e.endMillis)
        })
        root.put("postureEvents", db.postureEventDao().observeAll().first().toJson { p ->
            obj("id" to p.id, "sessionId" to p.sessionId, "millis" to p.millis,
                "standing" to p.standing)
        })

        // ── Settings ──
        // Written GENERICALLY from the live DataStore map rather than key by key:
        // a hand-listed set silently misses whatever was added since, and settings
        // are exactly the thing you don't notice is gone until you need it.
        val settings = JSONObject()
        SettingsStore(context).allPreferences().forEach { (k, v) ->
            when (v) {
                is Boolean -> settings.put(k, v)
                is Int -> settings.put(k, v)
                is Long -> settings.put(k, v)
                is Float -> settings.put(k, v.toDouble())
                is Double -> settings.put(k, v)
                is String -> settings.put(k, v)
                is Set<*> -> settings.put(k, JSONArray().also { arr ->
                    v.forEach { e -> arr.put(e.toString()) } })
                else -> settings.put(k, v.toString())
            }
        }
        root.put("settings", settings)

        return root.toString(2)
    }

    /**
     * Runs entirely on IO. Callers launch from rememberCoroutineScope() (Main),
     * and both the file write and the DAO reads would block the UI thread —
     * so this function owns its dispatcher rather than trusting the caller to.
     */
    suspend fun exportToUri(context: Context, uri: Uri): Int =
        withContext(Dispatchers.IO) {
            val json = exportJson(context)
            context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                ?: throw IllegalStateException("Couldn't open that file for writing.")
            json.length
        }

    // ───────────────────────── Import ─────────────────────────

    /**
     * Replaces ALL app data with [uri]'s contents. Returns the number of rows
     * restored. Runs on IO: clearAllTables() is a BLOCKING Room call (it is not a
     * suspend function), so calling it from a Main-dispatched scope throws
     * "cannot access database on the main thread".
     */
    suspend fun importFromUri(context: Context, uri: Uri): Int =
        withContext(Dispatchers.IO) { importInternal(context, uri) }

    private suspend fun importInternal(context: Context, uri: Uri): Int {
        val text = context.contentResolver.openInputStream(uri)
            ?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalArgumentException("Couldn't read that file.")

        val root = try {
            JSONObject(text)
        } catch (_: Exception) {
            throw IllegalArgumentException("That isn't a valid backup file.")
        }
        if (!root.has("items") && !root.has("notes") && !root.has("tags")) {
            throw IllegalArgumentException("That doesn't look like a Chronos backup.")
        }

        val db = AppDatabase.get(context)
        var n = 0
        // Destructive by design — see the class doc.
        db.clearAllTables()

        root.arr("tags").forEachObj { o ->
            db.tagDao().upsert(TagEntity(
                id = o.optLong("id"), label = o.optString("label"),
                colorArgb = o.optLong("colorArgb", 0xFF9E9E9E),
                sortOrder = o.optInt("sortOrder"),
                builtIn = o.optBoolean("builtIn"))); n++
        }
        root.arr("todoTabs").forEachObj { o ->
            db.todoTabDao().upsert(TodoTab(
                id = o.optLong("id"), name = o.optString("name"),
                colorArgb = o.optLong("colorArgb", 0xFF6B7280),
                sortOrder = o.optInt("sortOrder"),
                autoCategorize = o.optString("autoCategorize").ifBlank { "GENERIC" },
                pinned = o.optBoolean("pinned"))); n++
        }
        root.arr("items").forEachObj { o ->
            db.plannerItemDao().upsert(PlannerItem(
                id = o.optLong("id"),
                title = o.optString("title"),
                type = o.optString("type").ifBlank { "TODO" },
                tagId = o.longOrNull("tagId"),
                startMinute = o.intOrNull("startMinute"),
                durationMinutes = o.optInt("durationMinutes", 30),
                finishDate = o.stringOrNull("finishDate"),
                finishMinute = o.intOrNull("finishMinute"),
                pinnedMinute = o.intOrNull("pinnedMinute"),
                date = o.stringOrNull("date"),
                recurrence = o.optString("recurrence").ifBlank { "NONE" },
                customUnit = o.stringOrNull("customUnit"),
                customInterval = o.optInt("customInterval", 1),
                weekdayMask = o.optInt("weekdayMask"),
                anchorDate = o.stringOrNull("anchorDate"),
                sectionOverride = o.stringOrNull("sectionOverride"),
                completedDates = o.optString("completedDates"),
                completed = o.optBoolean("completed"),
                excludedDates = o.optString("excludedDates"),
                remindOverdue = o.optBoolean("remindOverdue"),
                reminderOffsets = o.optString("reminderOffsets"),
                notifiedKey = o.optString("notifiedKey"),
                notes = o.optString("notes"),
                sortOrder = o.optInt("sortOrder"),
                sourceType = o.stringOrNull("sourceType"),
                sourceId = o.longOrNull("sourceId"),
                todoTabId = o.longOrNull("todoTabId"),
                priority = o.optInt("priority"),
                groupId = o.longOrNull("groupId"),
                linkType = o.stringOrNull("linkType"),
                linkUri = o.stringOrNull("linkUri"),
                linkLabel = o.stringOrNull("linkLabel"),
                trackHabit = o.optBoolean("trackHabit"))); n++
        }
        root.arr("todoGroups").forEachObj { o ->
            db.todoGroupDao().upsert(com.routineplanner.app.data.entity.TodoGroup(
                id = o.optLong("id"), name = o.optString("name"),
                tabId = o.longOrNull("tabId"),
                collapsed = o.optBoolean("collapsed"),
                sortOrder = o.optInt("sortOrder"))); n++
        }
        root.arr("notes").forEachObj { o ->
            db.noteDao().upsert(NoteEntity(
                id = o.optLong("id"), title = o.optString("title"),
                body = o.optString("body"), colorArgb = o.optLong("colorArgb"),
                pinned = o.optBoolean("pinned"),
                updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
                sortOrder = o.optInt("sortOrder"),
                deletedAt = o.longOrNull("deletedAt"))); n++
        }
        root.arr("cardio").forEachObj { o ->
            db.cardioDao().upsert(CardioPlan(
                id = o.optLong("id"), weekStart = o.optString("weekStart"),
                dayIndex = o.optInt("dayIndex"),
                machine = o.optString("machine").ifBlank { "Run" },
                measureByDistance = o.optBoolean("measureByDistance", true),
                distanceKm = o.optDouble("distanceKm", 5.0).toFloat(),
                durationMinutes = o.optInt("durationMinutes", 30),
                intensity = o.optString("intensity").ifBlank { "Easy" },
                section = o.optString("section").ifBlank { "MORNING" },
                enabled = o.optBoolean("enabled"))); n++
        }
        root.arr("strength").forEachObj { o ->
            db.strengthDao().upsert(StrengthPlan(
                id = o.optLong("id"), weekStart = o.optString("weekStart"),
                dayIndex = o.optInt("dayIndex"),
                workout = o.optString("workout").ifBlank { "Full Body" },
                section = o.optString("section").ifBlank { "EVENING" },
                enabled = o.optBoolean("enabled"))); n++
        }
        root.arr("meals").forEachObj { o ->
            db.mealDao().upsert(MealPlan(
                id = o.optLong("id"), weekStart = o.optString("weekStart"),
                kind = o.optString("kind").ifBlank { "COOK_DINNER" },
                dayNames = o.optString("dayNames"),
                section = o.optString("section").ifBlank { "EVENING" },
                daySections = o.optString("daySections"),
                enabled = o.optBoolean("enabled", true))); n++
        }
        root.arr("bigReminders").forEachObj { o ->
            db.bigReminderDao().upsert(BigReminder(
                id = o.optLong("id"), title = o.optString("title"),
                dueDate = o.optString("dueDate"),
                cost = if (o.isNull("cost")) null else o.optDouble("cost"),
                tagId = o.longOrNull("tagId"), notes = o.optString("notes"),
                recurrenceMonths = o.optInt("recurrenceMonths"),
                reminderOffsets = o.optString("reminderOffsets").ifBlank { "7:DAY" },
                completed = o.optBoolean("completed"),
                notifiedKey = o.optString("notifiedKey"))); n++
        }
        root.arr("weekPresets").forEachObj { o ->
            db.weekPresetDao().upsert(WeekPreset(
                id = o.optLong("id"), name = o.optString("name"),
                payload = o.optString("payload"),
                createdAt = o.optString("createdAt")
                    .ifBlank { DateUtil.format(DateUtil.today()) })); n++
        }
        root.arr("habitMarks").forEachObj { o ->
            db.habitMarkDao().upsert(HabitMark(
                habitKey = o.optString("habitKey"), date = o.optString("date"),
                status = o.optString("status"))); n++
        }
        root.arr("habitReminders").forEachObj { o ->
            db.habitReminderDao().upsert(HabitReminder(
                habitKey = o.optString("habitKey"),
                minuteOfDay = o.optInt("minuteOfDay"))); n++
        }
        root.arr("workSessions").forEachObj { o ->
            db.workSessionDao().upsert(WorkSession(
                id = o.optLong("id"), date = o.optString("date"),
                startMillis = o.optLong("startMillis"),
                endMillis = o.longOrNull("endMillis"))); n++
        }
        root.arr("workBreaks").forEachObj { o ->
            db.workBreakDao().upsert(WorkBreak(
                id = o.optLong("id"), sessionId = o.optLong("sessionId"),
                type = o.optString("type").ifBlank { "MISC" },
                startMillis = o.optLong("startMillis"),
                endMillis = o.longOrNull("endMillis"))); n++
        }
        root.arr("trackTasks").forEachObj { o ->
            db.trackTaskDao().upsert(TrackTask(
                id = o.optLong("id"), name = o.optString("name"),
                archived = o.optBoolean("archived"))); n++
        }
        root.arr("taskEntries").forEachObj { o ->
            db.taskEntryDao().upsert(TaskEntry(
                id = o.optLong("id"), taskId = o.optLong("taskId"),
                sessionId = o.longOrNull("sessionId"),
                startMillis = o.optLong("startMillis"),
                endMillis = o.longOrNull("endMillis"))); n++
        }
        root.arr("postureEvents").forEachObj { o ->
            db.postureEventDao().upsert(PostureEvent(
                id = o.optLong("id"), sessionId = o.optLong("sessionId"),
                millis = o.optLong("millis"),
                standing = o.optBoolean("standing"))); n++
        }

        // ── Settings ──
        root.optJSONObject("settings")?.let { obj ->
            val map = HashMap<String, Any>()
            obj.keys().forEach { k ->
                val v = obj.get(k)
                map[k] = when (v) {
                    is JSONArray -> (0 until v.length()).map { v.optString(it) }.toSet()
                    else -> v
                }
                n++
            }
            SettingsStore(context).restorePreferences(map)
            // The restored sound may differ → publish its channel generation.
            com.routineplanner.app.notification.Notifier.ensureChannels(context)
        }
        // ── CRITICAL: repair the AUTOINCREMENT counters ──
        // clearAllTables() resets sqlite_sequence, and inserts that carry an
        // EXPLICIT id do not advance it. So after restoring items 1..100, the
        // counter still reads 0 and the next NEW task would be handed id=1 —
        // which, with OnConflictStrategy.REPLACE, silently OVERWRITES a restored
        // row. Push each counter past the highest id we just wrote.
        repairAutoIncrement(db)

        // A backup with no tags (or a partial one) would otherwise leave the app
        // tagless until the next cold start, because seedIfEmpty() only runs at
        // VM construction. Re-seed defensively — it's a no-op when tags exist.
        if (db.tagDao().count() == 0) {
            DefaultTags.seed.forEach { db.tagDao().upsert(it) }
        }

        return n
    }

    /** Advances every AUTOINCREMENT counter past the largest restored id. */
    private fun repairAutoIncrement(db: AppDatabase) {
        // Names verified against each entity's @Entity(tableName = ...) — a typo
        // here fails SILENTLY and leaves that table's counter broken.
        val tables = listOf(
            "planner_items", "tags", "cardio_plan", "strength_plan", "meal_plan",
            "big_reminders", "week_presets", "todo_tab", "todo_group", "notes",
            "work_session", "work_break", "track_task", "task_entry", "posture_event")
        val helper = db.openHelper.writableDatabase
        tables.forEach { table ->
            runCatching {
                // sqlite_sequence only has a row once an AUTOINCREMENT insert has
                // happened, so INSERT-or-UPDATE it to MAX(id) of the restored rows.
                helper.execSQL(
                    "INSERT INTO sqlite_sequence (name, seq) " +
                        "SELECT '" + table + "', IFNULL(MAX(id), 0) FROM " + table + " " +
                        "WHERE NOT EXISTS (SELECT 1 FROM sqlite_sequence WHERE name = '" + table + "')")
                helper.execSQL(
                    "UPDATE sqlite_sequence SET seq = (SELECT IFNULL(MAX(id), 0) FROM " + table + ") " +
                        "WHERE name = '" + table + "'")
            }
        }
    }

    // ── JSON helpers ──

    private fun obj(vararg pairs: Pair<String, Any?>): JSONObject {
        val o = JSONObject()
        pairs.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) }
        return o
    }

    private fun <T> List<T>.toJson(map: (T) -> JSONObject): JSONArray {
        val arr = JSONArray()
        forEach { arr.put(map(it)) }
        return arr
    }

    private fun JSONObject.arr(name: String): JSONArray =
        if (has(name)) optJSONArray(name) ?: JSONArray() else JSONArray()

    private inline fun JSONArray.forEachObj(block: (JSONObject) -> Unit) {
        for (i in 0 until length()) optJSONObject(i)?.let(block)
    }

    private fun JSONObject.stringOrNull(name: String): String? =
        if (isNull(name)) null else optString(name).ifBlank { null }

    private fun JSONObject.longOrNull(name: String): Long? =
        if (isNull(name)) null else optLong(name)

    private fun JSONObject.intOrNull(name: String): Int? =
        if (isNull(name)) null else optInt(name)
}
