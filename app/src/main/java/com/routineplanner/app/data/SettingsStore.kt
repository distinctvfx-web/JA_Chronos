package com.routineplanner.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.routineplanner.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsStore(private val context: Context) {
    // Synchronous theme cache: DataStore is async, so the very first frames used
    // the default theme and flashed. MainActivity reads this mirror instantly.
    /** The last-saved theme, readable synchronously (no DataStore await). */
    val cachedTheme: String? get() = cachedThemeName(context)

    // ── Backup support ──
    // Generic, key-agnostic access to the whole preference set. Hand-listing keys
    // guarantees the list rots: any setting added later is silently absent from
    // every backup taken after it. This reads whatever is actually there.

    /** Every stored preference as name → value. */
    suspend fun allPreferences(): Map<String, Any> =
        context.dataStore.data.first().asMap()
            .map { (k, v) -> k.name to v }
            .toMap()

    /**
     * Replaces the stored preferences with [values] (used by backup restore).
     *
     * One-shot MIGRATION guards are deliberately preserved rather than restored:
     * they describe what has already been done to *this* database, not a user
     * preference. Wiping them makes the migration re-run — and the grocery retag
     * in particular re-categorises every item from its title, silently
     * overwriting any tag the user had set by hand.
     */
    suspend fun restorePreferences(values: Map<String, Any>) {
        val migrationGuards = setOf("grocery_retag_v2")
        val preserved = context.dataStore.data.first().asMap()
            .filter { (k, _) -> k.name in migrationGuards }
            .map { (k, v) -> k.name to v }
            .toMap()
        context.dataStore.edit { prefs ->
            prefs.clear()
            values.forEach { (name, v) ->
                when (v) {
                    is Boolean -> prefs[booleanPreferencesKey(name)] = v
                    is Int -> prefs[intPreferencesKey(name)] = v
                    is Long -> prefs[longPreferencesKey(name)] = v
                    is Double -> prefs[doublePreferencesKey(name)] = v
                    is Float -> prefs[floatPreferencesKey(name)] = v
                    is String -> prefs[stringPreferencesKey(name)] = v
                    is Set<*> -> prefs[stringSetPreferencesKey(name)] =
                        v.map { it.toString() }.toSet()
                    // JSON numbers arrive as Int/Long/Double; anything else is
                    // stored as text rather than dropped.
                    else -> prefs[stringPreferencesKey(name)] = v.toString()
                }
            }
        }
        // Re-apply the preserved migration guards (see the doc above). Any guard
        // the RESTORED file also carries is fine — the union is what we want.
        context.dataStore.edit { prefs ->
            preserved.forEach { (name, v) ->
                if (v is Boolean) prefs[booleanPreferencesKey(name)] = v
            }
        }
        // Keep the synchronous mirrors (theme, sound) in step with what we restored.
        (values["theme_mode"] as? String)?.let { cacheTheme(context, it) }
        (values["notif_sound"] as? String)?.let { cacheSound(context, it) }
    }

    /**
     * Is [minuteOfDay] inside the user's quiet hours? Read SYNCHRONOUSLY, because
     * the check happens inside a broadcast receiver that can't await DataStore.
     *
     * Handles ranges that cross midnight (e.g. 22:00 → 07:00).
     */
    val cachedQuietHours: Triple<Boolean, Int, Int> get() = cachedQuiet(context)

    /** The chosen sound, readable synchronously (channels are built off-thread). */
    val cachedSound: String get() = cachedSoundName(context)

    companion object {
        private const val CACHE = "settings_cache"
        fun cachedThemeName(context: Context): String? =
            context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
                .getString("theme_mode", null)
        fun cachedSoundName(context: Context): String =
            context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
                .getString("notif_sound", "") ?: ""
        fun cachedQuiet(context: Context): Triple<Boolean, Int, Int> {
            val p = context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
            return Triple(
                p.getBoolean("quiet_enabled", false),
                p.getInt("quiet_start", 22 * 60),
                p.getInt("quiet_end", 7 * 60))
        }
        fun cacheQuiet(context: Context, enabled: Boolean, start: Int, end: Int) {
            context.getSharedPreferences(CACHE, Context.MODE_PRIVATE).edit()
                .putBoolean("quiet_enabled", enabled)
                .putInt("quiet_start", start)
                .putInt("quiet_end", end)
                .apply()
        }
        /** True when [minuteOfDay] falls inside [start]..[end], which may wrap midnight. */
        fun inQuietWindow(minuteOfDay: Int, start: Int, end: Int): Boolean =
            if (start == end) false
            else if (start < end) minuteOfDay in start until end
            else minuteOfDay >= start || minuteOfDay < end   // wraps midnight

        fun cacheSound(context: Context, uri: String) {
            context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
                .edit().putString("notif_sound", uri).apply()
        }
        fun cacheTheme(context: Context, name: String) {
            context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
                .edit().putString("theme_mode", name).apply()
        }
    }

    private val themeKey = stringPreferencesKey("theme_mode")
    private val appliedPresetKey = stringPreferencesKey("applied_preset")

    // One-time flag: have we re-categorised grocery tabs after the section rename
    // (Baking & Pantry → Baking, etc.)? Runs once on first launch after the update.
    private val groceryRetagKey = booleanPreferencesKey("grocery_retag_v2")
    // ── Work time tracking (Track page) — all intervals in minutes. Defaults
    // follow the sit-stand / micro-break / exercise-snack / hydration evidence;
    // every one is user-adjustable. ──
    private val kSitStand = booleanPreferencesKey("trk_sitstand_on")
    private val kSitMin = intPreferencesKey("trk_sit_min")
    private val kStandMin = intPreferencesKey("trk_stand_min")
    private val kMoveOn = booleanPreferencesKey("trk_move_on")
    private val kMoveMin = intPreferencesKey("trk_move_min")
    private val kWaterOn = booleanPreferencesKey("trk_water_on")
    private val kWaterMin = intPreferencesKey("trk_water_min")
    private val kSnackOn = booleanPreferencesKey("trk_snack_on")
    private val kSnackMin = intPreferencesKey("trk_snack_min")
    private val kEyeOn = booleanPreferencesKey("trk_eye_on")
    private val kExercises = stringPreferencesKey("trk_exercises")
    private val kHabitLink = stringPreferencesKey("trk_habit_link")
    val trackPrefs: Flow<TrackPrefs> = context.dataStore.data.map { p ->
        TrackPrefs(
            sitStandOn = p[kSitStand] ?: true,
            sitMin = p[kSitMin] ?: 40,
            standMin = p[kStandMin] ?: 20,
            moveOn = p[kMoveOn] ?: true,
            moveMin = p[kMoveMin] ?: 45,
            waterOn = p[kWaterOn] ?: true,
            waterMin = p[kWaterMin] ?: 60,
            snackOn = p[kSnackOn] ?: true,
            snackMin = p[kSnackMin] ?: 120,
            eyeOn = p[kEyeOn] ?: false,
            exercises = (p[kExercises] ?: "pushups,squats,curls,stretch,walk")
                .split(",").filter { it.isNotBlank() },
            habitLink = p[kHabitLink] ?: "")
    }
    suspend fun setTrackPrefs(v: TrackPrefs) {
        context.dataStore.edit { p ->
            p[kSitStand] = v.sitStandOn; p[kSitMin] = v.sitMin; p[kStandMin] = v.standMin
            p[kMoveOn] = v.moveOn; p[kMoveMin] = v.moveMin
            p[kWaterOn] = v.waterOn; p[kWaterMin] = v.waterMin
            p[kSnackOn] = v.snackOn; p[kSnackMin] = v.snackMin
            p[kEyeOn] = v.eyeOn
            p[kExercises] = v.exercises.joinToString(",")
            p[kHabitLink] = v.habitLink
        }
    }

    // Tasks grid: unified card order as a CSV of card keys
    // ("default", "dailies", "tab:<id>", "note:<id>"). Unknown keys append last.
    private val gridOrderKey = stringPreferencesKey("tasks_grid_order")
    val gridOrder: Flow<String> = context.dataStore.data.map { it[gridOrderKey] ?: "" }
    suspend fun setGridOrder(csv: String) { context.dataStore.edit { it[gridOrderKey] = csv } }

    // Notification sound: a ringtone content URI, "" = system default,
    // or "silent" = no sound. Also mirrored to SharedPreferences because
    // channels are (re)built from broadcast receivers that can't await DataStore.
    private val soundKey = stringPreferencesKey("notif_sound")
    val notifSound: Flow<String> = context.dataStore.data.map { it[soundKey] ?: "" }
    suspend fun setNotifSound(uri: String) {
        cacheSound(context, uri)
        context.dataStore.edit { it[soundKey] = uri }
    }

    // One-shot: re-key activity plans that were stored under a Sunday weekStart.
    private val planWeekFixKey = booleanPreferencesKey("plan_weekstart_fix_v1")
    val planWeekFixDone: Flow<Boolean> = context.dataStore.data.map { it[planWeekFixKey] ?: false }
    suspend fun setPlanWeekFixDone(v: Boolean) { context.dataStore.edit { it[planWeekFixKey] = v } }

    // Habits pause/holiday mode: "startIso,endIso" (inclusive) or "" = off.
    private val habitPauseKey = stringPreferencesKey("habit_pause")
    val habitPause: Flow<String> = context.dataStore.data.map { it[habitPauseKey] ?: "" }
    suspend fun setHabitPause(v: String) { context.dataStore.edit { it[habitPauseKey] = v } }

    // Keep-grid: which built-in lists are pinned ("default", "dailies") as CSV.
    private val pinnedBuiltinsKey = stringPreferencesKey("pinned_builtins")
    val pinnedBuiltins: Flow<String> = context.dataStore.data.map { it[pinnedBuiltinsKey] ?: "" }
    suspend fun setPinnedBuiltins(csv: String) { context.dataStore.edit { it[pinnedBuiltinsKey] = csv } }

    // Habits: whether cardio/strength workouts are auto-tracked on the Habits page.
    private val trackWorkoutsKey = booleanPreferencesKey("track_workouts")
    val trackWorkouts: Flow<Boolean> = context.dataStore.data.map { it[trackWorkoutsKey] ?: true }
    suspend fun setTrackWorkouts(v: Boolean) { context.dataStore.edit { it[trackWorkoutsKey] = v } }
    val groceryRetagDone: Flow<Boolean> = context.dataStore.data.map { it[groceryRetagKey] ?: false }
    suspend fun setGroceryRetagDone(v: Boolean) { context.dataStore.edit { it[groceryRetagKey] = v } }

    // Card style: true = full colored cards (older look); false = gray cards with
    // color used only as accents (bar/text/tick). Default false (current style).
    private val coloredCardsKey = booleanPreferencesKey("colored_cards")
    val coloredCards: Flow<Boolean> = context.dataStore.data.map { it[coloredCardsKey] ?: false }
    suspend fun setColoredCards(v: Boolean) { context.dataStore.edit { it[coloredCardsKey] = v } }

    // Whether to raise notifications for synced Google Calendar events too.
    private val gcalNotifyKey = booleanPreferencesKey("gcal_notifications")
    val gcalNotifications: Flow<Boolean> = context.dataStore.data.map { it[gcalNotifyKey] ?: false }
    suspend fun setGcalNotifications(v: Boolean) { context.dataStore.edit { it[gcalNotifyKey] = v } }

    // Lead time (minutes before the event) for Google-event notifications.
    private val gcalLeadKey = intPreferencesKey("gcal_lead_minutes")
    val gcalLeadMinutes: Flow<Int> = context.dataStore.data.map { it[gcalLeadKey] ?: 15 }
    suspend fun setGcalLeadMinutes(v: Int) { context.dataStore.edit { it[gcalLeadKey] = v } }

    // Customizable day-section start minutes (CSV in enum order) + day window.
    private val sectionStartsKey = stringPreferencesKey("section_starts")
    val sectionStarts: Flow<String?> = context.dataStore.data.map { it[sectionStartsKey] }
    suspend fun setSectionStarts(csv: String) { context.dataStore.edit { it[sectionStartsKey] = csv } }
    private val dayStartKey = intPreferencesKey("day_start_min")
    private val dayEndKey = intPreferencesKey("day_end_min")
    val dayStartMin: Flow<Int> = context.dataStore.data.map { it[dayStartKey] ?: 300 }
    val dayEndMin: Flow<Int> = context.dataStore.data.map { it[dayEndKey] ?: 1380 }
    suspend fun setDayWindow(startMin: Int, endMin: Int) {
        context.dataStore.edit { it[dayStartKey] = startMin; it[dayEndKey] = endMin }
    }

    // Quiet hours: suppress notifications between start and end (minutes from
    // midnight). Wraps midnight when start > end (e.g. 22:00 → 07:00).
    private val quietEnabledKey = booleanPreferencesKey("quiet_enabled")
    private val quietStartKey = intPreferencesKey("quiet_start_min")
    private val quietEndKey = intPreferencesKey("quiet_end_min")
    val quietEnabled: Flow<Boolean> = context.dataStore.data.map { it[quietEnabledKey] ?: false }
    val quietStart: Flow<Int> = context.dataStore.data.map { it[quietStartKey] ?: 1320 }  // 22:00
    val quietEnd: Flow<Int> = context.dataStore.data.map { it[quietEndKey] ?: 420 }        // 07:00
    suspend fun setQuietEnabled(v: Boolean) {
        context.dataStore.edit { it[quietEnabledKey] = v }
        val q = cachedQuiet(context)
        cacheQuiet(context, v, q.second, q.third)
    }
    suspend fun setQuietHours(startMin: Int, endMin: Int) {
        context.dataStore.edit { it[quietStartKey] = startMin; it[quietEndKey] = endMin }
        cacheQuiet(context, cachedQuiet(context).first, startMin, endMin)
    }

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        runCatching { ThemeMode.valueOf(prefs[themeKey] ?: ThemeMode.SYSTEM.name) }
            .getOrDefault(ThemeMode.SYSTEM)
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        cacheTheme(context, mode.name)
        context.dataStore.edit { it[themeKey] = mode.name }
    }

    val appliedPreset: Flow<String?> = context.dataStore.data.map { it[appliedPresetKey] }
    suspend fun setAppliedPreset(name: String?) {
        context.dataStore.edit {
            if (name == null) it.remove(appliedPresetKey) else it[appliedPresetKey] = name
        }
    }

    private val syncModeKey = stringPreferencesKey("sync_mode")
    val syncMode: Flow<com.routineplanner.app.sync.SyncMode> = context.dataStore.data.map { prefs ->
        runCatching { com.routineplanner.app.sync.SyncMode.valueOf(prefs[syncModeKey] ?: "OFF") }
            .getOrDefault(com.routineplanner.app.sync.SyncMode.OFF)
    }
    suspend fun setSyncMode(mode: com.routineplanner.app.sync.SyncMode) {
        context.dataStore.edit { it[syncModeKey] = mode.name }
    }

    // Time format: true = 24-hour (default), false = am/pm.
    private val use24HourKey = booleanPreferencesKey("use_24_hour")
    val use24Hour: Flow<Boolean> = context.dataStore.data.map { it[use24HourKey] ?: true }
    suspend fun setUse24Hour(v: Boolean) {
        context.dataStore.edit { it[use24HourKey] = v }
    }

    // Week start: true = Monday (default), false = Sunday.
    private val weekStartMondayKey = booleanPreferencesKey("week_start_monday")
    val weekStartsMonday: Flow<Boolean> = context.dataStore.data.map { it[weekStartMondayKey] ?: true }
    suspend fun setWeekStartsMonday(v: Boolean) {
        context.dataStore.edit { it[weekStartMondayKey] = v }
    }

    // Hemisphere for seasonal coloring: true = southern (default, NZ), false = northern.
    private val southernKey = booleanPreferencesKey("southern_hemisphere")
    val southernHemisphere: Flow<Boolean> = context.dataStore.data.map { it[southernKey] ?: true }
    suspend fun setSouthernHemisphere(v: Boolean) {
        context.dataStore.edit { it[southernKey] = v }
    }

    // Last-used Routine view (DAY / WEEK / MONTH) so the screen reopens where the
    // user left it.
    private val routineViewModeKey = stringPreferencesKey("routine_view_mode")
    val routineViewMode: Flow<String> = context.dataStore.data.map { it[routineViewModeKey] ?: "DAY" }
    suspend fun setRoutineViewMode(v: String) {
        context.dataStore.edit { it[routineViewModeKey] = v }
    }

    // Per-calendar display color overrides, encoded as "name=argb;name2=argb2".
    // Calendar names with '=' or ';' are sanitized on write.
    private val calendarColorsKey = stringPreferencesKey("calendar_colors")
    val calendarColors: Flow<Map<String, Long>> = context.dataStore.data.map { prefs ->
        (prefs[calendarColorsKey] ?: "").split(";").mapNotNull { entry ->
            val i = entry.lastIndexOf('=')
            if (i <= 0) return@mapNotNull null
            val name = entry.substring(0, i)
            val argb = entry.substring(i + 1).toLongOrNull() ?: return@mapNotNull null
            name to argb
        }.toMap()
    }
    suspend fun setCalendarColor(name: String, argb: Long) {
        val safeName = name.replace("=", " ").replace(";", " ")
        context.dataStore.edit { prefs ->
            val current = (prefs[calendarColorsKey] ?: "").split(";")
                .mapNotNull { e -> val i = e.lastIndexOf('='); if (i <= 0) null else e.substring(0, i) to e.substring(i + 1) }
                .toMap().toMutableMap()
            current[safeName] = argb.toString()
            prefs[calendarColorsKey] = current.entries.joinToString(";") { "${it.key}=${it.value}" }
        }
    }


    // Included calendar IDs. Stored as a newline-joined string. A value of null
    // (key absent) means "include all" (default until the user picks).
    private val includedCalsKey = stringPreferencesKey("included_calendars")
    val includedCalendars: Flow<Set<String>?> = context.dataStore.data.map { prefs ->
        prefs[includedCalsKey]?.split("\n")?.filter { it.isNotBlank() }?.toSet()
    }
    suspend fun setIncludedCalendars(ids: Set<String>?) {
        context.dataStore.edit {
            if (ids == null) it.remove(includedCalsKey)
            else it[includedCalsKey] = ids.joinToString("\n")
        }
    }
}


/** User-adjustable Track-page nudge preferences (intervals in minutes). */
data class TrackPrefs(
    val sitStandOn: Boolean = true,
    val sitMin: Int = 40,
    val standMin: Int = 20,
    val moveOn: Boolean = true,
    val moveMin: Int = 45,
    val waterOn: Boolean = true,
    val waterMin: Int = 60,
    val snackOn: Boolean = true,
    val snackMin: Int = 120,
    val eyeOn: Boolean = false,
    val exercises: List<String> = listOf("pushups", "squats", "curls", "stretch", "walk"),
    val habitLink: String = ""
)
