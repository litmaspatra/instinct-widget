package com.litmaspatra.instinctwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService

const val ACTION_REFRESH = "com.litmaspatra.instinctwidget.REFRESH"
const val ACTION_NEXT = "com.litmaspatra.instinctwidget.NEXT"
const val ACTION_ROW = "com.litmaspatra.instinctwidget.ROW"

private const val COLOR_TEXT = "#E7E9EC"
private const val COLOR_DONE = "#8A8F98"
private const val COLOR_MUTED = "#5D6672"
private const val COLOR_DOT = "#6FBF8B"

/** Builds the widget from the cached copy. Nothing here talks to the network. */
object WidgetRender {

    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, ListsWidgetProvider::class.java))
        for (id in ids) update(context, manager, id)
        if (ids.isNotEmpty()) manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
    }

    fun update(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_lists)
        val snapshot = Store.snapshot(context)
        val lists = snapshot?.lists ?: emptyList()
        val index = if (lists.isEmpty()) 0 else Store.selectedIndex(context) % lists.size
        val list = lists.getOrNull(index)

        views.setTextViewText(R.id.widget_title, list?.name ?: "Lists")
        views.setTextViewText(
            R.id.widget_updated,
            if (snapshot == null) "" else Store.prettyUpdated(snapshot.updated)
        )
        views.setTextViewText(
            R.id.widget_empty,
            when {
                snapshot == null && !Store.isPaired(context) -> "Tap + to start a list"
                snapshot == null -> "No lists yet. Tap + to add one."
                else -> "Nothing here yet. Tap + to add one."
            }
        )

        val serviceIntent = Intent(context, ListService::class.java)
        serviceIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        serviceIntent.data = Uri.parse(serviceIntent.toUri(Intent.URI_INTENT_SCHEME))
        views.setRemoteAdapter(R.id.widget_list, serviceIntent)
        views.setEmptyView(R.id.widget_list, R.id.widget_empty)

        val template = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, ListsWidgetProvider::class.java).setAction(ACTION_ROW),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        views.setPendingIntentTemplate(R.id.widget_list, template)

        val next = PendingIntent.getBroadcast(
            context,
            1,
            Intent(context, ListsWidgetProvider::class.java).setAction(ACTION_NEXT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val refresh = PendingIntent.getBroadcast(
            context,
            2,
            Intent(context, ListsWidgetProvider::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val add = PendingIntent.getActivity(
            context,
            3,
            EditActivity.addIntent(context, list?.id ?: ""),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        views.setOnClickPendingIntent(R.id.widget_title, next)
        views.setOnClickPendingIntent(R.id.widget_next, next)
        views.setOnClickPendingIntent(R.id.widget_refresh, refresh)
        views.setOnClickPendingIntent(R.id.widget_updated, refresh)
        views.setOnClickPendingIntent(R.id.widget_plus, add)

        manager.updateAppWidget(widgetId, views)
    }
}

/** Feeds the widget's list view: the current list's items, then the reminders. */
class ListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = ListFactory(applicationContext)
}

class ListFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {

    private class Row(val kind: Int, val item: WItem?, val reminder: WReminder?)

    private var rows: List<Row> = emptyList()
    private var listId: String = ""

    override fun onCreate() {}

    override fun onDataSetChanged() {
        val snapshot = Store.snapshot(context)
        if (snapshot == null) {
            rows = emptyList()
            return
        }
        val lists = snapshot.lists
        val index = if (lists.isEmpty()) 0 else Store.selectedIndex(context) % lists.size
        val list = lists.getOrNull(index)
        listId = list?.id ?: ""

        val built = mutableListOf<Row>()
        list?.items?.forEach { built.add(Row(KIND_ITEM, it, null)) }
        if (snapshot.reminders.isNotEmpty()) {
            built.add(Row(KIND_SECTION, null, null))
            snapshot.reminders.forEach { built.add(Row(KIND_REMINDER, null, it)) }
        }
        rows = built
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    override fun getCount(): Int = rows.size

    override fun getViewTypeCount(): Int = 3

    override fun getItemId(position: Int): Long = position.toLong()

    override fun hasStableIds(): Boolean = false

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewAt(position: Int): RemoteViews? {
        val row = rows.getOrNull(position) ?: return null
        return when (row.kind) {
            KIND_SECTION -> RemoteViews(context.packageName, R.layout.widget_section)
            KIND_REMINDER -> {
                val reminder = row.reminder ?: return null
                val views = RemoteViews(context.packageName, R.layout.widget_reminder)
                views.setTextViewText(R.id.reminder_text, reminder.text)
                views.setTextViewText(R.id.reminder_when, reminder.whenText)
                views.setOnClickFillInIntent(
                    R.id.reminder_text,
                    fillIn("editReminder", "", reminder.id)
                )
                views.setOnClickFillInIntent(
                    R.id.reminder_when,
                    fillIn("editReminder", "", reminder.id)
                )
                views
            }
            else -> {
                val item = row.item ?: return null
                val views = RemoteViews(context.packageName, R.layout.widget_row)
                views.setTextViewText(R.id.row_text, item.text)
                if (item.done) {
                    views.setTextViewText(R.id.row_dot, "\u2713")
                    views.setTextColor(R.id.row_dot, Color.parseColor(COLOR_DOT))
                    views.setInt(
                        R.id.row_text,
                        "setPaintFlags",
                        Paint.STRIKE_THRU_TEXT_FLAG or Paint.ANTI_ALIAS_FLAG
                    )
                    views.setTextColor(R.id.row_text, Color.parseColor(COLOR_DONE))
                } else {
                    views.setTextViewText(R.id.row_dot, "\u25CB")
                    views.setTextColor(R.id.row_dot, Color.parseColor(COLOR_MUTED))
                    views.setInt(R.id.row_text, "setPaintFlags", Paint.ANTI_ALIAS_FLAG)
                    views.setTextColor(R.id.row_text, Color.parseColor(COLOR_TEXT))
                }
                views.setOnClickFillInIntent(R.id.row_dot, fillIn("toggle", listId, item.id))
                views.setOnClickFillInIntent(R.id.row_text, fillIn("edit", listId, item.id))
                views
            }
        }
    }

    private fun fillIn(action: String, listId: String, itemId: String): Intent =
        Intent().apply {
            putExtra("action", action)
            putExtra("listId", listId)
            putExtra("itemId", itemId)
        }

    companion object {
        const val KIND_ITEM = 0
        const val KIND_SECTION = 1
        const val KIND_REMINDER = 2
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

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        WidgetRender.update(context, appWidgetManager, appWidgetId)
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
            ACTION_ROW -> handleRow(context, intent)
            Intent.ACTION_BOOT_COMPLETED -> {
                RefreshWorker.schedule(context)
                WidgetRender.updateAll(context)
                RefreshWorker.refreshNow(context)
            }
            else -> super.onReceive(context, intent)
        }
    }

    private fun handleRow(context: Context, intent: Intent) {
        val action = intent.getStringExtra("action") ?: return
        val listId = intent.getStringExtra("listId") ?: ""
        val itemId = intent.getStringExtra("itemId") ?: ""
        when (action) {
            "toggle" -> {
                val snapshot = Store.snapshot(context) ?: return
                val item = snapshot.lists.firstOrNull { it.id == listId }
                    ?.items?.firstOrNull { it.id == itemId } ?: return
                Store.edit(context, Store.opSetDone(listId, itemId, !item.done))
                WidgetRender.updateAll(context)
                pushInBackground(context)
            }
            "edit" -> context.startActivity(
                EditActivity.editIntent(context, listId, itemId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "editReminder" -> context.startActivity(
                EditActivity.reminderIntent(context, itemId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    private fun pushInBackground(context: Context) {
        val pending = goAsync()
        Thread {
            try {
                Store.push(context.applicationContext)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
