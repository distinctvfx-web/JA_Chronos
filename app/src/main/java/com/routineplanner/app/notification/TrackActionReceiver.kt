package com.routineplanner.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.routineplanner.app.data.AppDatabase
import com.routineplanner.app.data.SettingsStore
import com.routineplanner.app.data.entity.WorkBreak
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Handles the ongoing tracking notification's quick actions (feature C).
 * Break/Resume/End work straight from the shade — DB via goAsync, then the
 * notification and nudge alarms are updated to match the new state.
 */
class TrackActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_BREAK = "com.routineplanner.app.TRACK_BREAK"
        const val ACTION_RESUME = "com.routineplanner.app.TRACK_RESUME"
        const val ACTION_END = "com.routineplanner.app.TRACK_END"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.get(context)
                val sessionDao = db.workSessionDao()
                val breakDao = db.workBreakDao()
                val session = sessionDao.open() ?: run { Notifier.cancelTracking(context); return@launch }
                val now = System.currentTimeMillis()
                when (action) {
                    ACTION_BREAK -> {
                        if (breakDao.open() == null) {
                            breakDao.upsert(WorkBreak(sessionId = session.id,
                                type = "MISC", startMillis = now))
                        }
                        TrackNudger.cancelAll(context)
                        Notifier.notifyTracking(context, session.startMillis, onBreak = true)
                    }
                    ACTION_RESUME -> {
                        breakDao.open()?.let { breakDao.update(it.copy(endMillis = now)) }
                        val prefs = SettingsStore(context).trackPrefs.first()
                        // Posture phase: seed from the latest posture event, if any.
                        val standing = db.postureEventDao().observeAll().first()
                            .lastOrNull { it.sessionId == session.id }?.standing ?: false
                        TrackNudger.schedule(context, prefs, now, standing)
                        Notifier.notifyTracking(context, session.startMillis, onBreak = false)
                    }
                    ACTION_END -> {
                        breakDao.open()?.let { breakDao.update(it.copy(endMillis = now)) }
                        db.taskEntryDao().open()?.let {
                            db.taskEntryDao().update(it.copy(endMillis = now))
                        }
                        sessionDao.update(session.copy(endMillis = now))
                        TrackNudger.cancelAll(context)
                        Notifier.cancelTracking(context)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
