package com.routineplanner.app.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Weekly nudge to plan the week: fires Sunday afternoon (3pm) with a
 * notification whose tap / "Plan now" action opens the planner. Re-arms itself
 * for the following Sunday each time it fires.
 */
object PlanningReminder {
    private const val REQUEST_ID = 778001

    fun scheduleNext(context: Context) {
        val mgr = context.getSystemService(AlarmManager::class.java) ?: return
        val now = LocalDateTime.now()
        var next = now.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
            .with(LocalTime.of(15, 0))
        if (!next.isAfter(now)) {
            next = now.with(TemporalAdjusters.next(DayOfWeek.SUNDAY)).with(LocalTime.of(15, 0))
        }
        val triggerAt = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(AlarmReceiver.EXTRA_TITLE, "Are you ready to plan your week?")
            putExtra(AlarmReceiver.EXTRA_BODY, "Take a few minutes to set up the week ahead.")
            putExtra(AlarmReceiver.EXTRA_CHANNEL, Notifier.CHANNEL_PLANNING)
            putExtra(AlarmReceiver.EXTRA_ID, REQUEST_ID)
            putExtra(AlarmReceiver.EXTRA_OPEN_PLANNER, true)
        }
        val pending = PendingIntent.getBroadcast(
            context, REQUEST_ID, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            mgr.canScheduleExactAlarms() else true
        runCatching {
            if (canExact) mgr.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            else mgr.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }
    }
}
