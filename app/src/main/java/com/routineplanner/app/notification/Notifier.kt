package com.routineplanner.app.notification

import kotlinx.coroutines.flow.first
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.routineplanner.app.MainActivity
import com.routineplanner.app.R

object Notifier {
    // Base channel names. The REAL channel id appends a suffix derived from the
    // chosen sound (see [suffix]): a channel's sound is immutable once created,
    // so changing it means publishing a NEW channel and retiring the old one.
    private const val BASE_REMINDERS = "reminders"
    private const val BASE_OVERDUE = "overdue"
    private const val BASE_PLANNING = "planning"
    private const val BASE_TRACK = "track"

    /** Stable, short suffix for the current sound choice. */
    private fun suffix(context: Context): String {
        val sound = com.routineplanner.app.data.SettingsStore.cachedSoundName(context)
        return when {
            sound.isBlank() -> "d"                                   // system default
            sound == SILENT -> "s"                                   // no sound
            else -> "c" + kotlin.math.abs(sound.hashCode()) % 100000 // custom
        }
    }

    const val SILENT = "silent"

    // Channel ids used by every notify() call — always sound-aware.
    fun channelReminders(context: Context) = BASE_REMINDERS + "_" + suffix(context)
    fun channelOverdue(context: Context) = BASE_OVERDUE + "_" + suffix(context)
    fun channelPlanning(context: Context) = BASE_PLANNING + "_" + suffix(context)
    fun channelTrack(context: Context) = BASE_TRACK + "_" + suffix(context)

    // Legacy constants kept so existing call sites still compile; they are
    // resolved to the live channel inside notify().
    const val CHANNEL_REMINDERS = BASE_REMINDERS
    const val CHANNEL_OVERDUE = BASE_OVERDUE
    const val CHANNEL_PLANNING = BASE_PLANNING
    const val CHANNEL_TRACK = BASE_TRACK

