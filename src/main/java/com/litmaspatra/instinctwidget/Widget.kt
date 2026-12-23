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
import android.util.TypedValue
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
        val options = manager.getAppWidgetOptions(widgetId)
        val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
        val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 140)
        val compact = minHeight < 110 || minWidth < 180

        val snapshot = Store.snapshot(context)
        val lists = snapshot?.lists ?: emptyList()
        val index = if (lists.isEmpty()) 0 else Store.selectedIndex(context) % lists.size
        val list = lists.getOrNull(index)

        views.setTextViewText(R.id.widget_title, list?.name ?: "Lists")
        views.setTextViewText(R.id.widget_next, if (lists.size > 1) "\u203A" else "")
        views.setViewVisibility(R.id.widget_next, if (lists.size > 1 && minWidth >= 200) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.widget_manage, if (compact) View.GONE else View.VISIBLE)

        views.setViewVisibility(R.id.widget_footer, if (minHeight >= 90) View.VISIBLE else View.GONE)
        views.setTextViewText(
            R.id.widget_updated,
            if (snapshot == null || snapshot.updated.isBlank()) "" else Store.prettyUpdated(snapshot.updated)
        )
        views.setViewVisibility(R.id.widget_list, View.VISIBLE)

        val serviceIntent = Intent(context, ListService::class.java)
        serviceIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        serviceIntent.data = Uri.parse(serviceIntent.toUri(Intent.URI_INTENT_SCHEME))
        views.setRemoteAdapter(R.id.widget_list, serviceIntent)
        views.setEmptyView(R.id.widget_list, R.id.widget_empty)
        views.setTextViewText(R.id.widget_empty, "Tap + to add something")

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
        val manage = PendingIntent.getActivity(
            context,
            4,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        views.setOnClickPendingIntent(R.id.widget_title, next)
        views.setOnClickPendingIntent(R.id.widget_next, next)
        views.setOnClickPendingIntent(R.id.widget_manage, manage)
        views.setOnClickPendingIntent(R.id.widget_refresh, refresh)
        views.setOnClickPendingIntent(R.id.widget_updated, refresh)
        views.setOnClickPendingIntent(R.id.widget_plus, add)

        manager.updateAppWidget(widgetId, views)
    }
}

/** Feeds the widget's list view: empty states, items, reminders, the undo line. */
class ListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        ListFactory(applicationContext, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1))
}

class ListFactory(
    private val context: Context,
    private val widgetId: Int
) : RemoteViewsService.RemoteViewsFactory {

    private class Row(
        val kind: Int,
        val item: WItem? = null,
        val reminder: WReminder? = null,
        val label: String = "",
        val listId: String = ""
    )

    private var rows: List<Row> = emptyList()
    private var listId: String = ""
    private var compact: Boolean = false

    override fun onCreate() {}

    override fun onDataSetChanged() {
        compact = readOptions()
        val snapshot = Store.snapshot(context)
        if (snapshot == null) {
            rows = listOf(Row(ListFactory.KIND_ACTION, label = "Open Instinct Widget to pair this phone"))
            return
        }
        val lists = snapshot.lists
        if (lists.isEmpty()) {
            rows = listOf(Row(ListFactory.KIND_ACTION, label = "No lists yet. Tap the title, then add one in the app."))
            return
        }
        val index = if (lists.isEmpty()) 0 else Store.selectedIndex(context) % lists.size
        val list = lists.getOrNull(index)
        listId = list?.id ?: ""

        val built = mutableListOf<Row>()
        if (list == null || list.items.isEmpty()) {
            built.add(
                Row(
                    ListFactory.KIND_ACTION,
                    label = "Nothing in " + (list?.name ?: "this list") + " yet. Tap + to add one.",
                    listId = listId
                )
            )
        } else {
            list.items.forEach { built.add(Row(ListFactory.KIND_ITEM, item = it)) }
        }
        if (!compact && snapshot.reminders.isNotEmpty()) {
            built.add(Row(ListFactory.KIND_SECTION))
            snapshot.reminders.forEach { built.add(Row(ListFactory.KIND_REMINDER, reminder = it)) }
        }
        val undo = Store.undo(context)
        if (undo != null) {
            val text = undo.optString("text")
            if (text.isNotBlank()) {
                built.add(
                    Row(
                        ListFactory.KIND_ACTION,
                        label = "Deleted \"" + text + "\"  \u00B7  Undo",
                        listId = undo.optString("listId")
                    )
                )
            }
        }
        rows = built
    }

    private fun readOptions(): Boolean {
        if (widgetId < 0) return false
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(widgetId)
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 140)
        return height < 110 || width < 180
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    override fun getCount(): Int = rows.size

    override fun getViewTypeCount(): Int = 4

    override fun getItemId(position: Int): Long = position.toLong()

    override fun hasStableIds(): Boolean = false

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewAt(position: Int): RemoteViews? {
        val row = rows.getOrNull(position) ?: return null
        val textSize = if (compact) 12f else 13f
        return when (row.kind) {
            KIND_SECTION -> RemoteViews(context.packageName, R.layout.widget_section)

            KIND_REMINDER -> {
                val reminder = row.reminder ?: return null
                val views = RemoteViews(context.packageName, R.layout.widget_reminder)
                views.setTextViewText(R.id.reminder_text, reminder.text)
                views.setTextViewText(R.id.reminder_when, reminder.whenText)
                views.setTextViewTextSize(R.id.reminder_text, TypedValue.COMPLEX_UNIT_SP, textSize)
                views.setOnClickFillInIntent(R.id.reminder_text, fillIn("editReminder", "", reminder.id))
                views.setOnClickFillInIntent(R.id.reminder_when, fillIn("editReminder", "", reminder.id))
                views
            }

            KIND_ACTION -> {
                val views = RemoteViews(context.packageName, R.layout.widget_action)
                views.setTextViewText(R.id.action_text, row.label)
                views.setTextViewTextSize(R.id.action_text, TypedValue.COMPLEX_UNIT_SP, textSize - 1f)
                val isUndo = row.label.contains("Undo")
                views.setInt(
                    R.id.action_text,
                    "setTextColor",
                    Color.parseColor(if (isUndo) COLOR_DOT else COLOR_MUTED)
                )
                if (isUndo) {
                    views.setOnClickFillInIntent(R.id.action_text, fillIn("undo", row.listId, ""))
                } else {
                    views.setOnClickFillInIntent(R.id.action_text, fillIn("add", row.listId, ""))
                }
                views
            }

            else -> {
                val item = row.item ?: return null
                val views = RemoteViews(context.packageName, R.layout.widget_row)
                views.setTextViewText(R.id.row_text, item.text)
                views.setTextViewTextSize(R.id.row_text, TypedValue.COMPLEX_UNIT_SP, textSize)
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
        const val KIND_ACTION = 3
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
        appWidgetManager.notifyAppWidgetViewDataChanged(intArrayOf(appWidgetId), R.id.widget_list)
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
                EditActivity.editIntent(context, listId, itemId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "editReminder" -> context.startActivity(
                EditActivity.reminderIntent(context, itemId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "add" -> context.startActivity(
                EditActivity.addIntent(context, listId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "undo" -> {
                val undo = Store.undo(context) ?: return
                Store.edit(
                    context,
                    Store.opAddItemAt(
                        undo.optString("listId"),
                        undo.optString("id"),
                        undo.optString("text"),
                        undo.optInt("index", 0)
                    )
                )
                Store.clearUndo(context)
                WidgetRender.updateAll(context)
                pushInBackground(context)
            }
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
