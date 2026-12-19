package com.printrev.app.system

import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.printrev.app.PrintRevApp
import com.printrev.app.R
import com.printrev.app.container
import com.printrev.core.maintenance.Maintenance
import java.util.concurrent.TimeUnit

/**
 * Once a day: when the printer hasn't printed for the chosen number of days, suggests a light nozzle
 * check so the ink doesn't dry in the head. Tapping the notification opens the check page, ready to print.
 * Nothing is printed by itself.
 */
class MaintenanceWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        val s = c.settings.value
        val lastJob = c.history.flow.value.filter { it.ok }.maxOfOrNull { it.finishedAt } ?: 0L
        val now = System.currentTimeMillis()
        if (!Maintenance.isDue(now, lastJob, s.lastMaintenancePrint, s.lastMaintenanceReminder, s.maintenanceIntervalDays, s.maintenanceReminder)) return Result.success()
        val days = ((now - Maintenance.lastInk(lastJob, s.lastMaintenancePrint)) / Maintenance.DAY_MS).toInt()
        val open = PendingIntent.getActivity(
            applicationContext, 7, AppActions.intent(applicationContext, AppActions.NOZZLE_CHECK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(applicationContext, PrintRevApp.CHANNEL_ACTION)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(applicationContext.getString(R.string.maint_title))
            .setContentText(applicationContext.resources.getQuantityString(R.plurals.maint_text, days, days))
            .setStyle(NotificationCompat.BigTextStyle().bigText(applicationContext.resources.getQuantityString(R.plurals.maint_text, days, days)))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(applicationContext).notify(NOTIF_ID, n) } catch (_: SecurityException) {}
        c.settings.update { it.copy(lastMaintenanceReminder = now) }
        return Result.success()
    }

    companion object {
        private const val NOTIF_ID = 4107
        private const val NAME = "maintenance_reminder"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<MaintenanceWorker>(1, TimeUnit.DAYS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
