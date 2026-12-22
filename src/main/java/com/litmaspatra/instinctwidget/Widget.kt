package com.litmaspatra.instinctwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.widget.RemoteViews

const val ACTION_REFRESH = "com.litmaspatra.instinctwidget.REFRESH"
const val ACTION_NEXT = "com.litmaspatra.instinctwidget.NEXT"

private const val COLOR_TEXT = "#E7E9EC"
private const val COLOR_DONE = "#8A8F98"
private const val COLOR_MUTED = "#5D6672"
private const val MAX_ROWS = 8

/** Builds the widget from the cached JSON. Nothing here talks to the network. */
object WidgetRender {

    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, ListsWidgetProvider::class.java))
        for (id in ids) update(context, manager, id)
    }

    fun update(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_lists)
        val snapshot = Store.snapshot(context)

        views.removeAllViews(R.id.widget_rows)
        views.removeAllViews(R.id.widget_reminders)

        if (snapshot == null) {
            views.setTextViewText(R.id.widget_title, "Instinct")
            views.setTextViewText(R.id.widget_next, "")
            views.setViewVisibility(R.id.widget_section, View.GONE)
            views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
            views.setTextViewText(
                R.id.widget_empty,
                "No lists yet. Tap the refresh arrow, or open the app once."
            )
            views.setTextViewText(R.id.widget_updated, "")
        } else {
            val lists = snapshot.lists
            val index = if (lists.isEmpty()) 0 else Store.selectedIndex(context) % lists.size
            val list = lists.getOrNull(index)

            views.setTextViewText(R.id.widget_title, list?.name ?: "Lists")
            views.setTextViewText(
                R.id.widget_next,
                if (lists.size > 1) (index + 1).toString() + "/" + lists.size + " \u203A" else ""
            )
            views.setViewVisibility(R.id.widget_empty, View.GONE)
            views.setViewVisibility(R.id.widget_section, View.VISIBLE)

            if (list == null || list.items.isEmpty()) {
                views.addView(R.id.widget_rows, row(context, "Nothing here yet", false, "", true))
            } else {
                for (item in list.items.take(MAX_ROWS)) {
                    views.addView(R.id.widget_rows, row(context, item.text, item.done, "", false))
                }
                if (list.items.size > MAX_ROWS) {
                    val more = "+" + (list.items.size - MAX_ROWS) + " more"
                    views.addView(R.id.widget_rows, row(context, more, false, "", true))
                }
            }

            if (snapshot.reminders.isEmpty()) {
                views.addView(R.id.widget_reminders, row(context, "Nothing due", false, "", true))
            } else {
                for (reminder in snapshot.reminders.take(MAX_ROWS)) {
                    views.addView(
                        R.id.widget_reminders,
                        row(context, reminder.text, false, reminder.whenText, false)
                    )
                }
            }
            views.setTextViewText(R.id.widget_updated, prettyUpdated(snapshot.updated))
        }

        val refresh = PendingIntent.getBroadcast(
            context,
            1,
            Intent(context, ListsWidgetProvider::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val next = PendingIntent.getBroadcast(
            context,
            2,
            Intent(context, ListsWidgetProvider::class.java).setAction(ACTION_NEXT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_refresh, refresh)
        views.setOnClickPendingIntent(R.id.widget_updated, refresh)
        views.setOnClickPendingIntent(R.id.widget_next, next)
        views.setOnClickPendingIntent(R.id.widget_title, next)

        manager.updateAppWidget(widgetId, views)
    }

    private fun row(
        context: Context,
        text: String,
        done: Boolean,
        whenText: String,
        muted: Boolean
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_row)
        views.setTextViewText(R.id.row_text, text)
        views.setTextViewText(R.id.row_when, whenText)
        if (done) {
            views.setTextViewText(R.id.row_mark, "\u2713")
            views.setInt(
                R.id.row_text,
                "setPaintFlags",
                Paint.STRIKE_THRU_TEXT_FLAG or Paint.ANTI_ALIAS_FLAG
            )
            views.setTextColor(R.id.row_text, Color.parseColor(COLOR_DONE))
        } else {
            views.setTextViewText(R.id.row_mark, "")
            views.setTextColor(
                R.id.row_text,
                Color.parseColor(if (muted) COLOR_MUTED else COLOR_TEXT)
            )
        }
        return views
    }

    private fun prettyUpdated(raw: String): String {
        if (raw.isBlank()) return ""
        val cleaned = raw.replace("T", " ").replace("+05:30", "").replace("Z", "")
        return "Updated " + cleaned.take(16)
    }
}

class ListsWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (id in appWidgetIds) WidgetRender.update(context, appWidgetManager, id)
        RefreshWorker.schedule(context)
        RefreshWorker.refreshNow(context)
    }

    override fun onEnabled(context: Context) {
        RefreshWorker.schedule(context)
        RefreshWorker.refreshNow(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH -> {
                WidgetRender.updateAll(context)
                RefreshWorker.refreshNow(context)
            }
            ACTION_NEXT -> {
                val count = Store.snapshot(context)?.lists?.size ?: 0
                Store.cycleIndex(context, count)
                WidgetRender.updateAll(context)
            }
            Intent.ACTION_BOOT_COMPLETED -> {
                RefreshWorker.schedule(context)
                WidgetRender.updateAll(context)
                RefreshWorker.refreshNow(context)
            }
            else -> super.onReceive(context, intent)
        }
    }
}
