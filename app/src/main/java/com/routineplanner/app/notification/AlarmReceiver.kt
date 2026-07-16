package com.routineplanner.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Fires when an exact alarm goes off (scheduled by [ExactAlarmScheduler]).
 * Posts the notification immediately so reminders land at their precise time
 * rather than on a periodic 12-hour sweep.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Reminder"
        val body = intent.getStringExtra(EXTRA_BODY) ?: ""
        val channel = intent.getStringExtra(EXTRA_CHANNEL) ?: Notifier.CHANNEL_REMINDERS
        val id = intent.getIntExtra(EXTRA_ID, title.hashCode())
        val openPlanner = intent.getBooleanExtra(EXTRA_OPEN_PLANNER, false)
        val completeItemId = intent.getLongExtra(EXTRA_COMPLETE_ITEM_ID, -1L)
        val linkType = intent.getStringExtra(EXTRA_LINK_TYPE)
        val linkUri = intent.getStringExtra(EXTRA_LINK_URI)
        val linkLabel = intent.getStringExtra(EXTRA_LINK_LABEL)
        Notifier.ensureChannels(context)

        // Work nudges (stand/sit/move/water/snack/eye) never post on their own:
        // they land in the shared pending store and get rendered as ONE merged
        // tray card, so four due at 10:00 don't become four notifications.
        val nudgeKind = intent.getStringExtra(EXTRA_NUDGE_KIND)
        if (!nudgeKind.isNullOrBlank()) {
            PendingNudges.add(context, nudgeKind,
                intent.getStringExtra(EXTRA_NUDGE_DETAIL) ?: "")
            NudgeNotifier.refresh(context)
            return
        }

        Notifier.notify(context, channel, id, title, body,
            openPlanner = openPlanner,
            actionLabel = if (openPlanner) "Plan now" else null,
            planNextWeek = openPlanner,
            completeItemId = if (completeItemId >= 0) completeItemId else null,
            linkType = linkType, linkUri = linkUri,
            linkActionLabel = linkLabel?.let { "Open" })
        // Weekly planning nudge re-arms itself for next Sunday.
        if (openPlanner) PlanningReminder.scheduleNext(context)
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_BODY = "body"
        const val EXTRA_CHANNEL = "channel"
        const val EXTRA_ID = "id"
        const val EXTRA_OPEN_PLANNER = "open_planner"
        const val EXTRA_COMPLETE_ITEM_ID = "complete_item_id"
        const val EXTRA_LINK_TYPE = "link_type"
        const val EXTRA_LINK_URI = "link_uri"
        const val EXTRA_LINK_LABEL = "link_label"
        const val EXTRA_NUDGE_KIND = "nudge_kind"
        const val EXTRA_NUDGE_DETAIL = "nudge_detail"
    }
}
