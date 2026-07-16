package com.routineplanner.app.data

import com.routineplanner.app.data.dao.*
import com.routineplanner.app.data.entity.*
import com.routineplanner.app.util.DateUtil
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

class PlannerRepository(
    private val itemDao: PlannerItemDao,
    private val tagDao: TagDao,
    private val cardioDao: CardioDao,
    private val strengthDao: StrengthDao,
    private val mealDao: MealDao,
    private val reminderDao: BigReminderDao,
    private val presetDao: WeekPresetDao,
    private val todoTabDao: TodoTabDao,
    private val todoGroupDao: TodoGroupDao,
    private val externalEventDao: ExternalEventDao,
    private val noteDao: com.routineplanner.app.data.dao.NoteDao,
    private val habitMarkDao: com.routineplanner.app.data.dao.HabitMarkDao,
    private val habitReminderDao: com.routineplanner.app.data.dao.HabitReminderDao,
    private val workSessionDao: com.routineplanner.app.data.dao.WorkSessionDao,
    private val workBreakDao: com.routineplanner.app.data.dao.WorkBreakDao,
    private val trackTaskDao: com.routineplanner.app.data.dao.TrackTaskDao,
    private val taskEntryDao: com.routineplanner.app.data.dao.TaskEntryDao,
    private val postureEventDao: com.routineplanner.app.data.dao.PostureEventDao
) {
    fun items(): Flow<List<PlannerItem>> = itemDao.observeAll()
    fun tags(): Flow<List<TagEntity>> = tagDao.observeAll()
    fun cardio(week: String): Flow<List<CardioPlan>> = cardioDao.observeWeek(week)
    fun strength(week: String): Flow<List<StrengthPlan>> = strengthDao.observeWeek(week)
    fun allCardio(): Flow<List<CardioPlan>> = cardioDao.observeAllEnabled()
    fun allStrength(): Flow<List<StrengthPlan>> = strengthDao.observeAllEnabled()
    fun meals(week: String): Flow<List<MealPlan>> = mealDao.observeWeek(week)
    fun reminders(): Flow<List<BigReminder>> = reminderDao.observeAll()

    suspend fun seedIfEmpty() {
        if (tagDao.count() == 0) DefaultTags.seed.forEach { tagDao.upsert(it) }
        // No pre-seeding of cardio/strength/meal rows: each week starts blank and
        // rows are created lazily as the user enables days / names meals.
        cleanupOrphans()
    }

    /** Ensure a week has its 7 cardio + 7 strength rows + 3 meal rows (lazy). */
    suspend fun ensureWeek(week: String) {
        for (d in 0..6) {
            if (cardioDao.getByDay(week, d) == null)
                cardioDao.upsert(CardioPlan(weekStart = week, dayIndex = d, section = "MORNING"))
            if (strengthDao.getByDay(week, d) == null)
                strengthDao.upsert(StrengthPlan(weekStart = week, dayIndex = d, section = "EVENING"))
        }
        MealKind.entries.forEach { kind ->
            if (mealDao.getByKind(week, kind.name) == null)
                mealDao.upsert(MealPlan(weekStart = week, kind = kind.name, section = kind.defaultSection))
        }
    }

    /**
     * Remove planner-sourced items whose parent plan no longer exists. Guards
     * against any stale/duplicate rows accumulating from older builds.
     */
    suspend fun cleanupOrphans() {
        val cardioIds = cardioDao.getAll().map { it.id }.toSet()
        val strengthIds = strengthDao.getAll().map { it.id }.toSet()
        val mealIds = mealDao.getAll().map { it.id }.toSet()
        itemDao.getAll().forEach { item ->
            val orphan = when (item.sourceType) {
                "CARDIO" -> item.sourceId !in cardioIds
                "STRENGTH" -> item.sourceId !in strengthIds
                "MEAL" -> item.sourceId !in mealIds
                else -> false
            }
            if (orphan) itemDao.delete(item)
        }
    }

    suspend fun cardioTagId(): Long? = tagDao.findByLabel(DefaultTags.CARDIO)?.id
    suspend fun strengthTagId(): Long? = tagDao.findByLabel(DefaultTags.STRENGTH)?.id
    suspend fun fitnessTagId(): Long? = tagDao.findByLabel(DefaultTags.CARDIO)?.id
    suspend fun mealsTagId(): Long? = tagDao.findByLabel(DefaultTags.MEALS)?.id

    suspend fun saveTag(tag: TagEntity) = tagDao.upsert(tag)
    suspend fun updateTag(tag: TagEntity) = tagDao.update(tag)
    suspend fun deleteTag(tag: TagEntity) {
        // Null out the tagId on every item that used this tag. Leaving it dangling
        // put those items in limbo: they LOOKED untagged (the colour lookup falls
        // back), but auto-categorisation only fires when tagId IS null — so they
        // could never be re-tagged, by hand or automatically.
        itemDao.getAll().filter { it.tagId == tag.id }
            .forEach { itemDao.update(it.copy(tagId = null)) }
        // Big reminders can reference tags too.
        reminderDao.getAll().filter { it.tagId == tag.id }
            .forEach { reminderDao.upsert(it.copy(tagId = null)) }
        tagDao.delete(tag)
        if (tagDao.count() == 0) DefaultTags.seed.forEach { tagDao.upsert(it) }
    }

    /** Re-run the tab's categoriser over ALL its items and update their tags.
     *  Used by pull-to-refresh after changing a tab's auto-categorise mode. Items
     *  whose title no longer matches anything are left as-is. */
    /** One-time migration after the grocery section rename. Renames cleanly-mapped
     *  old tags, then re-runs the categoriser over all GROCERIES-tab items so they
     *  land in the new sections (handles ambiguous old tags like "Beverages"). */
    suspend fun migrateGroceryTags() {
        // First, rename the cleanly 1:1 mapped old section tags (keeps item links).
        val renames = mapOf(
            "Baking & Pantry" to "Baking",
            "Beverages" to "Chips & Drinks"   // best-effort; re-categorise below refines
        )
        for ((oldLabel, newLabel) in renames) {
            // Handle EVERY tag carrying the old label (duplicates existed in the
            // wild — e.g. two "Baking & Pantry" rows — and the previous version
            // also left the old row behind after repointing, so it kept showing
            // in the category picker).
            val oldTags = tagDao.getAll().filter { it.label == oldLabel }
            if (oldTags.isEmpty()) continue
            var target = tagDao.findByLabel(newLabel)
            val leftovers: List<TagEntity>
            if (target == null) {
                // Relabel + recolour the first old tag (keeps its item links)…
                tagDao.update(oldTags.first().copy(
                    label = newLabel,
                    colorArgb = GroceryTagColors.forLabel(newLabel),
                    sortOrder = sortOrderForGroceryLabel(newLabel)))
                target = tagDao.findByLabel(newLabel)
                leftovers = oldTags.drop(1)
            } else {
                leftovers = oldTags
            }
            // …then fold any remaining old/duplicate tags into it and DELETE them.
            val t = target ?: continue
            leftovers.forEach { dupe ->
                itemDao.getAll().filter { it.tagId == dupe.id }
                    .forEach { itemDao.update(it.copy(tagId = t.id)) }
                tagDao.delete(dupe)
            }
        }
        // Then re-categorise every item in a GROCERIES-mode tab from its title.
        val groceryTabIds = todoTabDao.getAll()
            .filter { AutoCategorize.Mode.from(it.autoCategorize) == AutoCategorize.Mode.GROCERIES }
            .map { it.id }.toSet()
        if (groceryTabIds.isEmpty()) return
        itemDao.getAll().filter { it.todoTabId in groceryTabIds && it.type == "TODO" && it.title.isNotBlank() }
            .forEach { item ->
                val label = AutoCategorize.suggestLabel(item.title, AutoCategorize.Mode.GROCERIES) ?: return@forEach
                val newId = ensureTagId(label)
                if (item.tagId != newId) itemDao.update(item.copy(tagId = newId))
            }
    }

    private fun sortOrderForGroceryLabel(label: String): Int {
        val rank = AutoCategorize.groceryRank(label)
        return if (rank < 900) 1000 + rank else 2000
    }

    /**
     * Categorise the tab's UNTAGGED items (pull-to-refresh).
     *
     * This used to re-tag EVERY item from its title, overwriting whatever tag the
     * user had chosen by hand — so an accidental over-scroll silently destroyed
     * every manual categorisation on the tab. There's no flag distinguishing an
     * auto-assigned tag from a deliberate one, so the only safe rule is to leave
     * tagged items alone: the gesture now means "categorise what I haven't tagged",
     * which is what a user would expect it to do and can never lose their work.
     *
     * (To re-categorise a specific item, clear its tag — saveItem then infers one.)
     */
    suspend fun reapplyAutoTags(tabId: Long?): Int {
        val mode = categorizeModeForTab(tabId)
        if (mode == AutoCategorize.Mode.NONE) return 0
        val untagged = itemDao.getAll().filter {
            it.todoTabId == tabId && it.type == "TODO" && it.tagId == null
        }
        var tagged = 0
        for (item in untagged) {
            if (item.title.isBlank()) continue
            val label = AutoCategorize.suggestLabel(item.title, mode) ?: continue
            itemDao.update(item.copy(tagId = ensureTagId(label)))
            tagged++
        }
        return tagged
    }

    suspend fun saveItem(item: PlannerItem): Long {
        // Auto-categorise: if the user didn't pick a tag, infer one from the title
        // using the categoriser configured for this item's tab.
        val categorised = if (item.tagId == null && item.title.isNotBlank()) {
            val mode = categorizeModeForTab(item.todoTabId)
            val label = AutoCategorize.suggestLabel(item.title, mode)
            val id = label?.let { ensureTagId(it) }
            if (id != null) item.copy(tagId = id) else item
        } else item

        // Normalise completion state when the recurrence TYPE changes. The two
        // models store completion differently — one-offs use `completed`,
        // recurring items use the `completedDates` CSV — and nothing translated
        // between them, so:
        //   recurring → one-off : today's tick vanished (completed was false)
        //   one-off → recurring : the tick vanished (completedDates was empty)
        // Both silently lost state the user had entered.
        val existing = if (categorised.id != 0L) itemDao.getById(categorised.id) else null
        // Only normalise when we're EDITING a row that still exists. saveItem is
        // also the RESTORE path for undo-delete, where the row is gone — treating
        // that as "one-off → recurring" wiped the restored item's entire
        // completedDates history (every tick, every streak day).
        // An explicit date change means the user has RESCHEDULED this task, so the
        // stashed original due date (set by the launch-time auto-defer) is obsolete.
        // Leaving it made a task you'd just moved to next week still report itself
        // as "overdue by 11 days" against the date it used to have.
        val dateEdited = existing != null && existing.date != categorised.date
        val cleaned = if (dateEdited && categorised.notifiedKey.contains("due:"))
            categorised.copy(notifiedKey = "")
        else categorised

        val resolved = if (existing != null) {
            val wasRecurring =
                RecurrencePreset.fromName(existing.recurrence) != RecurrencePreset.NONE
            val isRecurring =
                RecurrencePreset.fromName(cleaned.recurrence) != RecurrencePreset.NONE
            when {
                wasRecurring && !isRecurring -> {
                    // Carry today's tick across, then drop the now-meaningless CSV.
                    val doneToday = existing.completedDates.split(",")
                        .contains(DateUtil.format(DateUtil.today()))
                    cleaned.copy(completed = doneToday, completedDates = "")
                }
                !wasRecurring && isRecurring -> {
                    // Seed the CSV from the one-off's tick so it isn't lost.
                    val seed = if (existing.completed)
                        DateUtil.format(DateUtil.parseOrNull(existing.date) ?: DateUtil.today())
                    else ""
                    cleaned.copy(completed = false, completedDates = seed)
                }
                else -> cleaned
            }
        } else cleaned

        return itemDao.upsert(resolved)
    }

    /** The auto-categorise mode for a given tab (null tab = built-in To-Do, which
     *  uses GENERIC). */
    private suspend fun categorizeModeForTab(tabId: Long?): AutoCategorize.Mode {
        if (tabId == null) return AutoCategorize.Mode.GENERIC
        val tab = todoTabDao.getAll().firstOrNull { it.id == tabId }
        return AutoCategorize.Mode.from(tab?.autoCategorize)
    }

    /** Find a tag id by label, creating the tag (with a sensible colour) if it
     *  doesn't exist yet — grocery section tags are created on first use. */
    private suspend fun ensureTagId(label: String): Long {
        tagDao.findByLabel(label)?.let { return it.id }
        val color = GroceryTagColors.forLabel(label)
        // Grocery section tags get a sortOrder matching aisle order so "sort by
        // tag" groups them in shopping sequence; non-grocery tags fall after.
        val rank = AutoCategorize.groceryRank(label)
        return tagDao.upsert(com.routineplanner.app.data.entity.TagEntity(
            label = label, colorArgb = color, builtIn = false,
            sortOrder = if (rank < 900) 1000 + rank else 2000))
    }
    suspend fun updateItem(item: PlannerItem) = itemDao.update(item)
    suspend fun deleteItem(item: PlannerItem) = itemDao.delete(item)
    /**
     * Serialises READ-MODIFY-WRITE sequences on planner items.
     *
     * Room guarantees each query is atomic, but not a read followed by a write.
     * Two coroutines toggling the same item (a fast double-tap, or a tick racing
     * the debounced title autosave) could both read the old row and the second
     * write would silently discard the first one's change. Every mutation that
     * reads-then-writes an item goes through this.
     */
    private val itemWriteMutex = kotlinx.coroutines.sync.Mutex()

    /**
     * Repairs items whose groupId points at a group that no longer exists.
     *
     * Such an item is INVISIBLE: the list renders grouped and ungrouped items
     * separately (ungrouped = groupId == null; groups filtered by tab), so an
     * item in a phantom group appears in neither. Existing installs can already
     * have these from the tab-delete/merge bugs, so this runs at launch and
     * quietly puts the tasks back.
     */
    suspend fun repairOrphanedGroups(): Int {
        val liveGroupIds = todoGroupDao.getAll().map { it.id }.toSet()
        val orphans = itemDao.getAll().filter {
            it.groupId != null && it.groupId !in liveGroupIds
        }
        orphans.forEach { itemDao.update(it.copy(groupId = null)) }
        return orphans.size
    }

    /**
     * Re-keys activity plans that were stored against a SUNDAY weekStart.
     *
     * Plans are Monday-based by contract (dayIndex 0 = Monday), but the weekStart
     * used to come from the DISPLAY week-start preference — so a Sunday-start user
     * had every plan keyed to a Sunday, and every generated workout/meal landed a
     * day early. Now that the key is always a true Monday, those old rows would be
     * orphaned; shift them forward to the Monday of the same week.
     *
     * Returns the number of plan rows re-keyed.
     */
    suspend fun repairPlanWeekStarts(): Int {
        var fixed = 0
        fun mondayOf(iso: String): String? {
            val d = DateUtil.parseOrNull(iso) ?: return null
            if (d.dayOfWeek == java.time.DayOfWeek.MONDAY) return null   // already correct
            // A Sunday-start week runs Sun..Sat, so its "Monday" (dayIndex 0) is the
            // day AFTER the key. Move FORWARD.
            //
            // NB: java.time's with(MONDAY) uses the ISO week (Mon..Sun), so from a
            // Sunday it moves BACKWARD six days — using it here would have shifted
            // every plan almost a week early, which is worse than the bug.
            val daysForward = 8 - d.dayOfWeek.value    // Sun(7)→1, Sat(6)→2, …
            return DateUtil.format(d.plusDays(daysForward.toLong()))
        }
        cardioDao.getAll().forEach { p ->
            mondayOf(p.weekStart)?.let { cardioDao.upsert(p.copy(weekStart = it)); fixed++ }
        }
        strengthDao.getAll().forEach { p ->
            mondayOf(p.weekStart)?.let { strengthDao.upsert(p.copy(weekStart = it)); fixed++ }
        }
        mealDao.getAll().forEach { p ->
            mondayOf(p.weekStart)?.let { mealDao.upsert(p.copy(weekStart = it)); fixed++ }
        }
        return fixed
    }

    /** One-shot snapshot of all items (for launch-time maintenance passes). */
    suspend fun itemsOnce(): List<PlannerItem> = itemDao.getAll()

    /** Assign a task to a specific day + time slot. It STAYS a to-do (still in
     *  its list, now showing the time) and also appears on that day's routine
     *  timeline via its startMinute. No categoriser churn. */
    suspend fun assignToSlot(id: Long, iso: String, startMinute: Int) {
        val item = itemDao.getById(id) ?: return
        val preset = RecurrencePreset.fromName(item.recurrence)
        if (preset == RecurrencePreset.NONE) {
            itemDao.update(item.copy(date = iso, startMinute = startMinute))
        } else {
            // Same trap as the timeline drag: a recurring to-do is ONE row, so
            // writing startMinute here would re-time every occurrence. Split out
            // the targeted date instead.
            val date = DateUtil.parseOrNull(iso) ?: return
            moveOccurrence(item, date, startMinute)
        }
    }

    /** Direct date update (no categoriser churn) for defer-to-tomorrow. */
    suspend fun updateItemDate(id: Long, iso: String) {
        itemDao.getById(id)?.let { itemDao.update(it.copy(date = iso)) }
    }

    /**
     * Launch-time auto-defer: surface an overdue dated to-do on today's list
     * WITHOUT destroying when it was actually due.
     *
     * The old version simply wrote date = today, which erased the original due
     * date — and that silently killed the entire overdue-nudge system, because it
     * detects overdue via `date < today`. The two features cancelled each other
     * out. We now stash the true due date in anchorDate (unused for non-recurring
     * items) the FIRST time we roll it, so "overdue by 3 days" still works.
     */
    suspend fun autoDeferToToday(id: Long, todayIso: String) {
        val item = itemDao.getById(id) ?: return
        // NOT anchorDate — occursOn() reads it even for non-recurring items, so
        // stashing a PAST date there would make the task vanish from today's
        // views entirely. notifiedKey is unused on PlannerItem (it already
        // carries the defer counter), so the due date rides alongside it.
        val existingDefers = item.notifiedKey.substringAfter("defer:", "")
            .substringBefore(";").toIntOrNull() ?: 0
        val originalDue = originalDueDate(item) ?: item.date
        itemDao.update(item.copy(
            date = todayIso,
            notifiedKey = "defer:$existingDefers;due:$originalDue"))
    }

    /** The date this item was originally due, before any auto-defer rolled it on. */
    fun originalDueDate(item: PlannerItem): String? =
        item.notifiedKey.substringAfter("due:", "").takeIf { it.isNotBlank() } ?: item.date

    /** How many times this task has been pushed forward (used to nag smarter). */
    fun deferCount(item: PlannerItem): Int =
        item.notifiedKey.substringAfter("defer:", "")
            .substringBefore(";")            // notifiedKey may also carry "due:<iso>"
            .toIntOrNull() ?: 0

    /**
     * Defer + remember that we did (repeat deferrals get a different message).
     *
     * For a RECURRING item, rewriting `date` accomplishes nothing — the schedule
     * is driven by anchorDate + recurrence, so the occurrence would still show
     * today and the user could tap "Tomorrow" forever with no effect. Instead we
     * EXCLUDE today's occurrence, which is what deferring one instance means.
     */
    suspend fun deferWithCount(id: Long, iso: String) {
        val item = itemDao.getById(id) ?: return
        val n = deferCount(item) + 1
        val preset = RecurrencePreset.fromName(item.recurrence)
        val duePart = item.notifiedKey.substringAfter("due:", "")
            .takeIf { it.isNotBlank() }?.let { ";due:$it" } ?: ""
        if (preset == RecurrencePreset.NONE) {
            itemDao.update(item.copy(date = iso, notifiedKey = "defer:$n$duePart"))
        } else {
            // Skip the CURRENT occurrence; the rule carries on as normal.
            val todayIso = DateUtil.format(DateUtil.today())
            val excluded = item.excludedDates.split(",").filter { it.isNotBlank() }.toMutableSet()
            excluded.add(todayIso)
            itemDao.update(item.copy(
                excludedDates = excluded.joinToString(","),
                notifiedKey = "defer:$n$duePart"))
        }
    }
    /** Completing or rescheduling deliberately clears the defer history. */
    suspend fun clearDeferCount(id: Long) {
        itemDao.getById(id)?.let {
            if (it.notifiedKey.startsWith("defer:")) itemDao.update(it.copy(notifiedKey = ""))
        }
    }

    /** Crash-safe autosave: writes ONLY the title (no re-categorise, no other
     *  field churn) so typing is persisted without the row jumping sections. */
    suspend fun saveTitleOnly(id: Long, title: String) = itemWriteMutex.withLock {
        val item = itemDao.getById(id) ?: return@withLock
        if (item.title != title) itemDao.update(item.copy(title = title))
    }

    /**
     * Word-processor style insert: creates a blank task immediately BEFORE or
     * AFTER [anchor] in its tab's manual order. The whole sibling order is
     * rebuilt in ONE transaction — the old bump-each-row-individually approach
     * raced its own writes and the new row could land anywhere.
     */
    suspend fun insertBlankNear(anchor: PlannerItem, before: Boolean,
                                tabId: Long?, tagId: Long?): Long {
        val siblings = itemDao.getAll().filter {
            it.type == "TODO" && !it.completed && it.todoTabId == tabId &&
                it.sectionOverride != "DAILY"
        }.sortedWith(compareBy({ it.sortOrder }, { it.id }))
        val newId = itemDao.upsert(PlannerItem(title = "", type = "TODO",
            tagId = tagId, sortOrder = anchor.sortOrder, todoTabId = tabId))
        val ordered = ArrayList<Long>(siblings.size + 1)
        var placed = false
        siblings.forEach { sib ->
            if (sib.id == anchor.id) {
                if (before) { ordered.add(newId); ordered.add(sib.id) }
                else { ordered.add(sib.id); ordered.add(newId) }
                placed = true
            } else ordered.add(sib.id)
        }
        if (!placed) ordered.add(newId)
        itemDao.setSortOrders(ordered)
        return newId
    }

    suspend fun reorderTodos(orderedIds: List<Long>) {
        // The drag only reports the ACTIVE (uncompleted) rows, and setSortOrders
        // renumbers them 0..n-1. Completed rows in the same tab kept their old
        // values, so un-ticking one dropped it at a stale position — it appeared
        // to jump somewhere random. Park completed rows AFTER the active ones so
        // they come back where you'd expect.
        val active = orderedIds
        val activeSet = active.toSet()
        val tabOf = itemDao.getAll().associate { it.id to it.todoTabId }
        val tabs = active.mapNotNull { tabOf[it] }.toSet() +
            (if (active.any { tabOf[it] == null }) setOf(null) else emptySet())
        val completedTail = itemDao.getAll()
            .filter { it.completed && it.todoTabId in tabs && it.id !in activeSet }
            .sortedWith(compareBy({ it.sortOrder }, { it.id }))
            .map { it.id }
        // Single transaction → single Flow emission (no post-drop churn animation).
        itemDao.setSortOrders(active + completedTail)
    }

    /** Delete all completed TODO/REMINDER items (clears clutter/lag). */
    suspend fun clearCompletedTodos() {
        itemDao.getAll().filter {
            (it.type == "TODO" || it.type == "REMINDER") && it.completed
        }.forEach { itemDao.delete(it) }
    }

    /**
     * Move ONE occurrence of a recurring item to a new time.
     *
     * A recurring item is a single row, so writing startMinute moved EVERY
     * occurrence — drag Wednesday's gym and Monday's moved too, silently. Instead
     * we exclude this date from the series and materialise a one-off copy at the
     * new time, which is how calendars model "this occurrence only".
     *
     * Returns true if a split happened (the caller can then explain it).
     */
    suspend fun moveOccurrence(item: PlannerItem, date: LocalDate, newStartMinute: Int): Boolean {
        val preset = RecurrencePreset.fromName(item.recurrence)
        if (preset == RecurrencePreset.NONE) {
            val pinned = if (item.sourceType != null) newStartMinute else item.pinnedMinute
            itemDao.update(item.copy(startMinute = newStartMinute, pinnedMinute = pinned))
            return false
        }
        val iso = DateUtil.format(date)
        // 1. Exclude this date from the series.
        val excluded = item.excludedDates.split(",").filter { it.isNotBlank() }.toMutableSet()
        excluded.add(iso)
        itemDao.update(item.copy(excludedDates = excluded.joinToString(",")))
        // 2. Materialise a one-off at the new time, carrying the item's identity.
        itemDao.upsert(item.copy(
            id = 0,                       // new row
            date = iso,
            anchorDate = iso,
            startMinute = newStartMinute,
            pinnedMinute = newStartMinute,
            recurrence = RecurrencePreset.NONE.name,
            customUnit = null,
            customInterval = 1,
            weekdayMask = 0,
            excludedDates = "",
            completedDates = "",
            completed = false,
            // It must not become a SECOND habit of its own…
            trackHabit = false,
            // …but it must still count toward the ORIGINAL habit, or moving a
            // tracked session would silently erase that day from the streak.
            // MOVED + the series id is how the tick is routed back.
            sourceType = if (item.trackHabit) "MOVED" else item.sourceType,
            sourceId = if (item.trackHabit) item.id else item.sourceId,
            notifiedKey = ""))
        return true
    }

    /** Explicitly set completion state for an item on a date (not a toggle). */
    suspend fun setComplete(id: Long, date: LocalDate, complete: Boolean) = itemWriteMutex.withLock {
        val item = itemDao.getById(id) ?: return@withLock
        val preset = RecurrencePreset.fromName(item.recurrence)
        if (preset == RecurrencePreset.NONE) {
            itemDao.update(item.copy(completed = complete))
        } else {
            val iso = DateUtil.format(date)
            val set = item.completedDates.split(",").filter { it.isNotBlank() }.toMutableSet()
            if (complete) set.add(iso) else set.remove(iso)
            itemDao.update(item.copy(completedDates = set.joinToString(",")))
        }
    }

    suspend fun toggleComplete(item: PlannerItem, date: LocalDate) {
        toggleCompleteById(item.id, date)
    }
    /** Toggle completion by id, always reading the current row so callers never
     *  pass a stale snapshot (important for Undo and recurring items). */
    suspend fun toggleCompleteById(id: Long, date: LocalDate) = itemWriteMutex.withLock {
        val item = itemDao.getById(id) ?: return@withLock
        val preset = RecurrencePreset.fromName(item.recurrence)
        if (preset == RecurrencePreset.NONE) {
            itemDao.update(item.copy(completed = !item.completed))
        } else {
            val iso = DateUtil.format(date)
            val set = item.completedDates.split(",").filter { it.isNotBlank() }.toMutableSet()
            if (!set.add(iso)) set.remove(iso)
            itemDao.update(item.copy(completedDates = set.joinToString(",")))
        }
    }

    fun occursOn(item: PlannerItem, date: LocalDate): Boolean {
        // FAST PATH: non-recurring items are the common case and are decided by a
        // plain string compare. The slow path below formats the date, splits the
        // exclusion CSV and parses the anchor — this ran on every item × every
        // day cell in the month grid and the habits window.
        val preset = RecurrencePreset.fromName(item.recurrence)
        if (preset == RecurrencePreset.NONE && item.excludedDates.isEmpty()) {
            // anchorDate wins over date when present (mirrors the slow path).
            val anchorIso = item.anchorDate ?: item.date ?: return false
            return anchorIso == DateUtil.format(date)
        }
        val iso = DateUtil.format(date)
        if (item.excludedDates.isNotEmpty() &&
            item.excludedDates.split(",").contains(iso)) return false
        val anchor = DateUtil.parseOrNull(item.anchorDate ?: item.date)
        return RecurrenceEngine.occursOn(
            date, anchor, preset,
            item.customUnit?.let { RecurrenceUnit.valueOf(it) },
            item.customInterval, item.weekdayMask
        )
    }

    /** Delete a single occurrence of a recurring item (adds to excluded set). */
    suspend fun deleteInstance(item: PlannerItem, date: LocalDate) {
        val iso = DateUtil.format(date)
        val set = item.excludedDates.split(",").filter { it.isNotBlank() }.toMutableSet()
        set.add(iso)
        itemDao.update(item.copy(excludedDates = set.joinToString(",")))
    }

    /**
     * Completion lookup, cached per item.
     *
     * completedDates is an unbounded CSV: a daily habit ticked for three years
     * holds ~1,100 dates (~12 KB). This function is called PER ITEM PER DAY CELL
     * in the month view, so re-splitting that string every time meant hundreds of
     * thousands of string operations per recomposition — the app got measurably
     * slower the longer you'd used it. Parse once per (item, csv) and reuse.
     */
    private val completedCache = HashMap<Long, Pair<String, Set<String>>>()

    private fun completedSet(item: PlannerItem): Set<String> {
        val cached = completedCache[item.id]
        // Value equality, not identity: Room hands back a fresh String on every
        // read, so === would miss the cache every single time.
        if (cached != null && cached.first == item.completedDates) return cached.second
        val parsed = if (item.completedDates.isEmpty()) emptySet()
                     else item.completedDates.split(",").filterTo(HashSet()) { it.isNotBlank() }
        completedCache[item.id] = item.completedDates to parsed
        return parsed
    }

    fun isComplete(item: PlannerItem, date: LocalDate): Boolean {
        val preset = RecurrencePreset.fromName(item.recurrence)
        if (preset == RecurrencePreset.NONE) return item.completed
        if (item.completedDates.isEmpty()) return false
        return completedSet(item).contains(DateUtil.format(date))
    }

    private fun dateForWeekDay(weekStart: String, dayIndex: Int): String? {
        val mon = DateUtil.parseOrNull(weekStart) ?: return null
        return DateUtil.format(mon.plusDays(dayIndex.toLong()))
    }

    suspend fun saveCardio(plan: CardioPlan) { val id = cardioDao.upsert(plan); syncCardio(plan.copy(id = id)) }
    suspend fun deleteCardio(plan: CardioPlan) { cardioDao.delete(plan); itemDao.deleteBySource("CARDIO", plan.id) }
    /**
     * Regenerate the planner item for a cardio plan.
     *
     * This used to DELETE the item and insert a fresh one, keeping only
     * pinnedMinute — so editing a plan (say 5km → 6km) silently destroyed the
     * user's completion tick, notes, reminders and habit-tracking flag, and gave
     * the item a new id (orphaning anything keyed to the old one). Update the
     * existing row IN PLACE instead, and only insert when there isn't one.
     */
    private suspend fun syncCardio(plan: CardioPlan) {
        val existing = itemDao.getBySource("CARDIO", plan.id).firstOrNull()
        if (!plan.enabled) {
            itemDao.deleteBySource("CARDIO", plan.id)
            return
        }
        val date = dateForWeekDay(plan.weekStart, plan.dayIndex) ?: return
        val measure = if (plan.measureByDistance) "${trimF(plan.distanceKm)}km" else "${plan.durationMinutes}min"
        val section = DaySection.fromName(plan.section)
        val title = "${plan.intensity} ${plan.machine} · $measure"
        val duration = if (plan.measureByDistance) 45 else plan.durationMinutes
        if (existing != null) {
            // Only the PLAN-derived fields change. Everything the user owns —
            // completion, notes, reminders, trackHabit, tag override — is kept.
            itemDao.update(existing.copy(
                title = title,
                startMinute = existing.pinnedMinute ?: section.defaultMinute,
                durationMinutes = duration,
                date = date,
                sectionOverride = plan.section))
        } else {
            itemDao.upsert(PlannerItem(
                title = title,
                type = "ROUTINE", tagId = cardioTagId(),
                startMinute = section.defaultMinute,
                durationMinutes = duration,
                date = date, recurrence = RecurrencePreset.NONE.name,
                sectionOverride = plan.section, sourceType = "CARDIO", sourceId = plan.id
            ))
        }
    }

    suspend fun saveStrength(plan: StrengthPlan) { val id = strengthDao.upsert(plan); syncStrength(plan.copy(id = id)) }
    suspend fun deleteStrength(plan: StrengthPlan) { strengthDao.delete(plan); itemDao.deleteBySource("STRENGTH", plan.id) }
    /** Same in-place update as [syncCardio] — see the note there. */
    private suspend fun syncStrength(plan: StrengthPlan) {
        val existing = itemDao.getBySource("STRENGTH", plan.id).firstOrNull()
        if (!plan.enabled) {
            itemDao.deleteBySource("STRENGTH", plan.id)
            return
        }
        val date = dateForWeekDay(plan.weekStart, plan.dayIndex) ?: return
        val section = DaySection.fromName(plan.section)
        val title = "Strength · ${plan.workout}"
        if (existing != null) {
            itemDao.update(existing.copy(
                title = title,
                startMinute = existing.pinnedMinute ?: section.defaultMinute,
                date = date,
                sectionOverride = plan.section))
        } else {
            itemDao.upsert(PlannerItem(
                title = title,
                type = "ROUTINE", tagId = strengthTagId(),
                startMinute = section.defaultMinute,
                durationMinutes = 60,
                date = date, recurrence = RecurrencePreset.NONE.name,
                sectionOverride = plan.section, sourceType = "STRENGTH", sourceId = plan.id
            ))
        }
    }

    suspend fun saveMeal(plan: MealPlan) { val id = mealDao.upsert(plan); syncMeal(plan.copy(id = id)) }
    /**
     * Regenerate a meal plan's items — one per named day.
     *
     * Like the workout syncs, this used to delete and re-insert, keeping only
     * pinnedMinute (matched BY TITLE, so renaming a meal lost even that). Any
     * completion tick, note or reminder on a meal was destroyed whenever the plan
     * was touched. Match the existing rows by DATE (stable across renames) and
     * update in place.
     */
    private suspend fun syncMeal(plan: MealPlan) {
        val existing = itemDao.getBySource("MEAL", plan.id)
        if (!plan.enabled) {
            itemDao.deleteBySource("MEAL", plan.id)
            return
        }
        val byDate = existing.associateBy { it.date }
        val names = DayNames.decode(plan.dayNames)
        val daySections = DayNames.decode(plan.daySections)
        val kind = MealKind.fromName(plan.kind)
        val keptDates = HashSet<String>()

        names.forEachIndexed { i, raw ->
            val n = raw.trim()
            val date = dateForWeekDay(plan.weekStart, i)
            if (i < 7 && n.isNotBlank() && date != null) {
                keptDates.add(date)
                // Per-day section overrides the card default when present.
                val secName = daySections.getOrNull(i)?.takeIf { it.isNotBlank() } ?: plan.section
                val section = DaySection.fromName(secName)
                val title = "${kind.label} · $n"
                val prior = byDate[date]
                if (prior != null) {
                    // Keep everything the user owns; refresh only plan-derived fields.
                    itemDao.update(prior.copy(
                        title = title,
                        startMinute = prior.pinnedMinute ?: section.defaultMinute,
                        sectionOverride = secName))
                } else {
                    itemDao.upsert(PlannerItem(
                        title = title,
                        type = "ROUTINE", tagId = mealsTagId(),
                        startMinute = section.defaultMinute,
                        durationMinutes = 30,
                        date = date, recurrence = RecurrencePreset.NONE.name,
                        sectionOverride = secName, sourceType = "MEAL", sourceId = plan.id
                    ))
                }
            }
        }
        // Days the plan no longer covers (a name was cleared) lose their item.
        existing.filter { it.date !in keptDates }.forEach { itemDao.delete(it) }
    }

    suspend fun saveReminder(r: BigReminder) = reminderDao.upsert(r)
    suspend fun updateReminder(r: BigReminder) = reminderDao.update(r)
    suspend fun deleteReminder(r: BigReminder) = reminderDao.delete(r)

    // ── Presets ──
    fun presets(): Flow<List<WeekPreset>> = presetDao.observeAll()

    // ── To-Do tabs ──
    // ── To-Do groups ──
    fun todoGroups(): Flow<List<TodoGroup>> = todoGroupDao.observeAll()
    suspend fun saveTodoGroup(group: TodoGroup): Long = todoGroupDao.upsert(group)
    /** Ungroup: move items out to the normal (ungrouped) list, then delete the group. */
    suspend fun deleteTodoGroup(group: TodoGroup) {
        itemDao.getAll().filter { it.groupId == group.id }
            .forEach { itemDao.update(it.copy(groupId = null)) }
        todoGroupDao.delete(group)
    }
    /** Delete the group AND all items inside it. */
    suspend fun deleteTodoGroupWithItems(group: TodoGroup) {
        itemDao.getAll().filter { it.groupId == group.id }.forEach { itemDao.delete(it) }
        todoGroupDao.delete(group)
    }
    suspend fun assignToGroup(itemIds: List<Long>, groupId: Long?) {
        val all = itemDao.getAll().associateBy { it.id }
        itemIds.forEach { id -> all[id]?.let { itemDao.update(it.copy(groupId = groupId)) } }
    }

    fun todoTabs(): Flow<List<TodoTab>> = todoTabDao.observeAll()
    suspend fun saveTodoTab(tab: TodoTab): Long = todoTabDao.upsert(tab)
    suspend fun setTabPinned(tab: TodoTab, pinned: Boolean) =
        todoTabDao.upsert(tab.copy(pinned = pinned))
    suspend fun setNotePinned(note: com.routineplanner.app.data.entity.NoteEntity, pinned: Boolean) =
        noteDao.update(note.copy(pinned = pinned))

    /** Moves every item from one tab into another, then deletes the source tab. */
    suspend fun mergeTodoTabs(fromId: Long, intoId: Long?) {
        // Move the tab's GROUPS across as well as its items. Previously only the
        // items moved; their groups stayed pointing at the deleted tab, so grouped
        // tasks landed in the target tab carrying a groupId that tab doesn't know
        // about — and since the list renders grouped and ungrouped items
        // separately, they showed up in NEITHER. They silently disappeared.
        todoGroupDao.getAll().filter { it.tabId == fromId }
            .forEach { todoGroupDao.upsert(it.copy(tabId = intoId)) }
        itemDao.getAll().filter { it.todoTabId == fromId }
            .forEach { itemDao.update(it.copy(todoTabId = intoId)) }
        todoTabDao.getAll().firstOrNull { it.id == fromId }?.let { todoTabDao.delete(it) }
    }
    suspend fun deleteTodoTab(tab: TodoTab) {
        // Move its items back to the default tab, then delete the tab.
        //
        // The groups belonging to this tab must go too, and their items must be
        // UNGROUPED. Previously the TodoGroup rows were left behind and the items
        // kept their groupId — so they landed on the default tab pointing at a
        // group that isn't in that tab's group list. The list renders grouped and
        // ungrouped items separately (ungrouped = groupId == null, groups filtered
        // by tab), so those tasks appeared in NEITHER. They silently vanished.
        val doomedGroups = todoGroupDao.getAll().filter { it.tabId == tab.id }
        val doomedIds = doomedGroups.map { it.id }.toSet()
        itemDao.getAll().filter { it.todoTabId == tab.id || it.groupId in doomedIds }
            .forEach {
                itemDao.update(it.copy(
                    todoTabId = if (it.todoTabId == tab.id) null else it.todoTabId,
                    groupId = if (it.groupId in doomedIds) null else it.groupId))
            }
        doomedGroups.forEach { todoGroupDao.delete(it) }
        todoTabDao.delete(tab)
    }

    suspend fun saveCurrentAsPreset(name: String, week: String) {
        ensureWeek(week)
        val snap = PlannerSnapshot(cardioDao.getWeek(week), strengthDao.getWeek(week), mealDao.getWeek(week))
        presetDao.upsert(WeekPreset(name = name.trim(),
            payload = PresetCodec.encode(snap), createdAt = DateUtil.todayIso()))
    }

    /** Apply a preset to ONE specific week (clears that week, writes preset). */
    suspend fun applyPreset(preset: WeekPreset, week: String) {
        ensureWeek(week)
        val snap = PresetCodec.decode(preset.payload)
        snap.cardio.forEach { c ->
            val existing = cardioDao.getByDay(week, c.dayIndex)
            saveCardio((existing ?: CardioPlan(weekStart = week, dayIndex = c.dayIndex)).copy(
                weekStart = week, machine = c.machine, measureByDistance = c.measureByDistance,
                distanceKm = c.distanceKm, durationMinutes = c.durationMinutes,
                intensity = c.intensity, section = c.section, enabled = c.enabled))
        }
        snap.strength.forEach { s ->
            val existing = strengthDao.getByDay(week, s.dayIndex)
            saveStrength((existing ?: StrengthPlan(weekStart = week, dayIndex = s.dayIndex)).copy(
                weekStart = week, workout = s.workout, section = s.section, enabled = s.enabled))
        }
        snap.meals.forEach { m ->
            val existing = mealDao.getByKind(week, m.kind)
            if (existing != null) saveMeal(existing.copy(
                weekStart = week, dayNames = m.dayNames, section = m.section, enabled = m.enabled))
            else saveMeal(m.copy(id = 0, weekStart = week))
        }
    }

    suspend fun deletePreset(preset: WeekPreset) = presetDao.delete(preset)

    // ── External (Google) events persistence ──
    /** Replace the stored synced events, preserving the 'notified' flag for any
     *  event id that still exists, so already-notified events aren't repeated. */
    suspend fun persistExternalEvents(events: List<com.routineplanner.app.data.entity.ExternalEventEntity>) {
        val prevNotified = externalEventDao.getAll().filter { it.notified }.map { it.id }.toSet()
        externalEventDao.clear()
        externalEventDao.upsertAll(events.map {
            if (it.id in prevNotified) it.copy(notified = true) else it
        })
    }
    suspend fun externalEventsForDate(isoDate: String) = externalEventDao.getForDate(isoDate)
    suspend fun markExternalNotified(id: String) = externalEventDao.markNotified(id)

    // ── Notes ──
    fun notes(): Flow<List<com.routineplanner.app.data.entity.NoteEntity>> = noteDao.observeAll()
    suspend fun saveNote(note: com.routineplanner.app.data.entity.NoteEntity): Long =
        noteDao.upsert(note.copy(updatedAt = System.currentTimeMillis()))
    /** Soft delete → trash. Notes stay until the trash is emptied manually. */
    suspend fun deleteNote(note: com.routineplanner.app.data.entity.NoteEntity) =
        noteDao.update(note.copy(deletedAt = System.currentTimeMillis()))
    suspend fun restoreNote(note: com.routineplanner.app.data.entity.NoteEntity) =
        noteDao.update(note.copy(deletedAt = null))
    suspend fun emptyNoteTrash() = noteDao.purgeDeleted()

    // ── Habit marks ──
    fun habitMarks(): Flow<List<com.routineplanner.app.data.entity.HabitMark>> = habitMarkDao.observeAll()
    suspend fun setHabitMark(key: String, date: String, status: String) =
        habitMarkDao.upsert(com.routineplanner.app.data.entity.HabitMark(key, date, status))
    suspend fun clearHabitMark(key: String, date: String) = habitMarkDao.clear(key, date)

    // ── Per-habit reminders ──
    fun habitReminders(): Flow<List<com.routineplanner.app.data.entity.HabitReminder>> =
        habitReminderDao.observeAll()
    suspend fun habitRemindersOnce() = habitReminderDao.getAllOnce()
    suspend fun setHabitReminder(key: String, minuteOfDay: Int) =
        habitReminderDao.upsert(com.routineplanner.app.data.entity.HabitReminder(key, minuteOfDay))
    suspend fun clearHabitReminder(key: String) = habitReminderDao.clear(key)

    // ── Work time tracking ──
    fun workSessions() = workSessionDao.observeAll()
    fun workBreaks() = workBreakDao.observeAll()
    fun trackTasks() = trackTaskDao.observeAll()
    fun taskEntries() = taskEntryDao.observeAll()
    fun postureEvents() = postureEventDao.observeAll()
    suspend fun openSession() = workSessionDao.open()
    suspend fun openBreak() = workBreakDao.open()
    suspend fun openTaskEntry() = taskEntryDao.open()

    suspend fun startWork(dateIso: String, now: Long): Long =
        workSessionDao.upsert(com.routineplanner.app.data.entity.WorkSession(
            date = dateIso, startMillis = now))
    /** Ends the session AND anything still open inside it (break, task stint). */
    suspend fun endWork(sessionId: Long, endMillis: Long) {
        workBreakDao.open()?.takeIf { it.sessionId == sessionId }
            ?.let { workBreakDao.update(it.copy(endMillis = endMillis)) }
        taskEntryDao.open()?.let { taskEntryDao.update(it.copy(endMillis = endMillis)) }
        sessionsOnce().firstOrNull { it.id == sessionId }
            ?.let { workSessionDao.update(it.copy(endMillis = endMillis)) }
    }
    suspend fun sessionsOnce(): List<com.routineplanner.app.data.entity.WorkSession> =
        workSessionDao.observeAll().first()
    suspend fun startBreak(sessionId: Long, type: String, now: Long): Long =
        workBreakDao.upsert(com.routineplanner.app.data.entity.WorkBreak(
            sessionId = sessionId, type = type, startMillis = now))
    suspend fun endBreak(b: com.routineplanner.app.data.entity.WorkBreak, now: Long) =
        workBreakDao.update(b.copy(endMillis = now))
    suspend fun addTrackTask(name: String): Long =
        trackTaskDao.upsert(com.routineplanner.app.data.entity.TrackTask(name = name))
    suspend fun archiveTrackTask(t: com.routineplanner.app.data.entity.TrackTask) =
        trackTaskDao.update(t.copy(archived = true))
    suspend fun renameTrackTask(t: com.routineplanner.app.data.entity.TrackTask, name: String) =
        trackTaskDao.update(t.copy(name = name))
    /** Deletes a task and every stint logged against it. */
    suspend fun deleteTrackTask(t: com.routineplanner.app.data.entity.TrackTask) {
        taskEntryDao.observeAll().first().filter { it.taskId == t.id }
            .forEach { taskEntryDao.delete(it) }
        trackTaskDao.delete(t)
    }
    /** Reset a day: wipes its sessions, breaks, posture and task stints. */
    suspend fun resetDay(dateIso: String) {
        val sessions = sessionsOnce().filter { it.date == dateIso }
        val entries = taskEntryDao.observeAll().first()
        sessions.forEach { sess ->
            // Same bound as deleteWorkSession: an open session must not claim
            // stints that belong to a later one.
            val bound = sess.endMillis ?: System.currentTimeMillis()
            entries.filter { it.sessionId == sess.id ||
                (it.sessionId == null && it.startMillis in sess.startMillis..bound) }
                .forEach { taskEntryDao.delete(it) }
            deleteWorkSession(sess)
        }
    }
    /** Starts a stint on [taskId], stopping any other running stint first. */
    suspend fun startTaskEntry(taskId: Long, sessionId: Long?, now: Long): Long {
        taskEntryDao.open()?.let { taskEntryDao.update(it.copy(endMillis = now)) }
        return taskEntryDao.upsert(com.routineplanner.app.data.entity.TaskEntry(
            taskId = taskId, sessionId = sessionId, startMillis = now))
    }
    suspend fun stopTaskEntry(now: Long) {
        taskEntryDao.open()?.let { taskEntryDao.update(it.copy(endMillis = now)) }
    }
    suspend fun logPosture(sessionId: Long, standing: Boolean, now: Long) =
        postureEventDao.upsert(com.routineplanner.app.data.entity.PostureEvent(
            sessionId = sessionId, millis = now, standing = standing))

    // Editing (feature B) + stale-session guard (feature A)
    suspend fun updateWorkSession(s: com.routineplanner.app.data.entity.WorkSession) =
        workSessionDao.update(s)
    suspend fun deleteWorkSession(s: com.routineplanner.app.data.entity.WorkSession) {
        workBreakDao.deleteForSession(s.id)
        postureEventDao.deleteForSession(s.id)
        // Task stints logged against this session would otherwise be orphaned and
        // keep counting toward task totals forever. For an OPEN session, bound the
        // sweep at "now" rather than Long.MAX_VALUE: the latter would also claim
        // (and delete) stints belonging to any LATER session.
        val bound = s.endMillis ?: System.currentTimeMillis()
        taskEntryDao.observeAll().first()
            .filter { it.sessionId == s.id ||
                (it.sessionId == null && it.startMillis in s.startMillis..bound) }
            .forEach { taskEntryDao.delete(it) }
        workSessionDao.delete(s)
    }
    // ── Undo support: re-insert a previously deleted row, id and all. ──
    suspend fun restoreWorkSession(s: com.routineplanner.app.data.entity.WorkSession) =
        workSessionDao.upsert(s)
    suspend fun restoreWorkBreak(b: com.routineplanner.app.data.entity.WorkBreak) =
        workBreakDao.upsert(b)
    suspend fun restorePostureEvent(p: com.routineplanner.app.data.entity.PostureEvent) =
        postureEventDao.upsert(p)
    suspend fun restoreTaskEntry(e: com.routineplanner.app.data.entity.TaskEntry) =
        taskEntryDao.upsert(e)
    suspend fun restoreTrackTask(t: com.routineplanner.app.data.entity.TrackTask) =
        trackTaskDao.upsert(t)

    suspend fun updateWorkBreak(b: com.routineplanner.app.data.entity.WorkBreak) =
        workBreakDao.update(b)
    suspend fun deleteWorkBreak(b: com.routineplanner.app.data.entity.WorkBreak) =
        workBreakDao.delete(b)

    private fun trimF(f: Float): String =
        if (f == f.toLong().toFloat()) f.toLong().toString() else "%.1f".format(f)
}
