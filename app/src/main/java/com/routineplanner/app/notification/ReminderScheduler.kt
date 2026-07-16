package com.routineplanner.app.notification

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object ReminderScheduler {
    private const val WORK_NAME = "reminder_daily_check"

    /** Registers a daily check. Idempotent — safe to call on every app start. */
    fun scheduleChecks(context: Context) {
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(
            12, TimeUnit.HOURS
        ).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}
