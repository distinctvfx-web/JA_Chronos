package com.routineplanner.app.notification

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.routineplanner.app.MainActivity
import com.routineplanner.app.R
import kotlinx.coroutines.launch

/**
 * Renders ALL outstanding work nudges as ONE tray card — "Stand up · Drink water
 * · Move for 2 minutes" — instead of four separate notifications arriving in the
 * same minute. Each nudge gets its own tick action (Android allows three action
 * buttons, so beyond that we fall back to "Got it — all"), and an inbox-style
 * expansion lists them all.
 */
object NudgeNotifier {
    const val NOTIF_ID = 820001

    fun refresh(context: Context) {
        val pending = PendingNudges.all(context)
        val mgr = NotificationManagerCompat.from(context)
        if (pending.isEmpty()) {
            mgr.cancel(NOTIF_ID)
            return
        }
        if (!mgr.areNotificationsEnabled()) return
        // Work nudges respect quiet hours too (this path builds its own
        // notification and so bypasses Notifier.notify's check).
        val (quietOn, qStart, qEnd) =
            com.routineplanner.app.data.SettingsStore.cachedQuiet(context)
        if (quietOn) {
            val nowMin = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
            if (com.routineplanner.app.data.SettingsStore.inQuietWindow(nowMin, qStart, qEnd)) return
        }
        Notifier.ensureChannels(context)

        val titles = pending.map { PendingNudges.title(it) }
        val open = PendingIntent.getActivity(
            context, NOTIF_ID,
            Intent(context, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        val style = NotificationCompat.InboxStyle()
            .setBigContentTitle(
                if (pending.size == 1) titles.first() else "${pending.size} things to do")
        titles.forEach { style.addLine("• $it") }

        val builder = NotificationCompat.Builder(context, Notifier.channelReminders(context))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                if (pending.size == 1) titles.first() else "${pending.size} quick things")
            .setContentText(titles.joinToString(" · "))
            .setStyle(style)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)      // updating the card must not re-buzz
            .setAutoCancel(false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        // Per-nudge tick actions (Android shows up to 3).
        pending.take(3).forEach { n ->
            builder.addAction(0, shortLabel(n), action(context, ACTION_DONE, n.kind))
        }
        if (pending.size > 1) {
            builder.addAction(0, "All done", action(context, ACTION_DONE_ALL, ""))
        }
        runCatching { mgr.notify(NOTIF_ID, builder.build()) }
    }

    /** Compact action labels — full titles don't fit on an action button. */
    private fun shortLabel(n: PendingNudges.Nudge) = when (n.kind) {
        PendingNudges.STAND -> "Stood up"
        PendingNudges.SIT -> "Sat down"
        PendingNudges.MOVE -> "Moved"
        PendingNudges.WATER -> "Drank"
        PendingNudges.SNACK -> "Done"
        PendingNudges.EYE -> "Looked"
        else -> "Done"
    }

    private fun action(context: Context, action: String, kind: String): PendingIntent =
        PendingIntent.getBroadcast(
            context, (action + kind).hashCode(),
            Intent(context, NudgeActionReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_KIND, kind),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    const val ACTION_DONE = "com.routineplanner.app.NUDGE_DONE"
    const val ACTION_DONE_ALL = "com.routineplanner.app.NUDGE_DONE_ALL"
    const val EXTRA_KIND = "kind"
}

/**
 * Ticks a nudge from the tray. Removes it from the shared [PendingNudges] store
 * (so the in-app banner drops it too) and rebuilds the merged card — or cancels
 * it entirely once nothing is left.
 */
class NudgeActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val kind = intent.getStringExtra(NudgeNotifier.EXTRA_KIND) ?: ""
        when (action) {
            NudgeNotifier.ACTION_DONE -> PendingNudges.remove(context, kind)
            NudgeNotifier.ACTION_DONE_ALL -> PendingNudges.clear(context)
            else -> return
        }
        NudgeNotifier.refresh(context)

        // Ticking a posture prompt IS the posture switch — log it so standing
        // stats and the sit/stand cycle stay honest (DB work off the main thread).
        if (action == NudgeNotifier.ACTION_DONE &&
            (kind == PendingNudges.STAND || kind == PendingNudges.SIT)) {
            val pending = goAsync()
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                try {
                    val db = com.routineplanner.app.data.AppDatabase.get(context)
                    val session = db.workSessionDao().open() ?: return@launch
                    db.postureEventDao().upsert(
                        com.routineplanner.app.data.entity.PostureEvent(
                            sessionId = session.id,
                            millis = System.currentTimeMillis(),
                            standing = kind == PendingNudges.STAND))
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
