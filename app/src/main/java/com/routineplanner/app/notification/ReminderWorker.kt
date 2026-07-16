package com.routineplanner.app.notification

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.first
import com.routineplanner.app.data.AppDatabase
import com.routineplanner.app.data.ReminderOffset
import com.routineplanner.app.util.DateUtil
import com.routineplanner.app.util.TimeUtil
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Daily check: fires lead-time notifications for big reminders, and overdue
 * notifications for routine items flagged remindOverdue. Recurring big reminders
 * roll forward after their date passes.
 */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val db = AppDatabase.get(applicationContext)
        val today = DateUtil.today()

        val reminderDao = db.bigReminderDao()
        reminderDao.getAll().forEach { r ->
            if (r.completed) return@forEach
            val due = DateUtil.parseOrNull(r.dueDate) ?: return@forEach
            val offsets = ReminderOffset.parseList(r.reminderOffsets)

            // Accumulate the fired keys LOCALLY. The old code wrote r.copy(...)
            // inside the loop using the captured `r`, so with two offsets due on
            // the same day the second write clobbered the first one's key — and
            // that reminder fired again the next day.
            var firedKeys = r.notifiedKey
            offsets.forEach { off ->
                val fireDate = due.minusDays((off.totalMinutes() / 1440L).coerceAtLeast(0))
                val key = "${r.dueDate}#${off.encode()}"
                if (!today.isBefore(fireDate) && !today.isAfter(due) && !firedKeys.contains(key)) {
                    val daysLeft = ChronoUnit.DAYS.between(today, due)
                    val costStr = r.cost?.let { " · $%.2f".format(it) } ?: ""
                    val whenStr = when { daysLeft > 0 -> "in $daysLeft day(s)"; daysLeft == 0L -> "today"; else -> "overdue" }
                    Notifier.notify(applicationContext, Notifier.CHANNEL_REMINDERS, (1000 + r.id).toInt(),
                        r.title, "Due $whenStr (${DateUtil.prettyDate(r.dueDate)})$costStr",
                        completeReminderId = r.id)
                    firedKeys += "|" + key
                }
            }
            if (firedKeys != r.notifiedKey) reminderDao.update(r.copy(notifiedKey = firedKeys))

            // Overdue recurring reminders used to roll forward SILENTLY: a WoF you
            // never did simply reappeared next year with no indication you'd missed
            // it. Nag first — only roll it on once it's clearly abandoned.
            if (r.recurrenceMonths > 0 && today.isAfter(due)) {
                val daysOverdue = ChronoUnit.DAYS.between(due, today)
                val overdueKey = "${r.dueDate}#OVERDUE"
                if (daysOverdue <= 14) {
                    if (!firedKeys.contains(overdueKey)) {
                        Notifier.notify(applicationContext, Notifier.CHANNEL_OVERDUE,
                            (1000 + r.id).toInt(), r.title,
                            "Was due ${DateUtil.prettyDate(r.dueDate)} — $daysOverdue day(s) ago.",
                            completeReminderId = r.id)
                        reminderDao.update(r.copy(notifiedKey = firedKeys + "|" + overdueKey))
                    }
                } else {
                    // Two weeks past due and still untouched: assume it lapsed and
                    // move to the next cycle so the reminder stays useful.
                    reminderDao.update(r.copy(
                        dueDate = DateUtil.format(due.plusMonths(r.recurrenceMonths.toLong())),
                        notifiedKey = ""))
                }
            }
        }

        // ── Overdue items: friendly, human nudges ──
        // Any dated, unchecked to-do/routine whose time has passed gets ONE tray
        // card (deduped by item id in Notifier) that says how late it is and
        // offers Complete / Tomorrow / Delete.
        val itemDao = db.plannerItemDao()
        val yesterday = today.minusDays(1)
        val nowMin = java.time.LocalTime.now().hour * 60 + java.time.LocalTime.now().minute
        itemDao.getAll().forEach { item ->
            if (item.completed || item.sectionOverride == "DAILY") return@forEach
            // Use the ORIGINAL due date: the launch-time auto-defer rewrites
            // `date` to today, so testing that would report nothing as overdue
            // (which is exactly what used to happen — this whole check was inert).
            // Don't nag about a task the user has already pushed to a FUTURE date —
            // they've said "not yet". (The original due date below still governs
            // how overdue it's reported once that date arrives, and the defer
            // count still escalates the wording.)
            val currentDate = DateUtil.parseOrNull(item.date)
            if (currentDate != null && currentDate.isAfter(today)) return@forEach

            val dueIso = item.notifiedKey.substringAfter("due:", "")
                .takeIf { it.isNotBlank() } ?: item.date
            val itemDate = DateUtil.parseOrNull(dueIso) ?: return@forEach
            // Completion must be checked against the OCCURRENCE being nagged about
            // (which may be in the past), not today — a recurring task ticked on
            // its own due date was still generating overdue nudges.
            val doneDates = item.completedDates.split(",")
            val overdueDate = if (itemDate.isBefore(today)) itemDate else today
            if (doneDates.contains(DateUtil.format(overdueDate))) return@forEach

            // How overdue is it? (dated in the past, or timed earlier today)
            val overdueMsg: String? = when {
                itemDate.isBefore(today) -> {
                    val days = java.time.temporal.ChronoUnit.DAYS.between(itemDate, today)
                    if (!item.remindOverdue && item.type == "ROUTINE") null
                    else if (days == 1L) "Was due yesterday and still isn't done."
                    else "Overdue by $days days."
                }
                itemDate == today && item.startMinute != null && item.startMinute!! < nowMin -> {
                    val late = nowMin - item.startMinute!!
                    if (late < 120) null            // give it two hours' grace
                    else if (late < 60 * 5) "About ${late / 60} hours overdue — reschedule for tomorrow?"
                    else "Scheduled for ${TimeUtil.label(item.startMinute!!)} and still open."
                }
                else -> null
            }
            if (overdueMsg != null) {
                // Smarter nagging: repeatedly deferring a task is information.
                // After a few pushes, stop pretending a fifth reminder will work
                // and ask the actual question.
                val defers = item.notifiedKey.substringAfter("defer:", "")
                    .substringBefore(";").toIntOrNull() ?: 0
                val body = when {
                    defers >= 5 ->
                        "You've pushed this $defers times. Is it really a task, or should it go?"
                    defers >= 3 ->
                        "Pushed $defers times already — schedule it properly, or drop it?"
                    else -> overdueMsg
                }
                Notifier.notify(applicationContext, Notifier.CHANNEL_OVERDUE,
                    (2000 + item.id).toInt(),
                    item.title.ifBlank { "Task" }, body,
                    linkType = item.linkType, linkUri = item.linkUri,
                    linkActionLabel = item.linkLabel?.let { "Open" },
                    completeItemId = item.id)
            }
        }
        // Habits scheduled today but not yet done → a single nudge in the evening
        // (after 18:00) so they can still tick it before the day's out.
        val hour = java.time.LocalTime.now().hour
        if (hour >= 18) {
            val track = com.routineplanner.app.data.SettingsStore(applicationContext)
                .trackWorkouts.first()
            val occurs: (com.routineplanner.app.data.entity.PlannerItem, LocalDate) -> Boolean = { it2, d ->
                val iso = DateUtil.format(d)
                if (it2.excludedDates.split(",").contains(iso)) false
                else com.routineplanner.app.data.RecurrenceEngine.occursOn(
                    d,
                    DateUtil.parseOrNull(it2.anchorDate ?: it2.date),
                    com.routineplanner.app.data.RecurrencePreset.fromName(it2.recurrence),
                    it2.customUnit?.let { u -> com.routineplanner.app.data.RecurrenceUnit.valueOf(u) },
                    it2.customInterval, it2.weekdayMask)
            }
            // Respect pause/holiday mode: paused days never nudge.
            val pauseParts = com.routineplanner.app.data.SettingsStore(applicationContext)
                .habitPause.first().split(",")
            val habits = com.routineplanner.app.data.HabitsEngine.build(
                itemDao.getAll(),
                db.cardioDao().getAll(),
                db.strengthDao().getAll(),
                db.habitMarkDao().getAllOnce(),
                track, today, occurs,
                pauseStart = pauseParts.getOrNull(0)?.let { DateUtil.parseOrNull(it) },
                pauseEnd = pauseParts.getOrNull(1)?.let { DateUtil.parseOrNull(it) })
            val pending = habits.filter { it.scheduledToday && !it.doneToday }
            if (pending.isNotEmpty()) {
                val names = pending.joinToString(", ") { it.name }
                Notifier.notify(applicationContext, Notifier.CHANNEL_OVERDUE, 4242,
                    "Habits to finish today",
                    if (pending.size == 1) "${pending[0].name} isn't done yet."
                    else "${pending.size} habits left: $names")
            }
        }
        // NOTE: Google Calendar event notifications are NOT sent from this daily
        // sweep — that fired every event at sweep time (e.g. 5:30am) regardless of
        // the event's actual time. They're scheduled as exact alarms at
        // (start − lead) by PlannerViewModel.scheduleGcalAlarms instead.
        return Result.success()
    }
}
