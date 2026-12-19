package com.printrev.app.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import com.printrev.app.R
import com.printrev.app.container
import com.printrev.core.model.JobStatus

/**
 * Home-screen widget: what the queue is doing, and three buttons (print files, scan a document,
 * open the queue). It is redrawn whenever the queue changes (see [PrintRevApp]), never on a timer.
 */
class QueueWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, views(context))
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, QueueWidget::class.java))
            if (ids.isEmpty()) return
            val v = views(context)
            for (id in ids) manager.updateAppWidget(id, v)
        }

        private fun pending(context: Context, action: String) = PendingIntent.getActivity(
            context, action.hashCode(), AppActions.intent(context, action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun statusLine(context: Context): String {
            val q = context.container.queue.value
            val printing = q.items.firstOrNull { it.status == JobStatus.PRINTING || it.status == JobStatus.PREPARING }
            val waiting = q.items.count { it.status == JobStatus.WAITING }
            val needs = q.items.count { it.status == JobStatus.NEEDS_USER || it.status == JobStatus.FAILED }
            return when {
                printing != null -> context.getString(R.string.w_printing, printing.displayName)
                needs > 0 -> context.resources.getQuantityString(R.plurals.w_needs_you, needs, needs)
                waiting > 0 -> context.resources.getQuantityString(R.plurals.w_waiting, waiting, waiting)
                else -> context.getString(R.string.w_empty)
            }
        }

        private fun views(context: Context) = RemoteViews(context.packageName, R.layout.widget_queue).apply {
            setTextViewText(R.id.w_status, statusLine(context))
            val printer = context.container.engine.printer(context.container.queue.value.printerId)
            setTextViewText(R.id.w_printer, printer?.name ?: context.getString(R.string.w_no_printer))
            setOnClickPendingIntent(R.id.w_print, pending(context, AppActions.PICK_FILES))
            setOnClickPendingIntent(R.id.w_scan, pending(context, AppActions.SCAN_DOC))
            setOnClickPendingIntent(R.id.w_root, pending(context, AppActions.OPEN_QUEUE))
        }
    }
}
