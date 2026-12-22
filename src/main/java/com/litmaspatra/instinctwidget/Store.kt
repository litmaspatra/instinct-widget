package com.litmaspatra.instinctwidget

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class Item(val text: String, val done: Boolean)

data class TaskList(val name: String, val items: List<Item>)

data class Reminder(val text: String, val whenText: String)

data class Snapshot(
    val updated: String,
    val lists: List<TaskList>,
    val reminders: List<Reminder>
)

/**
 * Reads data/lists.json from the repository, keeps the last good copy on the device,
 * and parses it. No account, no backend: the file is the whole data layer.
 */
object Store {

    const val SOURCE_URL =
        "https://raw.githubusercontent.com/litmaspatra/instinct-widget/main/data/lists.json"

    private const val PREFS = "instinct_widget"
    private const val KEY_JSON = "json"
    private const val KEY_INDEX = "list_index"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun cachedJson(context: Context): String? = prefs(context).getString(KEY_JSON, null)

    fun saveJson(context: Context, json: String) {
        prefs(context).edit().putString(KEY_JSON, json).apply()
    }

    fun selectedIndex(context: Context): Int = prefs(context).getInt(KEY_INDEX, 0)

    fun cycleIndex(context: Context, listCount: Int): Int {
        if (listCount <= 0) return 0
        val next = (selectedIndex(context) + 1) % listCount
        prefs(context).edit().putInt(KEY_INDEX, next).apply()
        return next
    }

    /** Fetches a fresh copy and stores it. Returns true only when a new copy was saved. */
    fun refresh(context: Context): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(SOURCE_URL + "?t=" + System.currentTimeMillis())
            val conn = url.openConnection() as HttpURLConnection
            connection = conn
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.setRequestProperty("Cache-Control", "no-cache")
            conn.setRequestProperty("User-Agent", "instinct-widget")
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                false
            } else {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                if (body.isBlank()) {
                    false
                } else {
                    parse(body)
                    saveJson(context, body)
                    true
                }
            }
        } catch (e: Exception) {
            false
        } finally {
            connection?.disconnect()
        }
    }

    fun snapshot(context: Context): Snapshot? {
        val json = cachedJson(context) ?: return null
        return try {
            parse(json)
        } catch (e: Exception) {
            null
        }
    }

    fun parse(json: String): Snapshot {
        val root = JSONObject(json)

        val lists = mutableListOf<TaskList>()
        val listsJson = root.optJSONArray("lists")
        if (listsJson != null) {
            for (i in 0 until listsJson.length()) {
                val listJson = listsJson.optJSONObject(i) ?: continue
                val name = listJson.optString("name").ifBlank { listJson.optString("id") }
                val items = mutableListOf<Item>()
                val itemsJson = listJson.optJSONArray("items")
                if (itemsJson != null) {
                    for (j in 0 until itemsJson.length()) {
                        val itemJson = itemsJson.optJSONObject(j) ?: continue
                        items.add(Item(itemJson.optString("text"), itemJson.optBoolean("done", false)))
                    }
                }
                lists.add(TaskList(name, items))
            }
        }

        val reminders = mutableListOf<Reminder>()
        val remindersJson = root.optJSONArray("reminders")
        if (remindersJson != null) {
            for (i in 0 until remindersJson.length()) {
                val reminderJson = remindersJson.optJSONObject(i) ?: continue
                reminders.add(
                    Reminder(reminderJson.optString("text"), reminderJson.optString("when"))
                )
            }
        }

        return Snapshot(root.optString("updated"), lists, reminders)
    }
}
