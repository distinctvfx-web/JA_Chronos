package com.routineplanner.app

import android.app.Application
import com.routineplanner.app.notification.Notifier
import com.routineplanner.app.notification.PlanningReminder
import com.routineplanner.app.notification.ReminderScheduler
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class PlannerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.ensureChannels(this)
        ReminderScheduler.scheduleChecks(this)
        PlanningReminder.scheduleNext(this)
    }
}
