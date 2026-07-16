package com.routineplanner.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.routineplanner.app.data.AppDatabase
import com.routineplanner.app.util.DateUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Marks a task complete (for today) straight from its notification's "Complete"
 * action, then dismisses the notification. Uses a goAsync() window so the DB
 * write finishes even though we're in a BroadcastReceiver.
 */
class CompleteActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val itemId = intent.getLongExtra(EXTRA_ITEM_ID, -1L)
        val reminderId = intent.getLongExtra(EXTRA_REMINDER_ID, -1L)
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
        // Which button was pressed: complete (default), delete, or defer.
        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_COMPLETE
        if (itemId < 0 && reminderId < 0) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.get(context)
                // Delete / defer act on the underlying item and skip the tick path.
                if (itemId >= 0 && mode != MODE_COMPLETE) {
                    val item = db.plannerItemDao().getById(itemId)
                    if (item != null) {
                        if (mode == MODE_DELETE) db.plannerItemDao().delete(item)
                        else {   // MODE_TOMORROW: push it, and COUNT the push
                            val defers = (item.notifiedKey.substringAfter("defer:", "")
                                .substringBefore(";").toIntOrNull() ?: 0) + 1
                            val preset = com.routineplanner.app.data.RecurrencePreset
                                .fromName(item.recurrence)
                            if (preset == com.routineplanner.app.data.RecurrencePreset.NONE) {
                                val base = DateUtil.parseOrNull(item.date) ?: DateUtil.today()
                                val next = maxOf(base, DateUtil.today()).plusDays(1)
                                db.plannerItemDao().update(item.copy(
                                    date = DateUtil.format(next), notifiedKey = "defer:$defers"))
                            } else {
                                // Recurring: rewriting `date` does nothing (the rule
                                // drives the schedule). Exclude THIS occurrence.
                                val todayIso = DateUtil.format(DateUtil.today())
                                val ex = item.excludedDates.split(",")
                                    .filter { it.isNotBlank() }.toMutableSet()
                                ex.add(todayIso)
                                db.plannerItemDao().update(item.copy(
                                    excludedDates = ex.joinToString(","),
                                    notifiedKey = "defer:$defers"))
                            }
                        }
                    }
                    if (notifId >= 0) NotificationManagerCompat.from(context).cancel(notifId)
                    return@launch
                }
                if (itemId >= 0) {
                    val item = db.plannerItemDao().getById(itemId)
                    if (item != null) {
                        val preset = com.routineplanner.app.data.RecurrencePreset.fromName(item.recurrence)
                        if (preset == com.routineplanner.app.data.RecurrencePreset.NONE) {
                            db.plannerItemDao().update(item.copy(completed = true))
                        } else {
                            val iso = DateUtil.format(DateUtil.today())
                            val set = item.completedDates.split(",").filter { it.isNotBlank() }.toMutableSet()
                            set.add(iso)
                            db.plannerItemDao().update(item.copy(completedDates = set.joinToString(",")))
                        }
                    }
                }
                if (reminderId >= 0) {
                    val r = db.bigReminderDao().getAll().firstOrNull { it.id == reminderId }
                    if (r != null) {
                        if (r.recurrenceMonths > 0) {
                            // A RECURRING reminder (WoF, rego, 6-month service) must
                            // roll forward to its next due date. Marking it merely
                            // "completed" here killed it permanently — the in-app
                            // path offers the next date, but completing from the
                            // notification silently ended the series.
                            val due = DateUtil.parseOrNull(r.dueDate) ?: DateUtil.today()
                            val next = due.plusMonths(r.recurrenceMonths.toLong())
                            db.bigReminderDao().update(r.copy(
                                dueDate = DateUtil.format(next),
                                completed = false,
                                // Clear the fired-guard so the new occurrence can notify.
                                notifiedKey = ""))
                        } else {
                            db.bigReminderDao().update(r.copy(completed = true))
                        }
                    }
                }
                if (notifId >= 0) NotificationManagerCompat.from(context).cancel(notifId)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_COMPLETE = "complete"
        const val MODE_DELETE = "delete"
        const val MODE_TOMORROW = "tomorrow"
        const val EXTRA_ITEM_ID = "complete_item_id"
        const val EXTRA_REMINDER_ID = "complete_reminder_id"
        const val EXTRA_NOTIF_ID = "complete_notif_id"
    }
}
