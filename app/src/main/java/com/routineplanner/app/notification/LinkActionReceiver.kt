package com.routineplanner.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.routineplanner.app.util.LinkLauncher

/**
 * Fires when the user taps the "Open" action on a notification that has a linked
 * file/app/URL. Delegates to [LinkLauncher].
 */
class LinkActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val type = intent.getStringExtra(EXTRA_LINK_TYPE)
        val uri = intent.getStringExtra(EXTRA_LINK_URI)
        LinkLauncher.open(context, type, uri)
    }

    companion object {
        const val EXTRA_LINK_TYPE = "link_type"
        const val EXTRA_LINK_URI = "link_uri"
    }
}
