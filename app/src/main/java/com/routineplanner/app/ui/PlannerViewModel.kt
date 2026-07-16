package com.routineplanner.app.ui

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.routineplanner.app.data.*
import com.routineplanner.app.data.entity.*
import com.routineplanner.app.notification.ExactAlarmScheduler
import com.routineplanner.app.notification.Notifier
import com.routineplanner.app.notification.ReminderScheduler
import com.routineplanner.app.ui.theme.ThemeMode
import com.routineplanner.app.util.DateUtil
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@dagger.hilt.android.lifecycle.HiltViewModel
class PlannerViewModel @javax.inject.Inject constructor(
    app: Application,
    private val repo: PlannerRepository,
    private val settings: SettingsStore
) : AndroidViewModel(app) {

    val themeMode: StateFlow<ThemeMode> =
        // Seeded from the SYNCHRONOUS cache: DataStore resolves a few frames
        // later, and starting on the wrong theme is what caused the flashes.
        settings.themeMode.stateIn(viewModelScope, SharingStarted.Eagerly,
            runCatching { ThemeMode.valueOf(settings.cachedTheme ?: "SYSTEM") }
                .getOrDefault(ThemeMode.SYSTEM))
    fun setTheme(mode: ThemeMode) = viewModelScope.launch { settings.setThemeMode(mode) }

    /**
     * After a backup restore every id has changed, so previously scheduled alarms
     * point at rows that no longer exist. Re-arm everything from the restored data.
     */
    suspend fun rescheduleAllAfterRestore() {
        val ctx = getApplication<android.app.Application>()
        // Item reminders + habit reminders are rebuilt from scratch by their own
        // schedulers; the work-nudge series is only valid while clocked in.
        runCatching { scheduleItemReminders(ctx, repo.itemsOnce()) }
        scheduleHabitReminders().join()
        com.routineplanner.app.notification.TrackNudger.cancelAll(ctx)
        com.routineplanner.app.notification.Notifier.cancelTracking(ctx)
        repo.openSession()?.let { open ->
            com.routineplanner.app.notification.Notifier.notifyTracking(
                ctx, open.startMillis, onBreak = repo.openBreak() != null)
        }
        com.routineplanner.app.notification.Notifier.ensureChannels(ctx)
    }

    /** Chosen notification sound ("" = system default, "silent" = none). */
    val notifSound: StateFlow<String> =
        settings.notifSound.stateIn(viewModelScope, SharingStarted.Eagerly,
            settings.cachedSound)
    fun setNotifSound(uri: String) = viewModelScope.launch {
        settings.setNotifSound(uri)
        // Channels freeze their sound at creation, so publish the new generation
        // (and retire the old) right away — otherwise the change appears to do
        // nothing until the next cold start.
        com.routineplanner.app.notification.Notifier.ensureChannels(
            getApplication<android.app.Application>())
    }

    val appliedPreset: StateFlow<String?> =
        settings.appliedPreset.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val coloredCards: StateFlow<Boolean> =
        settings.coloredCards.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun setColoredCards(v: Boolean) = viewModelScope.launch { settings.setColoredCards(v) }

    val gcalNotifications: StateFlow<Boolean> =
        settings.gcalNotifications.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun setGcalNotifications(v: Boolean) = viewModelScope.launch { settings.setGcalNotifications(v) }

    val gcalLeadMinutes: StateFlow<Int> =
        settings.gcalLeadMinutes.stateIn(viewModelScope, SharingStarted.Eagerly, 15)
    fun setGcalLeadMinutes(v: Int) = viewModelScope.launch { settings.setGcalLeadMinutes(v) }

    private val _selectedDate = MutableStateFlow(DateUtil.today())
    val selectedDate: StateFlow<LocalDate> = _selectedDate
    fun selectDate(date: LocalDate) { _selectedDate.value = date }

    // Planner week anchor (Monday)
    // Keys the ACTIVITY PLANS (cardio/strength/meals), which are stored
    // Monday-based (dayIndex 0 = Monday) — so this must be a TRUE Monday, not the
    // user's display week-start. With a Sunday-start preference this used to be a
    // Sunday, and every planned workout/meal was generated one day early.
    private val _weekStart = MutableStateFlow(DateUtil.planWeekStart(DateUtil.today()))
    val weekStart: StateFlow<LocalDate> = _weekStart
    fun setWeekStart(d: LocalDate) {
        _weekStart.value = DateUtil.planWeekStart(d)
        viewModelScope.launch { repo.ensureWeek(DateUtil.format(_weekStart.value)) }
    }
    fun shiftWeek(weeks: Long) { setWeekStart(_weekStart.value.plusWeeks(weeks)) }

    init {
        viewModelScope.launch { repo.seedIfEmpty(); repo.ensureWeek(DateUtil.format(_weekStart.value)) }
        // One-shot: plans stored under a Sunday weekStart (from the old display-
        // preference bug) are re-keyed to the true Monday of their week, or they'd
        // be orphaned by the corrected keying.
        viewModelScope.launch {
            if (!settings.planWeekFixDone.first()) {
                val n = repo.repairPlanWeekStarts()
                settings.setPlanWeekFixDone(true)
                if (n > 0) _snackbarEvents.tryEmit(
                    SnackEvent("Fixed $n mis-scheduled plan row(s)", undoable = false))
            }
        }
        // Self-heal: put back any task stranded in a group that no longer exists
        // (such items render in NEITHER the grouped nor the ungrouped list, so they
        // are effectively invisible). Silent no-op when there's nothing to fix.
        viewModelScope.launch {
            val fixed = repo.repairOrphanedGroups()
            if (fixed > 0) _snackbarEvents.tryEmit(
                SnackEvent("Recovered $fixed hidden task(s)", undoable = false))
        }
        // Auto-defer: any DATED, unchecked, non-recurring to-do whose date has
        // passed rolls forward to today on launch (user opted: dated tasks only).
        viewModelScope.launch {
            val today = DateUtil.today()
            repo.itemsOnce().forEach { it2 ->
                if (it2.type == "TODO" && !it2.completed && it2.date != null &&
                    com.routineplanner.app.data.RecurrencePreset.fromName(it2.recurrence) ==
                        com.routineplanner.app.data.RecurrencePreset.NONE) {
                    val d2 = DateUtil.parseOrNull(it2.date)
                    if (d2 != null && d2.isBefore(today)) {
                        repo.autoDeferToToday(it2.id, DateUtil.format(today))
                    }
                }
            }
        }
        // If we're still clocked in from earlier TODAY, restore the ongoing
        // notification after a process restart (stale sessions from previous
        // days go through the resolveStaleSession dialog instead).
        viewModelScope.launch {
            val open = repo.openSession()
            if (open != null && open.date == DateUtil.format(DateUtil.today())) {
                com.routineplanner.app.notification.Notifier.notifyTracking(
                    trackCtx(), open.startMillis, onBreak = repo.openBreak() != null)
            }
        }
        // Re-arm per-habit reminders for the coming week on every launch.
        scheduleHabitReminders()
        // One-time: migrate old grocery tag names to the new sections, then mark done.
        viewModelScope.launch {
            if (!settings.groceryRetagDone.first()) {
                repo.migrateGroceryTags()
                settings.setGroceryRetagDone(true)
            }
        }
        viewModelScope.launch {
            settings.use24Hour.collect { com.routineplanner.app.util.TimeUtil.use24Hour = it }
        }
        // Mirror quiet hours into the synchronous cache the receivers read. Existing
        // users have the DataStore values but no cache entry yet, so seed it here
        // (and keep it live if the setting changes).
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                settings.quietEnabled, settings.quietStart, settings.quietEnd
            ) { on, st, en -> Triple(on, st, en) }.collect { (on, st, en) ->
                com.routineplanner.app.data.SettingsStore.cacheQuiet(
                    getApplication(), on, st, en)
            }
        }
        viewModelScope.launch {
            settings.weekStartsMonday.collect { com.routineplanner.app.util.DateUtil.weekStartsMonday = it }
        }
        viewModelScope.launch {
            settings.southernHemisphere.collect { com.routineplanner.app.util.Seasons.southern = it }
        }
        viewModelScope.launch {
            settings.sectionStarts.collect { com.routineplanner.app.data.Boundaries.loadStartsCsv(it) }
        }
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(settings.dayStartMin, settings.dayEndMin) { s, e -> s to e }
                .collect { (s, e) -> com.routineplanner.app.data.Boundaries.setDayWindow(s, e) }
        }
        // Whenever the item set changes, (re)schedule timed reminder alarms.
        viewModelScope.launch {
            repo.items().collect { list ->
                runCatching { scheduleItemReminders(getApplication(), list) }
            }
        }
    }

    // ── Day-section boundaries (customizable) ──
    val sectionStarts: StateFlow<String?> =
        settings.sectionStarts.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val dayStartMin: StateFlow<Int> =
        settings.dayStartMin.stateIn(viewModelScope, SharingStarted.Eagerly, 300)
    val dayEndMin: StateFlow<Int> =
        settings.dayEndMin.stateIn(viewModelScope, SharingStarted.Eagerly, 1380)
    fun setSectionStart(sec: com.routineplanner.app.data.DaySection, minute: Int) = viewModelScope.launch {
        com.routineplanner.app.data.Boundaries.setStart(sec, minute)
        settings.setSectionStarts(com.routineplanner.app.data.Boundaries.startsCsv())
    }
    fun setDayWindow(startMin: Int, endMin: Int) = viewModelScope.launch {
        com.routineplanner.app.data.Boundaries.setDayWindow(startMin, endMin)
        settings.setDayWindow(startMin, endMin)
    }

    // ── Quiet hours ──
    val quietEnabled: StateFlow<Boolean> =
        settings.quietEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val quietStart: StateFlow<Int> =
        settings.quietStart.stateIn(viewModelScope, SharingStarted.Eagerly, 1320)
    val quietEnd: StateFlow<Int> =
        settings.quietEnd.stateIn(viewModelScope, SharingStarted.Eagerly, 420)
    fun setQuietEnabled(v: Boolean) = viewModelScope.launch { settings.setQuietEnabled(v) }
    fun setQuietHours(startMin: Int, endMin: Int) = viewModelScope.launch { settings.setQuietHours(startMin, endMin) }

    val items: StateFlow<List<PlannerItem>> =
        repo.items().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val tags: StateFlow<List<TagEntity>> =
        repo.tags().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ── Habits ──
    val trackWorkouts: StateFlow<Boolean> =
        settings.trackWorkouts.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setTrackWorkouts(v: Boolean) = viewModelScope.launch { settings.setTrackWorkouts(v) }

    @Suppress("UNCHECKED_CAST")
    val habits: StateFlow<List<com.routineplanner.app.data.Habit>> =
        kotlinx.coroutines.flow.combine(
            repo.items(), repo.allCardio(), repo.allStrength(),
            repo.habitMarks(), settings.trackWorkouts, settings.habitPause
        ) { arr: Array<Any> ->
            val items = arr[0] as List<PlannerItem>
            val cardio = arr[1] as List<com.routineplanner.app.data.entity.CardioPlan>
            val strength = arr[2] as List<com.routineplanner.app.data.entity.StrengthPlan>
            val marks = arr[3] as List<com.routineplanner.app.data.entity.HabitMark>
            val track = arr[4] as Boolean
            val pause = (arr[5] as String).split(",")
            com.routineplanner.app.data.HabitsEngine.build(
                items, cardio, strength, marks, track, DateUtil.today(),
                { item, date -> repo.occursOn(item, date) },
                pauseStart = pause.getOrNull(0)?.let { DateUtil.parseOrNull(it) },
                pauseEnd = pause.getOrNull(1)?.let { DateUtil.parseOrNull(it) })
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Habit pause range as "startIso,endIso" or "" (holiday mode). */
    val habitPause: StateFlow<String> =
        settings.habitPause.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    fun setHabitPause(startIso: String?, endIso: String?) = viewModelScope.launch {
        settings.setHabitPause(
            if (startIso != null && endIso != null) "$startIso,$endIso" else "")
        scheduleHabitReminders()
    }

    /** Per-habit reminder times: habitKey → minute-of-day. */
    val habitReminders: StateFlow<Map<String, Int>> =
        repo.habitReminders()
            .map { list -> list.associate { it.habitKey to it.minuteOfDay } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    fun setHabitReminder(key: String, minuteOfDay: Int) = viewModelScope.launch {
        repo.setHabitReminder(key, minuteOfDay); scheduleHabitReminders()
    }
    fun clearHabitReminder(key: String) = viewModelScope.launch {
        // Cancel this key's alarm id space, then drop the row.
        val ctx = getApplication<android.app.Application>()
        for (d in 0..6) ExactAlarmScheduler.cancel(
            ctx, com.routineplanner.app.notification.AlarmIds.habit(key, d))
        repo.clearHabitReminder(key)
    }

    /**
     * (Re)schedules every habit reminder for the next 7 days: one exact alarm
     * per day the habit is actually scheduled, skipping any pause range.
     * Called on launch and whenever reminders/pause change.
     */
    fun scheduleHabitReminders() = viewModelScope.launch {
        val ctx = getApplication<android.app.Application>()
        val reminders = repo.habitRemindersOnce()
        if (reminders.isEmpty()) return@launch
        val today = DateUtil.today()
        val pauseParts = settings.habitPause.first().split(",")
        val ps = pauseParts.getOrNull(0)?.let { DateUtil.parseOrNull(it) }
        val pe = pauseParts.getOrNull(1)?.let { DateUtil.parseOrNull(it) }
        val items = repo.itemsOnce()
        val cardioDates = repo.allCardio().first().filter { it.enabled }.mapNotNull { p ->
            DateUtil.parseOrNull(p.weekStart)?.plusDays(p.dayIndex.toLong())
        }.map { DateUtil.format(it) }.toSet()
        val strengthDates = repo.allStrength().first().filter { it.enabled }.mapNotNull { p ->
            DateUtil.parseOrNull(p.weekStart)?.plusDays(p.dayIndex.toLong())
        }.map { DateUtil.format(it) }.toSet()
        reminders.forEach { r ->
            for (d in 0..6) ExactAlarmScheduler.cancel(
                ctx, com.routineplanner.app.notification.AlarmIds.habit(r.habitKey, d))
            val linkedItem = r.habitKey.substringAfter(":", "").toLongOrNull()
                ?.let { id -> items.firstOrNull { it.id == id } }
            val name = when (r.habitKey) {
                com.routineplanner.app.data.HabitsEngine.KEY_CARDIO -> "Cardio"
                com.routineplanner.app.data.HabitsEngine.KEY_STRENGTH -> "Strength"
                else -> linkedItem?.title?.ifBlank { "Habit" } ?: return@forEach
            }
            for (d in 0..6) {
                val date = today.plusDays(d.toLong())
                if (ps != null && pe != null && !date.isBefore(ps) && !date.isAfter(pe)) continue
                val scheduled = when (r.habitKey) {
                    com.routineplanner.app.data.HabitsEngine.KEY_CARDIO ->
                        cardioDates.contains(DateUtil.format(date))
                    com.routineplanner.app.data.HabitsEngine.KEY_STRENGTH ->
                        strengthDates.contains(DateUtil.format(date))
                    else -> linkedItem != null && repo.occursOn(linkedItem, date)
                }
                if (!scheduled) continue
                val trigger = date.atTime(r.minuteOfDay / 60, r.minuteOfDay % 60)
                    .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                ExactAlarmScheduler.schedule(ctx,
                    com.routineplanner.app.notification.AlarmIds.habit(r.habitKey, d), trigger,
                    "Habit: $name", "Time for $name — keep the chain going.",
                    completeItemId = linkedItem?.id)
            }
        }
    }

    /** Tick a habit done for today (or a given date). For daily/item habits this
     *  also marks the underlying item complete so the two stay in sync. */
    fun markHabitDone(habit: com.routineplanner.app.data.Habit, date: LocalDate = DateUtil.today()) =
        viewModelScope.launch {
            val iso = DateUtil.format(date)
            repo.setHabitMark(habit.key, iso, com.routineplanner.app.data.HabitsEngine.STATUS_DONE)
            // Sync the underlying item — including the generated workout blocks,
            // so the routine view shows the tick too.
            habitItemFor(habit, date)?.let { repo.setComplete(it.id, date, true) }
        }

    /** Mark a habit explicitly skipped (red) for the date. */
    fun markHabitSkipped(habit: com.routineplanner.app.data.Habit, date: LocalDate = DateUtil.today()) =
        viewModelScope.launch {
            repo.setHabitMark(habit.key, DateUtil.format(date),
                com.routineplanner.app.data.HabitsEngine.STATUS_SKIPPED)
            habitItemFor(habit, date)?.let { repo.setComplete(it.id, date, false) }
        }

    /** Clear today's mark (untick). */
    fun clearHabitMark(habit: com.routineplanner.app.data.Habit, date: LocalDate = DateUtil.today()) =
        viewModelScope.launch {
            repo.clearHabitMark(habit.key, DateUtil.format(date))
            habitItemFor(habit, date)?.let { repo.setComplete(it.id, date, false) }
        }

    /**
     * The planner item behind a habit, for the given date.
     *
     * Item-backed habits carry their id in the key ("item:42" / "daily:7"). The
     * WORKOUT habits don't — their keys are plain "cardio"/"strength" — so this
     * used to return null for them, and ticking a workout on the Habits page left
     * the routine view still showing it undone. The two screens disagreed.
     */
    private fun habitItemFor(
        habit: com.routineplanner.app.data.Habit,
        date: LocalDate = DateUtil.today()
    ): PlannerItem? {
        val key = habit.key
        if (key == com.routineplanner.app.data.HabitsEngine.KEY_CARDIO ||
            key == com.routineplanner.app.data.HabitsEngine.KEY_STRENGTH
        ) {
            val src = if (key == com.routineplanner.app.data.HabitsEngine.KEY_CARDIO)
                "CARDIO" else "STRENGTH"
            val iso = DateUtil.format(date)
            return items.value.firstOrNull { it.sourceType == src && it.date == iso }
        }
        val id = key.substringAfter(':', "").toLongOrNull() ?: return null
        return items.value.firstOrNull { it.id == id }
    }
    val cardio: StateFlow<List<CardioPlan>> =
        _weekStart.flatMapLatest { repo.cardio(DateUtil.format(it)) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val strength: StateFlow<List<StrengthPlan>> =
        _weekStart.flatMapLatest { repo.strength(DateUtil.format(it)) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val meals: StateFlow<List<MealPlan>> =
        _weekStart.flatMapLatest { repo.meals(DateUtil.format(it)) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val reminders: StateFlow<List<BigReminder>> =
        repo.reminders().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val presets: StateFlow<List<com.routineplanner.app.data.entity.WeekPreset>> =
        repo.presets().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ── Time format (24h vs am/pm) ──
    val use24Hour: StateFlow<Boolean> =
        settings.use24Hour.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setUse24Hour(v: Boolean) = viewModelScope.launch {
        com.routineplanner.app.util.TimeUtil.use24Hour = v
        settings.setUse24Hour(v)
    }

    // Last-used Routine view, persisted so the screen reopens where left off.
    val routineViewMode: StateFlow<String> =
        settings.routineViewMode.stateIn(viewModelScope, SharingStarted.Eagerly, "DAY")
    fun setRoutineViewMode(v: String) = viewModelScope.launch { settings.setRoutineViewMode(v) }

    // Set when the app is launched from the weekly-planning notification, so the
    // UI can jump straight into the planner.
    private val _openPlannerRequest = MutableStateFlow(false)
    val openPlannerRequest: StateFlow<Boolean> = _openPlannerRequest
    /** Opens the planner. When triggered from the weekly "ready to plan"
     *  notification, jump to NEXT week so you're planning the upcoming week,
     *  not the current/previous one. */
    fun requestOpenPlanner(jumpToNextWeek: Boolean = false) {
        if (jumpToNextWeek) setWeekStart(DateUtil.planWeekStart(DateUtil.today()).plusWeeks(1))
        _openPlannerRequest.value = true
    }
    fun consumeOpenPlanner() { _openPlannerRequest.value = false }

    // ── Notes ──
    val notes: StateFlow<List<com.routineplanner.app.data.entity.NoteEntity>> =
        repo.notes().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun saveNote(note: com.routineplanner.app.data.entity.NoteEntity) = viewModelScope.launch { repo.saveNote(note) }
    fun deleteNote(note: com.routineplanner.app.data.entity.NoteEntity) = viewModelScope.launch { repo.deleteNote(note) }
    fun setNotePinned(note: com.routineplanner.app.data.entity.NoteEntity, pinned: Boolean) =
        viewModelScope.launch { repo.setNotePinned(note, pinned) }
    fun setTabPinned(tab: com.routineplanner.app.data.entity.TodoTab, pinned: Boolean) =
        viewModelScope.launch { repo.setTabPinned(tab, pinned) }
    // ═══════════ Work time tracking (Track page) ═══════════
    val trackPrefs: StateFlow<com.routineplanner.app.data.TrackPrefs> =
        settings.trackPrefs.stateIn(viewModelScope, SharingStarted.Eagerly,
            com.routineplanner.app.data.TrackPrefs())
    val workSessions: StateFlow<List<com.routineplanner.app.data.entity.WorkSession>> =
        repo.workSessions().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val workBreaks: StateFlow<List<com.routineplanner.app.data.entity.WorkBreak>> =
        repo.workBreaks().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val trackTasks: StateFlow<List<com.routineplanner.app.data.entity.TrackTask>> =
        repo.trackTasks().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val taskEntries: StateFlow<List<com.routineplanner.app.data.entity.TaskEntry>> =
        repo.taskEntries().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val postureEvents: StateFlow<List<com.routineplanner.app.data.entity.PostureEvent>> =
        repo.postureEvents().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    /** Feature A: an open session left over from a PREVIOUS day. */
    val staleSession: StateFlow<com.routineplanner.app.data.entity.WorkSession?> =
        repo.workSessions().map { list ->
            list.firstOrNull { it.endMillis == null && it.date != DateUtil.format(DateUtil.today()) }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun trackCtx() = getApplication<android.app.Application>()

    // ── In-app nudge banner: mirrors the SAME pending store the tray uses, so
    // dismissing in either place clears both. Polled once a second only while a
    // session is open (cheap: a SharedPreferences read).
    private val _pendingNudges =
        MutableStateFlow<List<com.routineplanner.app.notification.PendingNudges.Nudge>>(emptyList())
    val pendingNudges: StateFlow<List<com.routineplanner.app.notification.PendingNudges.Nudge>> =
        _pendingNudges
    fun refreshPendingNudges() {
        _pendingNudges.value =
            com.routineplanner.app.notification.PendingNudges.all(trackCtx())
    }
    /** Tick one nudge from the in-app banner (also updates the merged tray card). */
    fun completeNudge(kind: String) = viewModelScope.launch {
        com.routineplanner.app.notification.PendingNudges.remove(trackCtx(), kind)
        // A posture tick IS the switch — keep standing stats honest.
        if (kind == com.routineplanner.app.notification.PendingNudges.STAND ||
            kind == com.routineplanner.app.notification.PendingNudges.SIT) {
            repo.openSession()?.let {
                repo.logPosture(it.id,
                    kind == com.routineplanner.app.notification.PendingNudges.STAND,
                    System.currentTimeMillis())
            }
        }
        com.routineplanner.app.notification.NudgeNotifier.refresh(trackCtx())
        refreshPendingNudges()
    }
    fun dismissAllNudges() = viewModelScope.launch {
        com.routineplanner.app.notification.PendingNudges.clear(trackCtx())
        com.routineplanner.app.notification.NudgeNotifier.refresh(trackCtx())
        refreshPendingNudges()
    }
    private fun habitLinkItemId(p: com.routineplanner.app.data.TrackPrefs): Long? =
        if (p.habitLink.startsWith("daily:") || p.habitLink.startsWith("item:"))
            p.habitLink.substringAfter(":").toLongOrNull() else null
    private fun standingNow(sessionId: Long): Boolean =
        postureEvents.value.lastOrNull { it.sessionId == sessionId }?.standing ?: false

    fun startWork() = viewModelScope.launch {
        val existing = repo.openSession()
        if (existing != null) {
            // Silently doing nothing left the user tapping a dead button. Say why —
            // and if it's a stale session from a previous day, the guard dialog is
            // what they need (it's already showing).
            _snackbarEvents.tryEmit(SnackEvent(
                if (existing.date == DateUtil.format(DateUtil.today()))
                    "You're already clocked in."
                else "Finish ${DateUtil.prettyDate(existing.date)} first — it's still running.",
                undoable = false))
            return@launch
        }
        val now = System.currentTimeMillis()
        repo.startWork(DateUtil.format(DateUtil.today()), now)
        val p = settings.trackPrefs.first()
        com.routineplanner.app.notification.TrackNudger.schedule(
            trackCtx(), p, now, standingNow = false, habitLinkItemId = habitLinkItemId(p))
        com.routineplanner.app.notification.Notifier.notifyTracking(trackCtx(), now, onBreak = false)
    }
    fun endWork() = viewModelScope.launch {
        val open = repo.openSession() ?: return@launch
        repo.endWork(open.id, System.currentTimeMillis())
        com.routineplanner.app.notification.TrackNudger.cancelAll(trackCtx())
        com.routineplanner.app.notification.Notifier.cancelTracking(trackCtx())
    }
    fun startWorkBreak(type: String) = viewModelScope.launch {
        val open = repo.openSession() ?: return@launch
        if (repo.openBreak() != null) return@launch
        repo.startBreak(open.id, type, System.currentTimeMillis())
        com.routineplanner.app.notification.TrackNudger.cancelAll(trackCtx())
        com.routineplanner.app.notification.Notifier.notifyTracking(
            trackCtx(), open.startMillis, onBreak = true)
    }
    fun endWorkBreak() = viewModelScope.launch {
        val open = repo.openBreak() ?: return@launch
        val session = repo.openSession()
        val now = System.currentTimeMillis()
        repo.endBreak(open, now)
        if (session != null) {
            val p = settings.trackPrefs.first()
            com.routineplanner.app.notification.TrackNudger.schedule(
                trackCtx(), p, now, standingNow(session.id), habitLinkItemId(p))
            com.routineplanner.app.notification.Notifier.notifyTracking(
                trackCtx(), session.startMillis, onBreak = false)
        }
    }
    fun switchPosture() = viewModelScope.launch {
        val session = repo.openSession() ?: return@launch
        val now = System.currentTimeMillis()
        val newStanding = !standingNow(session.id)
        repo.logPosture(session.id, newStanding, now)
        // Restart the nudge series so the posture cycle begins from the switch.
        if (repo.openBreak() == null) {
            val p = settings.trackPrefs.first()
            com.routineplanner.app.notification.TrackNudger.schedule(
                trackCtx(), p, now, newStanding, habitLinkItemId(p))
        }
    }
    fun addTrackTask(name: String) = viewModelScope.launch { repo.addTrackTask(name) }
    fun archiveTrackTask(t: com.routineplanner.app.data.entity.TrackTask) =
        viewModelScope.launch { repo.archiveTrackTask(t) }
    fun renameTrackTask(t: com.routineplanner.app.data.entity.TrackTask, name: String) =
        viewModelScope.launch { repo.renameTrackTask(t, name) }
    fun deleteTrackTask(t: com.routineplanner.app.data.entity.TrackTask) =
        viewModelScope.launch {
            val stints = taskEntries.value.filter { it.taskId == t.id }
            lastUndo = {
                repo.restoreTrackTask(t)
                stints.forEach { repo.restoreTaskEntry(it) }
            }
            repo.deleteTrackTask(t)
            _snackbarEvents.tryEmit(SnackEvent("Deleted \"${t.name}\""))
        }
    fun resetTrackDay(dateIso: String) = viewModelScope.launch {
        val wasOpen = repo.openSession()?.date == dateIso
        // Snapshot everything the reset destroys so it can be put back.
        val sessions = workSessions.value.filter { it.date == dateIso }
        val ids = sessions.map { it.id }.toSet()
        val breaks = workBreaks.value.filter { it.sessionId in ids }
        val posture = postureEvents.value.filter { it.sessionId in ids }
        val entries = taskEntries.value.filter { e ->
            sessions.any { com.routineplanner.app.data.TrackStats.entryBelongsTo(
                e, it, System.currentTimeMillis()) } }
        lastUndo = {
            sessions.forEach { repo.restoreWorkSession(it) }
            breaks.forEach { repo.restoreWorkBreak(it) }
            posture.forEach { repo.restorePostureEvent(it) }
            entries.forEach { repo.restoreTaskEntry(it) }
        }
        repo.resetDay(dateIso)
        if (wasOpen) {
            com.routineplanner.app.notification.TrackNudger.cancelAll(trackCtx())
            com.routineplanner.app.notification.Notifier.cancelTracking(trackCtx())
        }
        _snackbarEvents.tryEmit(SnackEvent("Day reset"))
    }
    fun startTrackTask(taskId: Long) = viewModelScope.launch {
        repo.startTaskEntry(taskId, repo.openSession()?.id, System.currentTimeMillis())
    }
    fun stopTrackTask() = viewModelScope.launch { repo.stopTaskEntry(System.currentTimeMillis()) }
    fun setTrackPrefs(p: com.routineplanner.app.data.TrackPrefs) = viewModelScope.launch {
        settings.setTrackPrefs(p)
        // Live reschedule if currently clocked in and not on a break.
        val session = repo.openSession()
        if (session != null && repo.openBreak() == null) {
            com.routineplanner.app.notification.TrackNudger.schedule(
                trackCtx(), p, System.currentTimeMillis(),
                standingNow(session.id), habitLinkItemId(p))
        }
    }
    /** Feature A: close (or discard) a session forgotten open on a previous day. */
    fun resolveStaleSession(endMillis: Long?, discard: Boolean) = viewModelScope.launch {
        val stale = staleSession.value ?: return@launch
        if (discard) repo.deleteWorkSession(stale)
        else repo.endWork(stale.id, endMillis ?: (stale.startMillis + 8 * 3600_000L))
        com.routineplanner.app.notification.TrackNudger.cancelAll(trackCtx())
        com.routineplanner.app.notification.Notifier.cancelTracking(trackCtx())
    }
    // Feature B: log editing.
    fun updateWorkSession(sess: com.routineplanner.app.data.entity.WorkSession) =
        viewModelScope.launch { repo.updateWorkSession(sess) }
    fun deleteWorkSession(sess: com.routineplanner.app.data.entity.WorkSession) =
        viewModelScope.launch { repo.deleteWorkSession(sess) }
    fun updateWorkBreak(b: com.routineplanner.app.data.entity.WorkBreak) =
        viewModelScope.launch { repo.updateWorkBreak(b) }
    fun deleteWorkBreak(b: com.routineplanner.app.data.entity.WorkBreak) =
        viewModelScope.launch { repo.deleteWorkBreak(b) }

    /** Unified Tasks-grid card order (list of card keys; empty = default order). */
    val gridOrder: StateFlow<List<String>> =
        settings.gridOrder.map { csv -> csv.split(",").filter { it.isNotBlank() } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun setGridOrder(keys: List<String>) = viewModelScope.launch {
        settings.setGridOrder(keys.joinToString(","))
    }

    /** Pinned state of the built-in lists ("default", "dailies") as a CSV set. */
    val pinnedBuiltins: StateFlow<String> =
        settings.pinnedBuiltins.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    fun toggleBuiltinPinned(key: String) = viewModelScope.launch {
        val set = pinnedBuiltins.value.split(",").filter { it.isNotBlank() }.toMutableSet()
        if (!set.add(key)) set.remove(key)
        settings.setPinnedBuiltins(set.joinToString(","))
    }
    fun restoreNote(note: com.routineplanner.app.data.entity.NoteEntity) = viewModelScope.launch { repo.restoreNote(note) }
    fun emptyNoteTrash() = viewModelScope.launch {
        val purged = notes.value.filter { it.deletedAt != null }
        lastUndo = { purged.forEach { repo.saveNote(it) } }
        repo.emptyNoteTrash()
        _snackbarEvents.tryEmit(SnackEvent("Trash emptied (${purged.size} notes)"))
    }

    // ── Week start (Mon/Sun) ──
    val weekStartsMonday: StateFlow<Boolean> =
        settings.weekStartsMonday.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setWeekStartsMonday(v: Boolean) = viewModelScope.launch {
        com.routineplanner.app.util.DateUtil.weekStartsMonday = v
        settings.setWeekStartsMonday(v)
        // Re-align the planner week to the new week-start.
        setWeekStart(DateUtil.planWeekStart(_selectedDate.value))
    }

    // ── Hemisphere (seasonal coloring) ──
    val southernHemisphere: StateFlow<Boolean> =
        settings.southernHemisphere.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setSouthernHemisphere(v: Boolean) = viewModelScope.launch {
        com.routineplanner.app.util.Seasons.southern = v
        settings.setSouthernHemisphere(v)
    }


    // ── Google Calendar sync (read-only) ──
    val syncMode: StateFlow<com.routineplanner.app.sync.SyncMode> =
        settings.syncMode.stateIn(viewModelScope, SharingStarted.Eagerly, com.routineplanner.app.sync.SyncMode.OFF)
    fun setSyncMode(mode: com.routineplanner.app.sync.SyncMode) =
        viewModelScope.launch { settings.setSyncMode(mode); refreshExternalEvents() }

    private val _externalEvents = MutableStateFlow<List<com.routineplanner.app.sync.ExternalEvent>>(emptyList())
    val externalEvents: StateFlow<List<com.routineplanner.app.sync.ExternalEvent>> = _externalEvents

    // User color overrides per calendar name, and the resolver used everywhere a
    // Google event is drawn. Resolution order: user override → calendar's own
    // Google color → fallback blue.
    val calendarColors: StateFlow<Map<String, Long>> =
        settings.calendarColors.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    fun setCalendarColor(name: String, argb: Long) = viewModelScope.launch {
        settings.setCalendarColor(name, argb)
    }
    private val defaultGcalColor = 0xFF4285F4L
    fun externalColorFor(ev: com.routineplanner.app.sync.ExternalEvent): Color {
        calendarColors.value[ev.source]?.let { return Color(it) }
        ev.sourceColorArgb?.let { return Color(it) }
        return Color(defaultGcalColor)
    }
    /** Distinct calendars currently present (name → its Google color or null),
     *  for building the settings color list. */
    fun knownCalendars(): List<Pair<String, Long?>> =
        _externalEvents.value.map { it.source to it.sourceColorArgb }.distinctBy { it.first }
            .sortedBy { it.first }

    private val _syncStatus = MutableStateFlow<String?>(null)
    val syncStatus: StateFlow<String?> = _syncStatus      // human-readable last sync outcome
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing

    // Calendar picker: available calendars + which are included.
    private val _calendars = MutableStateFlow<List<com.routineplanner.app.sync.CalendarInfo>>(emptyList())
    val calendars: StateFlow<List<com.routineplanner.app.sync.CalendarInfo>> = _calendars
    val includedCalendars: StateFlow<Set<String>?> =
        settings.includedCalendars.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun loadCalendars() = viewModelScope.launch {
        val ctx = getApplication<android.app.Application>()
        if (com.routineplanner.app.sync.GoogleCalendarSync.isConnected(ctx)) {
            _calendars.value = com.routineplanner.app.sync.GoogleCalendarSync.listCalendars(ctx)
        }
    }

    fun toggleCalendarIncluded(id: String) = viewModelScope.launch {
        val current = settings.includedCalendars.first()
        val all = _calendars.value.map { it.id }.toSet()
        // Treat null (include-all) as the full set when the user starts toggling.
        val base = current ?: all
        val next = if (id in base) base - id else base + id
        settings.setIncludedCalendars(next)
        refreshExternalEvents()
    }

    /** Schedule exact lead-time alarms for upcoming timed Google events (next 7
     *  days, to bound the alarm count). All-day events are left to the daily
     *  worker. Uses a stable request id per event so re-syncs replace, not stack. */
    /** Schedule exact-time notifications for timed routine items over the next 7
     *  days, at each item's reminder offset(s) before its start time. This is what
     *  makes "remind me 1 hour before my 9am routine" actually fire. */
    private fun scheduleItemReminders(ctx: android.content.Context, items: List<PlannerItem>) {
        val now = java.time.LocalDateTime.now()
        val zone = java.time.ZoneId.systemDefault()
        val today = DateUtil.today()
        items.forEach { item ->
            val startMin = item.startMinute ?: return@forEach          // only timed items
            if (item.reminderOffsets.isBlank()) return@forEach
            // Cap at the 4 slots itemAlarmId reserves per day. A row with more
            // (legacy/hand-edited CSV) would coerce two offsets to the same slot,
            // and one alarm would silently cancel the other.
            val offsets = com.routineplanner.app.data.ReminderOffset
                .parseList(item.reminderOffsets).take(4)
            if (offsets.isEmpty()) return@forEach
            // Clear any previously-scheduled alarms for this item across the whole
            // 7-day × offset id space first, so completed/stale occurrences don't
            // keep firing. We then re-add only the valid future ones below.
            for (d in 0..6) for (i in offsets.indices) {
                com.routineplanner.app.notification.ExactAlarmScheduler.cancel(
                    ctx, com.routineplanner.app.notification.AlarmIds.item(item.id, d, i))
            }
            // Check each of the next 7 days for an occurrence of this item. Use
            // 0..6 (exactly 7 days); 0..7 was 8 days, which scheduled a weekly item
            // TWICE (today and today+7) and produced a burst of duplicate alarms.
            for (d in 0..6) {
                val date = today.plusDays(d.toLong())
                val occurs = occursOn(item, date)
                if (!occurs) continue
                // Skip if completed for that date.
                val doneCsv = item.completedDates.split(",")
                if (item.completed || doneCsv.contains(DateUtil.format(date))) continue
                val start = date.atTime(startMin / 60, startMin % 60)
                offsets.forEachIndexed { i, off ->
                    val fireAt = start.minusMinutes(off.totalMinutes().toLong())
                    if (fireAt.isBefore(now)) return@forEachIndexed
                    val triggerMillis = fireAt.atZone(zone).toInstant().toEpochMilli()
                    // Stable per-item/day/offset request id (collision-free).
                    val reqId = com.routineplanner.app.notification.AlarmIds.item(item.id, d, i)
                    val mins = off.totalMinutes()
                    val leadStr = when {
                        mins <= 0 -> "now"
                        mins % 1440 == 0 -> "in ${mins / 1440} day(s)"
                        mins % 60 == 0 -> "in ${mins / 60} hour(s)"
                        else -> "in $mins min"
                    }
                    com.routineplanner.app.notification.ExactAlarmScheduler.schedule(
                        ctx, reqId, triggerMillis, item.title,
                        "Starts $leadStr",
                        channel = com.routineplanner.app.notification.Notifier.CHANNEL_REMINDERS,
                        completeItemId = item.id,
                        linkType = item.linkType, linkUri = item.linkUri,
                        linkLabel = item.linkLabel)
                }
            }
        }
    }

    /**
     * Alarm id for a Google Calendar event.
     *
     * The old form masked the hash into 0x7FFF — 32,768 slots — so a few hundred
     * events would collide (birthday paradox) and silently cancel each other's
     * reminders. A ~4M slot space makes that vanishingly unlikely.
     *
     * Range 5_000_000..9_194_303: clear of items (1M–4.6M), habits (700k),
     * nudges (810k) and the notification id spaces.
     */
    private fun gcalAlarmId(eventId: String): Int =
        com.routineplanner.app.notification.AlarmIds.gcal(eventId)

    /**
     * Ids we've scheduled, persisted across process death — otherwise a restart
     * forgot them and alarms for deleted events could never be cleaned up.
     */
    private val gcalPrefs by lazy {
        getApplication<android.app.Application>()
            .getSharedPreferences("gcal_alarms", android.content.Context.MODE_PRIVATE)
    }
    private var gcalScheduledIds: Set<Int>
        get() = gcalPrefs.getStringSet("ids", emptySet())
            ?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet()
        set(v) { gcalPrefs.edit().putStringSet("ids", v.map { it.toString() }.toSet()).apply() }

    private fun scheduleGcalAlarms(
        ctx: android.content.Context,
        events: List<com.routineplanner.app.sync.ExternalEvent>,
        leadMinutes: Int
    ) {
        val now = java.time.LocalDateTime.now()
        val scheduledNow = HashSet<Int>()
        val horizon = now.plusDays(7)
        val zone = java.time.ZoneId.systemDefault()
        events.forEach { ev ->
            val startMin = ev.startMinute ?: return@forEach   // skip all-day
            val start = ev.date.atTime(startMin / 60, startMin % 60)
            if (start.isBefore(now) || start.isAfter(horizon)) return@forEach
            val fireAt = start.minusMinutes(leadMinutes.toLong())
            if (fireAt.isBefore(now)) return@forEach
            val triggerMillis = fireAt.atZone(zone).toInstant().toEpochMilli()
            val reqId = gcalAlarmId(ev.id)
            val leadStr = when {
                leadMinutes <= 0 -> "now"
                leadMinutes % 1440 == 0 -> "in ${leadMinutes / 1440} day(s)"
                leadMinutes % 60 == 0 -> "in ${leadMinutes / 60} hour(s)"
                else -> "in $leadMinutes min"
            }
            com.routineplanner.app.notification.ExactAlarmScheduler.schedule(
                ctx, reqId, triggerMillis,
                ev.title, "Starts $leadStr · ${ev.source}")
            scheduledNow.add(reqId)
        }
        // Cancel alarms for events that have since been DELETED or MOVED in the
        // calendar. Without this you kept getting reminded about meetings that
        // were cancelled last week — the alarm simply outlived its event.
        (gcalScheduledIds - scheduledNow).forEach { stale ->
            com.routineplanner.app.notification.ExactAlarmScheduler.cancel(ctx, stale)
        }
        gcalScheduledIds = scheduledNow
    }

    /** Pull events for a window around today; reports outcome via [syncStatus]. */
    fun refreshExternalEvents(quiet: Boolean = false) = viewModelScope.launch {
        val mode = settings.syncMode.first()
        if (mode == com.routineplanner.app.sync.SyncMode.OFF) {
            _externalEvents.value = emptyList(); _syncStatus.value = null; return@launch
        }
        val ctx = getApplication<android.app.Application>()
        if (!quiet) _isRefreshing.value = true
        try {
            val today = DateUtil.today()
            val include = settings.includedCalendars.first()
            // Sync window: 2 weeks behind and 12 months ahead.
            when (val r = com.routineplanner.app.sync.GoogleCalendarSync.fetchEventsResult(
                ctx, today.minusWeeks(2), today.plusMonths(12), include)) {
                is com.routineplanner.app.sync.SyncResult.Success -> {
                    _externalEvents.value = r.events
                    // Persist so the background notification worker can read them,
                    // and schedule exact lead-time alarms for upcoming timed events.
                    viewModelScope.launch {
                        repo.persistExternalEvents(r.events.map { ev ->
                            com.routineplanner.app.data.entity.ExternalEventEntity(
                                id = ev.id, title = ev.title,
                                date = DateUtil.format(ev.date),
                                startMinute = ev.startMinute, source = ev.source)
                        })
                        if (settings.gcalNotifications.first()) {
                            scheduleGcalAlarms(ctx, r.events, settings.gcalLeadMinutes.first())
                        }
                    }
                    _syncStatus.value = if (r.events.isEmpty()) "No events in range"
                    else {
                        val dates = r.events.map { it.date }.distinct().sorted()
                        val shown = dates.take(4).joinToString(", ") {
                            it.format(java.time.format.DateTimeFormatter.ofPattern("d MMM")) }
                        val more = if (dates.size > 4) " +${dates.size - 4} more" else ""
                        "Synced ${r.events.size} events on: $shown$more"
                    }
                }
                is com.routineplanner.app.sync.SyncResult.NotConnected -> {
                    _externalEvents.value = emptyList(); _syncStatus.value = "Not signed in"
                }
                is com.routineplanner.app.sync.SyncResult.NoScope -> {
                    _externalEvents.value = emptyList()
                    _syncStatus.value = "Calendar permission not granted — reconnect and allow calendar access"
                }
                is com.routineplanner.app.sync.SyncResult.Error -> {
                    _externalEvents.value = emptyList(); _syncStatus.value = "Error: ${r.message}"
                }
            }
        } finally {
            _isRefreshing.value = false
        }
    }

    fun externalEventsOn(date: LocalDate): List<com.routineplanner.app.sync.ExternalEvent> =
        _externalEvents.value.filter { it.date == date }

    fun syncConnectedEmail(): String? =
        com.routineplanner.app.sync.GoogleCalendarSync.signedInEmail(getApplication())

    // ── Tag resolution helpers ──
    fun tagColor(tagId: Long?): Color =
        tags.value.firstOrNull { it.id == tagId }?.let { Color(it.colorArgb) } ?: NoTagColor
    fun tagLabel(tagId: Long?): String? =
        tags.value.firstOrNull { it.id == tagId }?.label
    /** A tag's sort order (aisle order for grocery tags); large if untagged. */
    fun tagSortOrder(tagId: Long?): Int =
        tags.value.firstOrNull { it.id == tagId }?.sortOrder ?: Int.MAX_VALUE

    fun occursOn(item: PlannerItem, date: LocalDate) = repo.occursOn(item, date)
    fun isComplete(item: PlannerItem, date: LocalDate) = repo.isComplete(item, date)

    /** Timed items occurring on [date]: routines PLUS any to-do/reminder that
     *  was given a time (e.g. via the task planner) — they stay in their list
     *  and appear on the timeline. */
    fun routineFor(date: LocalDate): List<PlannerItem> =
        items.value.filter { it.startMinute != null && it.sectionOverride != "DAILY" &&
                repo.occursOn(it, date) &&
                // Recurrence-aware completion: ticking a task in the to-do list
                // (which writes `completed` OR a date into completedDates) must
                // also drop it off the routine timeline, and vice versa. The old
                // `!it.completed` check missed recurring items entirely.
                !(it.type != "ROUTINE" && isCompleteNow(it, date)) }
            .sortedWith(compareBy({ it.startMinute }, { it.sortOrder }))

    /** Top-of-day items: REMINDERs and TODOs occurring on [date]. Recurring
     *  items surface on every matching date (multi-instance); one-off items
     *  appear on their single date. */
    fun topOfDayFor(date: LocalDate): List<PlannerItem> {
        val iso = DateUtil.format(date)
        fun appears(it: PlannerItem): Boolean {
            val preset = com.routineplanner.app.data.RecurrencePreset.fromName(it.recurrence)
            return if (preset == com.routineplanner.app.data.RecurrencePreset.NONE) it.date == iso
            else repo.occursOn(it, date)
        }
        // Timed to-dos/reminders live on the TIMELINE, not the top band.
        val todos = items.value.filter { it.type == "TODO" && it.startMinute == null &&
            it.sectionOverride != "DAILY" && appears(it) }
        val reminders = items.value.filter { it.type == "REMINDER" && it.startMinute == null && appears(it) }
        // Routine items with a date but no time also show in Tasks.
        val untimedRoutines = items.value.filter {
            it.type == "ROUTINE" && it.startMinute == null && appears(it)
        }
        return (reminders + todos + untimedRoutines)
    }

    fun bigRemindersOn(date: LocalDate): List<BigReminder> {
        val iso = DateUtil.format(date)
        return reminders.value.filter { it.dueDate == iso }
    }

    // To-Do page: REMINDER + TODO items
    fun todoItems(): List<PlannerItem> =
        items.value.filter { it.type == "TODO" || it.type == "REMINDER" }
            // MANUAL order is purely sortOrder (id tiebreak for legacy dupes).
            // It previously grouped dated items first, which silently re-sorted
            // the list right after a drag-and-drop persisted (the post-release
            // "rearranging"). Date ordering lives in the DATE sort mode instead.
            .sortedWith(compareBy({ it.sortOrder }, { it.id }))

    // ── Dailies ──
    // A "daily" is a TODO that repeats every day or weekdays-only, tagged with
    // sectionOverride = "DAILY" so it can be filtered into its own section in
    // both the To-Do list and the day routine view.
    fun dailies(): List<PlannerItem> =
        items.value.filter { it.type == "TODO" && it.sectionOverride == "DAILY" }
            .sortedBy { it.sortOrder }

    fun createDaily(title: String, weekdaysOnly: Boolean) = viewModelScope.launch {
        val item = PlannerItem(
            title = title.trim(),
            type = "TODO",
            sectionOverride = "DAILY",
            anchorDate = DateUtil.format(DateUtil.today()),
            recurrence = if (weekdaysOnly)
                com.routineplanner.app.data.RecurrencePreset.WEEKLY_DAYS.name
            else com.routineplanner.app.data.RecurrencePreset.DAILY.name,
            weekdayMask = if (weekdaysOnly) com.routineplanner.app.data.Weekdays.WEEKDAYS_ONLY else 0
        )
        repo.saveItem(item)
    }
    /** Create an empty daily (for inline Keep-style entry); the title is filled
     *  in afterwards by the inline editor. Mirrors createDaily's item shape. */
    fun createBlankDaily() = viewModelScope.launch {
        _lastCreatedItemId.value = repo.saveItem(PlannerItem(
            title = "",
            type = "TODO",
            sectionOverride = "DAILY",
            anchorDate = DateUtil.format(DateUtil.today()),
            recurrence = com.routineplanner.app.data.RecurrencePreset.DAILY.name,
            weekdayMask = 0
        ))
    }
    /** Whether a daily applies on the given date (every day, or weekdays). */
    fun dailyOccursOn(item: PlannerItem, date: LocalDate): Boolean = repo.occursOn(item, date)

    // ── Mutations ──
    fun saveItem(item: PlannerItem) = viewModelScope.launch {
        val newId = repo.saveItem(item); ReminderScheduler.scheduleChecks(getApplication())
        // Dated to-dos/reminders with lead-time offsets get an exact alarm.
        if (item.type != "ROUTINE" && item.date != null && item.reminderOffsets.isNotBlank()) {
            scheduleTodoReminder(item.copy(id = if (item.id == 0L) newId else item.id))
        }
    }
    // ── Undo support ──
    // The UI collects [snackbarEvents] (message + whether an Undo action applies)
    // and calls [undoLast] when the user taps Undo.
    data class SnackEvent(val message: String, val undoable: Boolean = true)
    private val _snackbarEvents = kotlinx.coroutines.flow.MutableSharedFlow<SnackEvent>(extraBufferCapacity = 4)
    val snackbarEvents = _snackbarEvents
    // The most recent undoable action, as a lambda to reverse it.
    private var lastUndo: (suspend () -> Unit)? = null

    fun deleteItem(item: PlannerItem) = viewModelScope.launch {
        repo.deleteItem(item)
        lastUndo = { repo.saveItem(item) }
        val msg = if (item.title.isBlank()) "Deleted task" else "Deleted \"${item.title}\""
        _snackbarEvents.tryEmit(SnackEvent(msg))
    }

    /**
     * Swipe-to-delete. For a RECURRING item this removes ONLY the swiped
     * occurrence — the gesture visually removes one row, so destroying the entire
     * series (every past record and future occurrence) was a brutal surprise.
     * One-off items are deleted outright, as before.
     */
    fun deleteSwiped(item: PlannerItem, date: LocalDate) = viewModelScope.launch {
        val recurring = com.routineplanner.app.data.RecurrencePreset
            .fromName(item.recurrence) != com.routineplanner.app.data.RecurrencePreset.NONE
        if (!recurring) {
            repo.deleteItem(item)
            lastUndo = { repo.saveItem(item) }
            val msg = if (item.title.isBlank()) "Deleted task" else "Deleted \"${item.title}\""
            _snackbarEvents.tryEmit(SnackEvent(msg))
        } else {
            val before = item.excludedDates
            repo.deleteInstance(item, date)
            lastUndo = {
                repo.itemsOnce().firstOrNull { it.id == item.id }
                    ?.let { repo.updateItem(it.copy(excludedDates = before)) }
            }
            _snackbarEvents.tryEmit(SnackEvent("Skipped this occurrence"))
        }
    }
    /** Delete without surfacing an Undo snackbar — used for discarding empty
     *  placeholder rows, where a "Deleted \"\"" toast would be noise (and could
     *  appear on other pages since the snackbar host is global). */
    fun deleteItemSilently(item: PlannerItem) = viewModelScope.launch {
        repo.deleteItem(item)
    }
    fun undoLast() = viewModelScope.launch { lastUndo?.invoke(); lastUndo = null }
    // Kept for any existing callers.
    fun undoLastDelete() = undoLast()

    fun deleteInstance(item: PlannerItem, date: LocalDate) =
        viewModelScope.launch { repo.deleteInstance(item, date) }
    fun toggleComplete(item: PlannerItem, date: LocalDate) =
        viewModelScope.launch { repo.toggleComplete(item, date) }
    /** Toggle a to-do's done state and offer an Undo snackbar (used in the
     *  to-do list so completing an item is reversible). */
    fun toggleCompleteWithUndo(item: PlannerItem, date: LocalDate) = viewModelScope.launch {
        val wasComplete = isCompleteNow(item, date)
        repo.toggleCompleteById(item.id, date)
        // Keep workout habits in sync: ticking a CARDIO/STRENGTH routine block
        // writes (or clears) the matching habit mark so the Habits page updates.
        habitKeyForSource(item)?.let { key ->
            val iso = DateUtil.format(date)
            if (wasComplete) repo.clearHabitMark(key, iso)
            else repo.setHabitMark(key, iso, com.routineplanner.app.data.HabitsEngine.STATUS_DONE)
        }
        // Undo re-toggles by id (reads the current row), correct for one-off and
        // recurring/daily items alike.
        lastUndo = {
            repo.toggleCompleteById(item.id, date)
            habitKeyForSource(item)?.let { key ->
                val iso = DateUtil.format(date)
                if (wasComplete) repo.setHabitMark(key, iso, com.routineplanner.app.data.HabitsEngine.STATUS_DONE)
                else repo.clearHabitMark(key, iso)
            }
        }
        _snackbarEvents.tryEmit(SnackEvent(
            if (wasComplete) "Marked not done" else "Completed \"${item.title}\""))
    }
    /** Maps a planner-sourced item to its workout habit key, or null. */
    private fun habitKeyForSource(item: PlannerItem): String? = when (item.sourceType) {
        "CARDIO" -> com.routineplanner.app.data.HabitsEngine.KEY_CARDIO
        "STRENGTH" -> com.routineplanner.app.data.HabitsEngine.KEY_STRENGTH
        // A rescheduled occurrence (see moveOccurrence): ticking it must credit
        // the ORIGINAL tracked item, not nothing.
        "MOVED" -> item.sourceId?.let {
            com.routineplanner.app.data.HabitsEngine.itemKey(it) }
        else -> null
    }
    private fun isCompleteNow(item: PlannerItem, date: LocalDate): Boolean {
        val preset = com.routineplanner.app.data.RecurrencePreset.fromName(item.recurrence)
        return if (preset == com.routineplanner.app.data.RecurrencePreset.NONE) item.completed
        else item.completedDates.split(",").contains(DateUtil.format(date))
    }
    /**
     * Move an item on the timeline. For a RECURRING item this moves ONLY the
     * dragged occurrence (it used to move the entire series, silently).
     */
    fun moveItem(item: PlannerItem, newStartMinute: Int,
                 date: LocalDate = selectedDate.value) =
        viewModelScope.launch {
            val split = repo.moveOccurrence(item, date, newStartMinute)
            if (split) {
                _snackbarEvents.tryEmit(SnackEvent(
                    "Moved just this occurrence", undoable = false))
            }
        }
    fun reorderTodos(ids: List<Long>) = viewModelScope.launch { repo.reorderTodos(ids) }
    fun clearCompletedTodos() = viewModelScope.launch { repo.clearCompletedTodos() }

    // ── To-Do tabs ──
    val todoTabs: StateFlow<List<com.routineplanner.app.data.entity.TodoTab>> =
        repo.todoTabs().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun addTodoTab(name: String, colorArgb: Long, autoCategorize: String = "GENERIC") = viewModelScope.launch {
        repo.saveTodoTab(com.routineplanner.app.data.entity.TodoTab(
            name = name.trim().ifBlank { "New tab" }, colorArgb = colorArgb,
            sortOrder = todoTabs.value.size, autoCategorize = autoCategorize))
    }
    /** To-Do planner: give a task a date (stays a to-do). */
    fun assignTaskToDay(item: PlannerItem, date: java.time.LocalDate) = viewModelScope.launch {
        repo.updateItemDate(item.id, DateUtil.format(date))
        _snackbarEvents.tryEmit(SnackEvent(
            "\"${item.title}\" → ${DateUtil.prettyDate(DateUtil.format(date))}", undoable = false))
    }
    /** To-Do planner: drop on a time slot — becomes a one-off routine there. */
    fun assignTaskToSlot(item: PlannerItem, date: java.time.LocalDate, startMinute: Int) =
        viewModelScope.launch {
            repo.assignToSlot(item.id, DateUtil.format(date), startMinute)
            val h = startMinute / 60; val m = startMinute % 60
            _snackbarEvents.tryEmit(SnackEvent(
                "\"${item.title}\" → ${DateUtil.prettyDate(DateUtil.format(date))} at " +
                    String.format("%d:%02d", h, m), undoable = false))
        }

    /** Push a dated task to tomorrow (manual defer). */
    fun deferToTomorrow(item: PlannerItem) = viewModelScope.launch {
        val base = DateUtil.parseOrNull(item.date) ?: DateUtil.today()
        val next = maxOf(base, DateUtil.today()).plusDays(1)
        repo.deferWithCount(item.id, DateUtil.format(next))
        _snackbarEvents.tryEmit(SnackEvent("Deferred to ${DateUtil.prettyDate(DateUtil.format(next))}", undoable = false))
    }
    fun mergeTodoTabs(fromId: Long, intoId: Long?) = viewModelScope.launch { repo.mergeTodoTabs(fromId, intoId) }
    /**
     * The id of the row most recently created for inline editing.
     *
     * The UI used to infer this as "the highest id in the current tab", which is
     * wrong whenever the tab contains a higher-id item (after merging another list
     * in, for instance) — focus then landed on the wrong row. The insert already
     * knows the id; publish it rather than guessing.
     */
    private val _lastCreatedItemId = MutableStateFlow<Long?>(null)
    val lastCreatedItemId: StateFlow<Long?> = _lastCreatedItemId
    fun consumeLastCreatedItemId() { _lastCreatedItemId.value = null }

    /** Create a task and remember its id, so the UI can focus exactly that row. */
    fun createAndFocus(item: PlannerItem) = viewModelScope.launch {
        _lastCreatedItemId.value = repo.saveItem(item)
    }

    fun insertBlankNear(anchor: PlannerItem, before: Boolean, tabId: Long?, tagId: Long?) =
        viewModelScope.launch {
            _lastCreatedItemId.value = repo.insertBlankNear(anchor, before, tabId, tagId)
        }

    /** Debounced inline-typing autosave (title only, no re-categorise). */
    fun autosaveTitle(id: Long, title: String) = viewModelScope.launch { repo.saveTitleOnly(id, title) }

    /** Pull-to-refresh: re-run the tab's categoriser over all its items. */
    fun reapplyAutoTags(tabId: Long?) = viewModelScope.launch {
        val n = repo.reapplyAutoTags(tabId)
        // Tell the user what happened — a gesture that appears to do nothing is
        // indistinguishable from a broken one.
        _snackbarEvents.tryEmit(SnackEvent(
            when (n) {
                0 -> "Nothing to categorise — tagged items are left alone"
                1 -> "Categorised 1 item"
                else -> "Categorised $n items"
            }, undoable = false))
    }
    fun updateTodoTab(tab: com.routineplanner.app.data.entity.TodoTab) =
        viewModelScope.launch { repo.saveTodoTab(tab) }
    fun deleteTodoTab(tab: com.routineplanner.app.data.entity.TodoTab) =
        viewModelScope.launch { repo.deleteTodoTab(tab) }
    /** Items for a given tab (null = default "To-Do" tab). */
    fun todoItemsForTab(tabId: Long?): List<PlannerItem> =
        if (tabId == DAILIES_TAB) dailies()
        else todoItems().filter { it.todoTabId == tabId && it.sectionOverride != "DAILY" }

    companion object {
        // Sentinel tab id for the permanent "Dailies" tab (repeating tasks).
        const val DAILIES_TAB = -100L
    }

    // ── To-Do groups ──
    val todoGroups: StateFlow<List<com.routineplanner.app.data.entity.TodoGroup>> =
        repo.todoGroups().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun createGroup(name: String, tabId: Long?, itemIds: List<Long>) = viewModelScope.launch {
        val id = repo.saveTodoGroup(com.routineplanner.app.data.entity.TodoGroup(
            name = name.trim().ifBlank { "Group" }, tabId = tabId, sortOrder = todoGroups.value.size))
        repo.assignToGroup(itemIds, id)
    }
    fun renameGroup(group: com.routineplanner.app.data.entity.TodoGroup, name: String) =
        viewModelScope.launch { repo.saveTodoGroup(group.copy(name = name.trim())) }
    fun toggleGroupCollapsed(group: com.routineplanner.app.data.entity.TodoGroup) =
        viewModelScope.launch { repo.saveTodoGroup(group.copy(collapsed = !group.collapsed)) }
    fun deleteGroup(group: com.routineplanner.app.data.entity.TodoGroup) =
        viewModelScope.launch { repo.deleteTodoGroup(group) }
    fun deleteGroupWithItems(group: com.routineplanner.app.data.entity.TodoGroup) =
        viewModelScope.launch { repo.deleteTodoGroupWithItems(group) }
    fun ungroupItems(itemIds: List<Long>) = viewModelScope.launch { repo.assignToGroup(itemIds, null) }
    /** Move items into an existing group (used by drag-to-group). */
    fun assignToGroup(itemIds: List<Long>, groupId: Long?) = viewModelScope.launch {
        repo.assignToGroup(itemIds, groupId)
    }

    // ── Priority ──
    fun setPriority(item: PlannerItem, priority: Int) =
        viewModelScope.launch { repo.saveItem(item.copy(priority = priority)) }

    /** Schedule a per-task due reminder (9am on the offset days before the date).
     *  Called after saving a dated to-do that has reminderOffsets. */
    private fun scheduleTodoReminder(item: PlannerItem) {
        val ctx = getApplication<Application>()
        // Use a stable request-id space distinct from big reminders.
        for (i in 0..2) ExactAlarmScheduler.cancel(ctx, 500000 + item.id.toInt() * 4 + i)
        val date = DateUtil.parseOrNull(item.date) ?: return
        if (item.completed) return
        val offsets = com.routineplanner.app.data.ReminderOffset.parseList(item.reminderOffsets)
        offsets.forEachIndexed { i, off ->
            if (i > 2) return@forEachIndexed
            val fireDate = when (off.unit) {
                com.routineplanner.app.data.OffsetUnit.MINUTE -> date
                com.routineplanner.app.data.OffsetUnit.HOUR -> date
                com.routineplanner.app.data.OffsetUnit.DAY -> date.minusDays(off.value.toLong())
                com.routineplanner.app.data.OffsetUnit.WEEK -> date.minusWeeks(off.value.toLong())
            }
            val triggerAt = fireDate.atTime(9, 0)
                .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            ExactAlarmScheduler.schedule(ctx, 500000 + item.id.toInt() * 4 + i, triggerAt,
                item.title, "Due ${DateUtil.prettyDate(item.date!!)}", Notifier.CHANNEL_REMINDERS)
        }
    }

    fun saveTag(tag: TagEntity) = viewModelScope.launch { repo.saveTag(tag) }
    fun deleteTag(tag: TagEntity) = viewModelScope.launch { repo.deleteTag(tag) }

    fun saveCardio(plan: CardioPlan) = viewModelScope.launch { repo.saveCardio(plan); settings.setAppliedPreset(null) }
    fun deleteCardio(plan: CardioPlan) = viewModelScope.launch { repo.deleteCardio(plan); settings.setAppliedPreset(null) }
    fun saveStrength(plan: StrengthPlan) = viewModelScope.launch { repo.saveStrength(plan); settings.setAppliedPreset(null) }
    fun deleteStrength(plan: StrengthPlan) = viewModelScope.launch { repo.deleteStrength(plan); settings.setAppliedPreset(null) }
    fun saveMeal(plan: MealPlan) = viewModelScope.launch { repo.saveMeal(plan); settings.setAppliedPreset(null) }

    fun saveReminder(r: BigReminder) = viewModelScope.launch {
        repo.saveReminder(r)
        ReminderScheduler.scheduleChecks(getApplication())
        scheduleExactAlarmsFor(r)
    }
    fun updateReminder(r: BigReminder) = viewModelScope.launch {
        repo.updateReminder(r); scheduleExactAlarmsFor(r)
    }
    fun deleteReminder(r: BigReminder) = viewModelScope.launch {
        repo.deleteReminder(r); cancelExactAlarmsFor(r)
    }
    /** Create a duplicate of [r] at [newDate] (identical otherwise, not completed,
     *  fresh id). Used by the "copy to new date" dialog when a reminder is ticked. */
    fun copyReminderToDate(r: BigReminder, newDate: String) = viewModelScope.launch {
        val copy = r.copy(id = 0, dueDate = newDate, completed = false, notifiedKey = "")
        repo.saveReminder(copy)
        ReminderScheduler.scheduleChecks(getApplication())
        scheduleExactAlarmsFor(copy)
    }

    /** Schedule an exact alarm at 9am on each reminder-offset day before due. */
    private fun scheduleExactAlarmsFor(r: BigReminder) {
        val ctx = getApplication<Application>()
        val due = DateUtil.parseOrNull(r.dueDate) ?: return
        // Clear any previous alarms for this reminder first.
        cancelExactAlarmsFor(r)
        if (r.completed) return
        val offsets = com.routineplanner.app.data.ReminderOffset.parseList(r.reminderOffsets)
        offsets.forEachIndexed { i, off ->
            val fireDate = when (off.unit) {
                com.routineplanner.app.data.OffsetUnit.MINUTE -> due
                com.routineplanner.app.data.OffsetUnit.HOUR -> due
                com.routineplanner.app.data.OffsetUnit.DAY -> due.minusDays(off.value.toLong())
                com.routineplanner.app.data.OffsetUnit.WEEK -> due.minusWeeks(off.value.toLong())
            }
            val triggerAt = fireDate.atTime(9, 0)
                .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            ExactAlarmScheduler.schedule(
                ctx, requestId = (r.id.toInt() * 10 + i),
                triggerAtMillis = triggerAt,
                title = r.title,
                body = "Due ${DateUtil.prettyDate(r.dueDate)}",
                channel = Notifier.CHANNEL_REMINDERS
            )
        }
    }

    private fun cancelExactAlarmsFor(r: BigReminder) {
        val ctx = getApplication<Application>()
        for (i in 0..2) ExactAlarmScheduler.cancel(ctx, r.id.toInt() * 10 + i)
    }

    fun saveCurrentAsPreset(name: String) = viewModelScope.launch {
        repo.saveCurrentAsPreset(name, DateUtil.format(_weekStart.value)) }
    fun applyPreset(preset: com.routineplanner.app.data.entity.WeekPreset) =
        viewModelScope.launch {
            repo.applyPreset(preset, DateUtil.format(_weekStart.value)); settings.setAppliedPreset(preset.name) }
    fun deletePreset(preset: com.routineplanner.app.data.entity.WeekPreset) =
        viewModelScope.launch { repo.deletePreset(preset) }
}
