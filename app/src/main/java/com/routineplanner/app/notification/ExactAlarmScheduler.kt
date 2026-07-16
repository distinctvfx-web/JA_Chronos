package com.routineplanner.app.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Schedules exact-time notifications via [AlarmManager]. Used for timed items
 * (reminders, timed routines) so the alert fires at the precise minute, instead
 * of relying on the periodic background sweep.
 *
 * On Android 12+ exact alarms need the SCHEDULE_EXACT_ALARM/USE_EXACT_ALARM
 * permission; if it isn't granted we fall back to an inexact alarm so the user
 * still gets the notification (just not to-the-minute).
 */
/**
 * The alarm request-id spaces, in ONE place.
 *
 * These are duplicated nowhere else: the ViewModel schedules with them and the
 * BootReceiver re-schedules with them, and if the two ever disagreed the app
 * would cancel one id while an alarm sat on another — silently duplicated or
 * orphaned notifications.
 *
 * Ranges (all mutually exclusive; verified against the notification id spaces):
 *   items   1,000,000 .. 4,639,999   (28 slots per item: 7 days x 4 offsets)
 *   habits    700,000 ..   840,000   (7 slots per habit key)
 *   nudges    810,000 ..   810,120   (the work-nudge series)
 *   gcal    5,000,000 .. 9,194,303
 */
object AlarmIds {
    fun item(itemId: Long, day: Int, offsetIndex: Int): Int {
        val slot = (itemId % 130_000L).toInt()
        return 1_000_000 + slot * 28 + (day.coerceIn(0, 6) * 4) + offsetIndex.coerceIn(0, 3)
    }

    fun habit(habitKey: String, day: Int): Int =
        700_000 + (kotlin.math.abs(habitKey.hashCode()) % 20_000) * 7 + day.coerceIn(0, 6)

    fun gcal(eventId: String): Int =
        5_000_000 + (kotlin.math.abs(eventId.hashCode()) % 4_194_304)
}

object ExactAlarmScheduler {

    fun schedule(
        context: Context,
        requestId: Int,
        triggerAtMillis: Long,
        title: String,
        body: String,
        channel: String = Notifier.CHANNEL_REMINDERS,
        completeItemId: Long? = null,
        linkType: String? = null,
        linkUri: String? = null,
        linkLabel: String? = null,
        /** Work-nudge kind (see PendingNudges); coalesces into one tray card. */
        nudgeKind: String? = null,
        nudgeDetail: String? = null
    ) {
        if (triggerAtMillis <= System.currentTimeMillis()) return
        val mgr = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(AlarmReceiver.EXTRA_TITLE, title)
            putExtra(AlarmReceiver.EXTRA_BODY, body)
            putExtra(AlarmReceiver.EXTRA_CHANNEL, channel)
            putExtra(AlarmReceiver.EXTRA_ID, requestId)
            if (completeItemId != null) putExtra(AlarmReceiver.EXTRA_COMPLETE_ITEM_ID, completeItemId)
            linkType?.let { putExtra(AlarmReceiver.EXTRA_LINK_TYPE, it) }
            linkUri?.let { putExtra(AlarmReceiver.EXTRA_LINK_URI, it) }
            linkLabel?.let { putExtra(AlarmReceiver.EXTRA_LINK_LABEL, it) }
            putExtra(AlarmReceiver.EXTRA_NUDGE_KIND, nudgeKind)
            putExtra(AlarmReceiver.EXTRA_NUDGE_DETAIL, nudgeDetail)
        }
        val pending = PendingIntent.getBroadcast(
            context, requestId, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            mgr.canScheduleExactAlarms() else true
        runCatching {
            if (canExact) {
                mgr.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            } else {
                mgr.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            }
        }
    }

    fun cancel(context: Context, requestId: Int) {
        val mgr = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, AlarmReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context, requestId, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE
        )
        if (pending != null) mgr.cancel(pending)
    }
}
