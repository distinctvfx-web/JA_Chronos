package com.routineplanner.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.routineplanner.app.data.AppDatabase
import com.routineplanner.app.data.HabitsEngine
import com.routineplanner.app.data.RecurrenceEngine
import com.routineplanner.app.data.RecurrencePreset
import com.routineplanner.app.data.RecurrenceUnit
import com.routineplanner.app.data.ReminderOffset
import com.routineplanner.app.data.SettingsStore
import com.routineplanner.app.data.entity.PlannerItem
import com.routineplanner.app.util.DateUtil
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Re-arms every exact alarm after a reboot.
 *
 * Android clears ALL AlarmManager alarms when the device restarts. Chronos only
 * re-scheduled them from the ViewModel's init — i.e. when the app is next
 * OPENED. So a user who rebooted at 11pm and didn't open the app until morning
 * received NO reminders in between, including the ones they'd set for 7am. For a
 * reminder app that's a fundamental reliability failure, and it's silent: nothing
 * appears broken, the notification simply never arrives.
 *
 * Deliberately mirrors the ViewModel's scheduling logic rather than reusing it,
 * because a broadcast receiver has no ViewModel and must not build one.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        // Every one of these invalidates the alarms we've already set:
        //  - BOOT_COMPLETED / LOCKED_BOOT_COMPLETED: Android clears all alarms.
        //  - MY_PACKAGE_REPLACED: an app update drops them too.
        //  - TIMEZONE_CHANGED / TIME_SET: alarms are absolute epoch times, so a DST
        //    shift or a flight makes every one of them fire at the WRONG local
        //    time (an hour early after the clocks change; hours out after travel)
        //    until the app next happens to be opened.
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != Intent.ACTION_TIMEZONE_CHANGED &&
            action != Intent.ACTION_TIME_CHANGED
        ) return

        // After a BOOT the alarms are already gone. After a TIME/TIMEZONE change
        // they are NOT — they're armed at the wrong moment. Re-scheduling replaces
        // an alarm only when the new time is still in the future; one whose new
        // time has already passed (DST moved it backwards) is skipped by the
        // scheduler's guard and the STALE alarm survives, firing at the old time.
        // So a time change needs an explicit cancel pass first.
        val timeChanged = action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_TIME_CHANGED

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Notifier.ensureChannels(context)
                val db = AppDatabase.get(context)
                val items = db.plannerItemDao().getAll()

                if (timeChanged) cancelAllOurAlarms(context, db, items)

                rescheduleItemReminders(context, items)
                rescheduleHabitReminders(context, db, items)
                rescheduleGcalAlarms(context, db)
                restoreWorkTracking(context, db)
                // The weekly "plan your week" nudge is an alarm too — it re-arms
                // itself each time it FIRES, but a reboot wipes it before it ever
                // gets the chance, and nothing else re-created it.
                PlanningReminder.scheduleNext(context)
            } catch (_: Exception) {
                // A failure here must never crash the boot broadcast.
            } finally {
                pending.finish()
            }
        }
    }

    /** Clears every alarm we own, so a time change can't leave stale ones armed. */
    private suspend fun cancelAllOurAlarms(
        context: Context,
        db: AppDatabase,
        items: List<PlannerItem>
    ) {
        items.forEach { item ->
            if (item.reminderOffsets.isBlank()) return@forEach
            val n = ReminderOffset.parseList(item.reminderOffsets).take(4).size
            for (d in 0..6) for (i in 0 until n) {
                ExactAlarmScheduler.cancel(context, AlarmIds.item(item.id, d, i))
            }
        }
        db.habitReminderDao().getAllOnce().forEach { r ->
            for (d in 0..6) ExactAlarmScheduler.cancel(context, AlarmIds.habit(r.habitKey, d))
        }
        db.externalEventDao().getAll().forEach { ev ->
            ExactAlarmScheduler.cancel(context, AlarmIds.gcal(ev.id))
        }
        // Work nudges are rebuilt from scratch by restoreWorkTracking.
        TrackNudger.cancelAll(context)
    }

    // ── Item reminders (mirrors PlannerViewModel.scheduleItemReminders) ──

    private fun rescheduleItemReminders(context: Context, items: List<PlannerItem>) {
        val now = LocalDateTime.now()
        val zone = ZoneId.systemDefault()
        val today = DateUtil.today()

        items.forEach { item ->
            val startMin = item.startMinute ?: return@forEach
            if (item.reminderOffsets.isBlank()) return@forEach
            val offsets = ReminderOffset.parseList(item.reminderOffsets).take(4)
            if (offsets.isEmpty()) return@forEach

            for (d in 0..6) {
                val date = today.plusDays(d.toLong())
                if (!occursOn(item, date)) continue
                if (isCompleteOn(item, date)) continue

                val start = date.atTime(startMin / 60, startMin % 60)
                offsets.forEachIndexed { i, off ->
                    val fireAt = start.minusMinutes(off.totalMinutes().toLong())
                    if (fireAt.isBefore(now)) return@forEachIndexed
                    val trigger = fireAt.atZone(zone).toInstant().toEpochMilli()
                    ExactAlarmScheduler.schedule(
                        context,
                        AlarmIds.item(item.id, d, i),
                        trigger,
                        item.title.ifBlank { "Task" },
                        "Starts at " + com.routineplanner.app.util.TimeUtil.label(startMin),
                        completeItemId = item.id,
                        linkType = item.linkType,
                        linkUri = item.linkUri,
                        linkLabel = item.linkLabel)
                }
            }
        }
    }

    // ── Per-habit reminders ──

    private suspend fun rescheduleHabitReminders(
        context: Context,
        db: AppDatabase,
        items: List<PlannerItem>
    ) {
        val reminders = db.habitReminderDao().getAllOnce()
        if (reminders.isEmpty()) return

        val settings = SettingsStore(context)
        val pause = settings.habitPause.first().split(",")
        val pauseStart = pause.getOrNull(0)?.let { DateUtil.parseOrNull(it) }
        val pauseEnd = pause.getOrNull(1)?.let { DateUtil.parseOrNull(it) }

        val today = DateUtil.today()
        val cardioDates = db.cardioDao().getAll().filter { it.enabled }
            .mapNotNull { p ->
                DateUtil.parseOrNull(p.weekStart)?.plusDays(p.dayIndex.toLong())
            }.map { DateUtil.format(it) }.toSet()
        val strengthDates = db.strengthDao().getAll().filter { it.enabled }
            .mapNotNull { p ->
                DateUtil.parseOrNull(p.weekStart)?.plusDays(p.dayIndex.toLong())
            }.map { DateUtil.format(it) }.toSet()

        reminders.forEach { r ->

            val linkedItem = r.habitKey.substringAfter(":", "").toLongOrNull()
                ?.let { id -> items.firstOrNull { it.id == id } }
            val name = when (r.habitKey) {
                HabitsEngine.KEY_CARDIO -> "Cardio"
                HabitsEngine.KEY_STRENGTH -> "Strength"
                else -> linkedItem?.title?.ifBlank { "Habit" } ?: return@forEach
            }
            for (d in 0..6) {
                val date = today.plusDays(d.toLong())
                if (pauseStart != null && pauseEnd != null &&
                    !date.isBefore(pauseStart) && !date.isAfter(pauseEnd)
                ) continue
                val scheduled = when (r.habitKey) {
                    HabitsEngine.KEY_CARDIO -> cardioDates.contains(DateUtil.format(date))
                    HabitsEngine.KEY_STRENGTH -> strengthDates.contains(DateUtil.format(date))
                    else -> linkedItem != null && occursOn(linkedItem, date)
                }
                if (!scheduled) continue
                val trigger = date.atTime(r.minuteOfDay / 60, r.minuteOfDay % 60)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                ExactAlarmScheduler.schedule(
                    context, AlarmIds.habit(r.habitKey, d), trigger,
                    "Habit: $name", "Time for $name — keep the chain going.",
                    completeItemId = linkedItem?.id)
            }
        }
    }

    // ── Google Calendar lead alarms ──

    /**
     * Re-armed from the CACHED events table rather than the network: a broadcast
     * receiver can't reliably do an OAuth'd fetch, and the events are already
     * persisted for exactly this reason. Without this, calendar reminders stayed
     * dead after a reboot until the next in-app sync.
     */
    private suspend fun rescheduleGcalAlarms(context: Context, db: AppDatabase) {
        val settings = SettingsStore(context)
        if (!settings.gcalNotifications.first()) return
        val lead = settings.gcalLeadMinutes.first()

        val now = LocalDateTime.now()
        val horizon = now.plusDays(7)
        val zone = ZoneId.systemDefault()

        db.externalEventDao().getAll().forEach { ev ->
            val startMin = ev.startMinute ?: return@forEach     // skip all-day
            val date = DateUtil.parseOrNull(ev.date) ?: return@forEach
            val start = date.atTime(startMin / 60, startMin % 60)
            if (start.isBefore(now) || start.isAfter(horizon)) return@forEach
            val fireAt = start.minusMinutes(lead.toLong())
            if (fireAt.isBefore(now)) return@forEach
            ExactAlarmScheduler.schedule(
                context, AlarmIds.gcal(ev.id), fireAt.atZone(zone).toInstant().toEpochMilli(),
                ev.title, "Starts soon · ${ev.source}")
        }
    }

    // ── Work tracking ──

    private suspend fun restoreWorkTracking(context: Context, db: AppDatabase) {
        val session = db.workSessionDao().open() ?: return
        val onBreak = db.workBreakDao().open() != null
        // The ongoing notification is cleared by the reboot too.
        Notifier.notifyTracking(context, session.startMillis, onBreak = onBreak)
        if (!onBreak) {
            val prefs = SettingsStore(context).trackPrefs.first()
            val standing = db.postureEventDao().observeAll().first()
                .lastOrNull { it.sessionId == session.id }?.standing ?: false
            TrackNudger.schedule(context, prefs, System.currentTimeMillis(), standing)
        }
    }

    // ── Local copies of the recurrence/completion checks (no repository here) ──

    private fun occursOn(item: PlannerItem, date: LocalDate): Boolean {
        val preset = RecurrencePreset.fromName(item.recurrence)
        if (item.excludedDates.isNotEmpty() &&
            item.excludedDates.split(",").contains(DateUtil.format(date))
        ) return false
        val anchor = DateUtil.parseOrNull(item.anchorDate ?: item.date)
        return RecurrenceEngine.occursOn(
            date, anchor, preset,
            item.customUnit?.let { runCatching { RecurrenceUnit.valueOf(it) }.getOrNull() },
            item.customInterval, item.weekdayMask)
    }

    private fun isCompleteOn(item: PlannerItem, date: LocalDate): Boolean {
        val preset = RecurrencePreset.fromName(item.recurrence)
        if (preset == RecurrencePreset.NONE) return item.completed
        if (item.completedDates.isEmpty()) return false
        return item.completedDates.split(",").contains(DateUtil.format(date))
    }
}