    /** Maps a base channel name to the live, sound-suffixed channel id. */
    fun liveChannel(context: Context, base: String): String = when (base) {
        BASE_OVERDUE -> channelOverdue(context)
        BASE_PLANNING -> channelPlanning(context)
        BASE_TRACK -> channelTrack(context)
        else -> channelReminders(context)
    }
    // Stable id spaces so repeat alerts about one item reuse its tray slot.
    private const val ITEM_NOTIF_BASE = 300000
    private const val REMINDER_NOTIF_BASE = 500000
    const val TRACK_NOTIF_ID = 810999
    const val EXTRA_OPEN_PLANNER = "open_planner"
    const val EXTRA_PLAN_NEXT_WEEK = "plan_next_week"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java)

        // Resolve the chosen sound. Empty = system default; "silent" = none.
        val chosen = com.routineplanner.app.data.SettingsStore.cachedSoundName(context)
        val soundUri: android.net.Uri? = when {
            chosen == SILENT -> null
            chosen.isBlank() -> android.media.RingtoneManager
                .getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
            else -> runCatching { android.net.Uri.parse(chosen) }.getOrNull()
        }
        val attrs = android.media.AudioAttributes.Builder()
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
            .build()

        fun channel(id: String, name: String, importance: Int, desc: String,
                    withSound: Boolean = true) =
            NotificationChannel(id, name, importance).apply {
                description = desc
                if (withSound) setSound(soundUri, attrs) else setSound(null, null)
            }

        mgr.createNotificationChannel(channel(channelReminders(context),
            "Big reminders", NotificationManager.IMPORTANCE_HIGH,
            "Upcoming mortgage, WoF, rego and similar dates"))
        mgr.createNotificationChannel(channel(channelOverdue(context),
            "Overdue tasks", NotificationManager.IMPORTANCE_DEFAULT,
            "Routine items you haven't checked off"))
        mgr.createNotificationChannel(channel(channelPlanning(context),
            "Weekly planning", NotificationManager.IMPORTANCE_DEFAULT,
            "A nudge to plan your week"))
        // The ongoing tracking card is always silent regardless of the choice.
        mgr.createNotificationChannel(channel(channelTrack(context),
            "Work tracking", NotificationManager.IMPORTANCE_LOW,
            "Ongoing while clocked in (elapsed + quick actions)", withSound = false))

        // Retire channels from previous sound choices, or the settings screen
        // fills up with dead duplicates.
        val live = setOf(channelReminders(context), channelOverdue(context),
            channelPlanning(context), channelTrack(context))
        val ours = listOf(BASE_REMINDERS, BASE_OVERDUE, BASE_PLANNING, BASE_TRACK)
        mgr.notificationChannels
            .filter { ch -> ours.any { ch.id == it || ch.id.startsWith(it + "_") } }
            .filter { it.id !in live }
            .forEach { mgr.deleteNotificationChannel(it.id) }
    }

    /**
     * Ongoing "clocked in" notification (feature C). Battery-friendly by design:
     * the live elapsed readout uses the system chronometer (rendered by SystemUI
     * with ZERO app wakeups) and the channel is silent. No foreground service.
     */
    fun notifyTracking(context: Context, startMillis: Long, onBreak: Boolean) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        // The channel generation may have changed (new sound) since last post.
        ensureChannels(context)
        val open = android.app.PendingIntent.getActivity(
            context, TRACK_NOTIF_ID,
            android.content.Intent(context, MainActivity::class.java).apply {
                flags = android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        fun action(act: String, req: Int): android.app.PendingIntent =
            android.app.PendingIntent.getBroadcast(
                context, req,
                android.content.Intent(context, TrackActionReceiver::class.java).setAction(act),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = NotificationCompat.Builder(context, channelTrack(context))
            .setSmallIcon(android.R.drawable.ic_menu_recent_history)
            .setContentTitle(if (onBreak) "On a break" else "Clocked in")
            .setContentText(if (onBreak) "Tap Resume when you're back."
                            else "Working — elapsed time below.")
            .setUsesChronometer(!onBreak)
            .setWhen(startMillis)
            .setShowWhen(true)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
        if (onBreak) builder.addAction(0, "Resume", action(TrackActionReceiver.ACTION_RESUME, 1))
        else builder.addAction(0, "Break", action(TrackActionReceiver.ACTION_BREAK, 2))
        builder.addAction(0, "End day", action(TrackActionReceiver.ACTION_END, 3))
        runCatching { NotificationManagerCompat.from(context).notify(TRACK_NOTIF_ID, builder.build()) }
    }

    fun cancelTracking(context: Context) {
        NotificationManagerCompat.from(context).cancel(TRACK_NOTIF_ID)
    }

    fun notify(context: Context, channel: String, id: Int, title: String, body: String,
               openPlanner: Boolean = false, actionLabel: String? = null,
               linkType: String? = null, linkUri: String? = null,
               linkActionLabel: String? = null, planNextWeek: Boolean = false,
               completeItemId: Long? = null, completeReminderId: Long? = null) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        // Respect quiet hours: drop the notification if we're inside the window.
        if (isWithinQuietHours(context)) return
        val intent = android.content.Intent(context, MainActivity::class.java).apply {
            flags = android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (openPlanner) putExtra(EXTRA_OPEN_PLANNER, true)
            if (planNextWeek) putExtra(EXTRA_PLAN_NEXT_WEEK, true)
        }
        val pending = android.app.PendingIntent.getActivity(
            context, id, intent,
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )
        // Dedupe: notifications ABOUT THE SAME ITEM share one tray slot (a stable
        // id derived from the item), so a new alert replaces the stale one rather
        // than stacking a second card for the same task.
        val notifId = completeItemId?.let { ITEM_NOTIF_BASE + (it % 100000).toInt() }
            ?: completeReminderId?.let { REMINDER_NOTIF_BASE + (it % 100000).toInt() }
            ?: id
        // ── Quiet hours ──
        // Suppress UNSOLICITED notifications inside the window: overdue nags, the
        // weekly planning nudge, work nudges. An EXPLICIT reminder is different —
        // the user deliberately set an alarm for that time, and silently deleting
        // it (which is what this used to do to everything) is a worse failure than
        // a 6:30am ping when quiet hours run to 7:00.
        val suppressible = channel == BASE_OVERDUE || channel == BASE_PLANNING
        if (suppressible) {
            val (quietOn, qStart, qEnd) =
                com.routineplanner.app.data.SettingsStore.cachedQuiet(context)
            if (quietOn) {
                val nowMin = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
                if (com.routineplanner.app.data.SettingsStore
                        .inQuietWindow(nowMin, qStart, qEnd)) return
            }
        }

        // Callers pass a BASE channel name; resolve it to the current
        // sound-suffixed channel so a sound change takes effect immediately.
        val liveCh = liveChannel(context, channel)
        val builder = NotificationCompat.Builder(context, liveCh)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)     // replacing an existing card shouldn't buzz again
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        if (actionLabel != null) builder.addAction(0, actionLabel, pending)
        // Optional "Complete" action: ticks the task and dismisses the notification.
        if (completeItemId != null) {
            fun itemAction(label: String, mode: String, salt: Int) {
                val i = android.content.Intent(context, CompleteActionReceiver::class.java).apply {
                    putExtra(CompleteActionReceiver.EXTRA_ITEM_ID, completeItemId)
                    putExtra(CompleteActionReceiver.EXTRA_NOTIF_ID, notifId)
                    putExtra(CompleteActionReceiver.EXTRA_MODE, mode)
                }
                val p = android.app.PendingIntent.getBroadcast(
                    context, notifId * 31 + salt, i,
                    android.app.PendingIntent.FLAG_IMMUTABLE or
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT)
                builder.addAction(0, label, p)
            }
            itemAction("Complete", CompleteActionReceiver.MODE_COMPLETE, 11)
            itemAction("Tomorrow", CompleteActionReceiver.MODE_TOMORROW, 12)
            itemAction("Delete", CompleteActionReceiver.MODE_DELETE, 14)
        }
        // "Complete" action for a big reminder (marks it done, dismisses notif).
        if (completeReminderId != null) {
            val doneIntent = android.content.Intent(context, CompleteActionReceiver::class.java).apply {
                putExtra(CompleteActionReceiver.EXTRA_REMINDER_ID, completeReminderId)
                putExtra(CompleteActionReceiver.EXTRA_NOTIF_ID, notifId)
            }
            val donePending = android.app.PendingIntent.getBroadcast(
                context, id * 31 + 13, doneIntent,
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(0, "Complete", donePending)
        }
        // Optional "open linked file/app/URL" action.
        if (linkType != null && linkUri != null) {
            val linkIntent = android.content.Intent(context, LinkActionReceiver::class.java).apply {
                putExtra(LinkActionReceiver.EXTRA_LINK_TYPE, linkType)
                putExtra(LinkActionReceiver.EXTRA_LINK_URI, linkUri)
            }
            val linkPending = android.app.PendingIntent.getBroadcast(
                context, id * 31 + 7, linkIntent,
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(0, linkActionLabel ?: "Open", linkPending)
        }
        runCatching { NotificationManagerCompat.from(context).notify(notifId, builder.build()) }
    }

    /** True if the current local time is within the user's quiet-hours window.
     *  Reads settings synchronously via runBlocking (called off the UI thread by
     *  the alarm receiver / worker). Wraps midnight when start > end. */
    private fun isWithinQuietHours(context: Context): Boolean {
        return try {
            val store = com.routineplanner.app.data.SettingsStore(context)
            val enabled = kotlinx.coroutines.runBlocking { store.quietEnabled.first() }
            if (!enabled) return false
            val start = kotlinx.coroutines.runBlocking { store.quietStart.first() }
            val end = kotlinx.coroutines.runBlocking { store.quietEnd.first() }
            val now = java.time.LocalTime.now()
            val mins = now.hour * 60 + now.minute
            if (start <= end) mins in start until end else (mins >= start || mins < end)
        } catch (e: Throwable) { false }
    }

}
