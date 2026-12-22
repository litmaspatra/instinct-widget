package com.litmaspatra.instinctwidget

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

data class WItem(val id: String, val text: String, val done: Boolean)

data class WList(val id: String, val name: String, val items: List<WItem>)

data class WReminder(val id: String, val text: String, val whenText: String)

data class Snapshot(
    val rev: Int,
    val updated: String,
    val paired: Boolean,
    val lists: List<WList>,
    val reminders: List<WReminder>
) {
    fun payloadJson(): JSONObject {
        val root = JSONObject()
        root.put("updated", updated)
        val listsJson = JSONArray()
        for (list in lists) {
            val listJson = JSONObject()
            listJson.put("id", list.id)
            listJson.put("name", list.name)
            val itemsJson = JSONArray()
            for (item in list.items) {
                val itemJson = JSONObject()
                itemJson.put("id", item.id)
                itemJson.put("text", item.text)
                itemJson.put("done", item.done)
                itemsJson.put(itemJson)
            }
            listJson.put("items", itemsJson)
            listsJson.put(listJson)
        }
        root.put("lists", listsJson)
        val remindersJson = JSONArray()
        for (reminder in reminders) {
            val reminderJson = JSONObject()
            reminderJson.put("id", reminder.id)
            reminderJson.put("text", reminder.text)
            reminderJson.put("when", reminder.whenText)
            remindersJson.put(reminderJson)
        }
        root.put("reminders", remindersJson)
        return root
    }

    fun toJson(): String {
        val root = payloadJson()
        root.put("rev", rev)
        root.put("paired", paired)
        return root.toString()
    }

    companion object {
        fun empty(): Snapshot = Snapshot(0, "", false, emptyList(), emptyList())
    }
}

/**
 * The phone's list, its identity, and the endpoint.
 *
 * Each phone makes its own device id and device secret on first run, registers, and shows a
 * pairing code. Edits made on the phone are queued as small operations and pushed with the
 * revision the phone last saw; if the other side wrote in the meantime the push is refused with
 * the current copy, the queued operations are replayed on top of it, and the push is retried.
 * The last good copy stays on the phone so the widget draws with no network.
 */
object Store {

    const val BASE_URL = "https://instinct-widget.tankanapp.workers.dev"
    private const val READ_URL = BASE_URL + "/read"
    private const val REGISTER_URL = BASE_URL + "/register"
    private const val PUSH_URL = BASE_URL + "/push"

    private const val PREFS = "instinct_widget"
    private const val KEY_JSON = "json"
    private const val KEY_INDEX = "list_index"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_DEVICE_SECRET = "device_secret"
    private const val KEY_CODE = "pair_code"
    private const val KEY_CODE_EXPIRES = "pair_code_expires"
    private const val KEY_PAIRED = "paired"
    private const val KEY_OPS = "pending_ops"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---- cached copy -------------------------------------------------------

    fun snapshot(context: Context): Snapshot? {
        val json = prefs(context).getString(KEY_JSON, null) ?: return null
        return try {
            parse(json)
        } catch (e: Exception) {
            null
        }
    }

    fun saveSnapshot(context: Context, snapshot: Snapshot) {
        prefs(context).edit()
            .putString(KEY_JSON, snapshot.toJson())
            .putBoolean(KEY_PAIRED, snapshot.paired)
            .apply()
    }

    fun selectedIndex(context: Context): Int = prefs(context).getInt(KEY_INDEX, 0)

    fun cycleIndex(context: Context, listCount: Int): Int {
        if (listCount <= 0) return 0
        val next = (selectedIndex(context) + 1) % listCount
        prefs(context).edit().putInt(KEY_INDEX, next).apply()
        return next
    }

    // ---- identity ----------------------------------------------------------

    private fun deviceId(context: Context): String {
        val stored = prefs(context).getString(KEY_DEVICE_ID, null)
        if (!stored.isNullOrBlank()) return stored
        val fresh = UUID.randomUUID().toString()
        prefs(context).edit().putString(KEY_DEVICE_ID, fresh).apply()
        return fresh
    }

    private fun deviceSecret(context: Context): String {
        val stored = prefs(context).getString(KEY_DEVICE_SECRET, null)
        if (!stored.isNullOrBlank()) return stored
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val fresh = bytes.joinToString("") { String.format("%02x", it) }
        prefs(context).edit().putString(KEY_DEVICE_SECRET, fresh).apply()
        return fresh
    }

    fun isPaired(context: Context): Boolean = prefs(context).getBoolean(KEY_PAIRED, false)

    fun pairingCode(context: Context): String? = prefs(context).getString(KEY_CODE, null)

    fun pairingCodeExpiresAt(context: Context): Long = prefs(context).getLong(KEY_CODE_EXPIRES, 0L)

    private fun saveRegistration(context: Context, code: String, expiresInSeconds: Int, paired: Boolean) {
        prefs(context).edit()
            .putString(KEY_CODE, code)
            .putLong(KEY_CODE_EXPIRES, System.currentTimeMillis() + expiresInSeconds * 1000L)
            .putBoolean(KEY_PAIRED, paired)
            .apply()
    }

    /** Registers this phone (or refreshes its pairing code) and returns the code, or null. */
    fun register(context: Context): String? {
        val body = JSONObject()
            .put("deviceId", deviceId(context))
            .put("secret", deviceSecret(context))
            .toString()
        val response = request("POST", REGISTER_URL, body) ?: return null
        if (response.first != 200) return null
        return try {
            val json = JSONObject(response.second)
            val code = json.optString("code")
            if (code.isBlank()) {
                null
            } else {
                saveRegistration(context, code, json.optInt("expiresIn", 900), json.optBoolean("paired", false))
                code
            }
        } catch (e: Exception) {
            null
        }
    }

    fun ensureRegistration(context: Context): String? {
        val code = pairingCode(context)
        val expires = pairingCodeExpiresAt(context)
        if (!code.isNullOrBlank() && System.currentTimeMillis() < expires - 60_000L) return code
        return register(context)
    }

    // ---- reading -----------------------------------------------------------

    fun refresh(context: Context): Boolean {
        val url = READ_URL + "?device=" + deviceId(context) + "&key=" + deviceSecret(context) +
            "&t=" + System.currentTimeMillis()
        val response = request("GET", url, null) ?: return false
        if (response.first != 200) return false
        return try {
            val server = parse(response.second)
            val ops = pendingOps(context)
            val merged = if (ops.isEmpty()) server else ops.fold(server) { acc, op -> applyOp(acc, op) }
            saveSnapshot(context, merged)
            true
        } catch (e: Exception) {
            false
        }
    }

    // ---- editing -----------------------------------------------------------

    fun pendingOps(context: Context): List<JSONObject> {
        val raw = prefs(context).getString(KEY_OPS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optJSONObject(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun savePendingOps(context: Context, ops: List<JSONObject>) {
        val array = JSONArray()
        ops.forEach { array.put(it) }
        prefs(context).edit().putString(KEY_OPS, array.toString()).apply()
    }

    /** Applies one edit locally, queues it for the server, and returns the new copy. */
    fun edit(context: Context, op: JSONObject): Snapshot {
        val current = snapshot(context) ?: Snapshot.empty()
        val updated = applyOp(current, op)
        saveSnapshot(context, updated)
        savePendingOps(context, pendingOps(context) + op)
        return updated
    }

    /**
     * Pushes the local copy with the revision this phone last saw. A 409 means the other side
     * wrote in between: replay the queued edits on top of its copy and try again.
     */
    fun push(context: Context): Boolean {
        var current = snapshot(context) ?: return false
        var attempt = 0
        while (attempt < 3) {
            val body = JSONObject()
                .put("deviceId", deviceId(context))
                .put("secret", deviceSecret(context))
                .put("baseRev", current.rev)
                .put("data", current.payloadJson())
                .toString()
            val response = request("POST", PUSH_URL, body) ?: return false
            if (response.first == 200) {
                try {
                    saveSnapshot(context, parse(response.second))
                    savePendingOps(context, emptyList())
                } catch (e: Exception) {
                    return false
                }
                return true
            }
            if (response.first != 409) return false
            val merged = try {
                var next = parse(response.second)
                for (op in pendingOps(context)) next = applyOp(next, op)
                next
            } catch (e: Exception) {
                return false
            }
            saveSnapshot(context, merged)
            current = merged
            attempt++
        }
        return false
    }

    // ---- operations --------------------------------------------------------

    fun opSetDone(listId: String, itemId: String, done: Boolean): JSONObject =
        JSONObject().put("type", "setDone").put("listId", listId).put("itemId", itemId).put("done", done)

    fun opAddItem(listId: String, itemId: String, text: String): JSONObject =
        JSONObject().put("type", "add").put("listId", listId).put("itemId", itemId).put("text", text)

    fun opSetText(listId: String, itemId: String, text: String): JSONObject =
        JSONObject().put("type", "setText").put("listId", listId).put("itemId", itemId).put("text", text)

    fun opDeleteItem(listId: String, itemId: String): JSONObject =
        JSONObject().put("type", "delete").put("listId", listId).put("itemId", itemId)

    fun opSetReminder(itemId: String, text: String, whenText: String): JSONObject =
        JSONObject().put("type", "setReminder").put("itemId", itemId).put("text", text).put("when", whenText)

    fun opDeleteReminder(itemId: String): JSONObject =
        JSONObject().put("type", "deleteReminder").put("itemId", itemId)

    fun applyOp(snapshot: Snapshot, op: JSONObject): Snapshot {
        val type = op.optString("type")
        val listId = op.optString("listId")
        val itemId = op.optString("itemId")
        val text = op.optString("text").trim()
        var lists = snapshot.lists
        var reminders = snapshot.reminders

        when (type) {
            "setDone" -> lists = lists.map { list ->
                if (list.id != listId) list
                else list.copy(items = list.items.map {
                    if (it.id == itemId) it.copy(done = op.optBoolean("done")) else it
                })
            }
            "add" -> if (text.isNotEmpty()) {
                if (lists.any { it.id == listId }) {
                    lists = lists.map { list ->
                        if (list.id != listId || list.items.any { it.id == itemId }) list
                        else list.copy(items = list.items + WItem(itemId, text, false))
                    }
                } else {
                    lists = lists + WList(
                        listId.ifBlank { "lists" },
                        "Lists",
                        listOf(WItem(itemId, text, false))
                    )
                }
            }
            "setText" -> if (text.isNotEmpty()) {
                lists = lists.map { list ->
                    if (list.id != listId) list
                    else list.copy(items = list.items.map {
                        if (it.id == itemId) it.copy(text = text) else it
                    })
                }
            }
            "delete" -> lists = lists.map { list ->
                if (list.id != listId) list
                else list.copy(items = list.items.filterNot { it.id == itemId })
            }
            "setReminder" -> if (text.isNotEmpty()) {
                val whenText = op.optString("when").trim()
                val existing = reminders.firstOrNull { it.id == itemId }
                reminders = if (existing == null) {
                    reminders + WReminder(itemId, text, whenText)
                } else {
                    reminders.map { if (it.id == itemId) WReminder(itemId, text, whenText) else it }
                }
            }
            "deleteReminder" -> reminders = reminders.filterNot { it.id == itemId }
        }

        return snapshot.copy(lists = lists, reminders = reminders)
    }

    // ---- parsing -----------------------------------------------------------

    fun parse(json: String): Snapshot {
        val root = JSONObject(json)

        val lists = mutableListOf<WList>()
        val listsJson = root.optJSONArray("lists")
        if (listsJson != null) {
            for (i in 0 until listsJson.length()) {
                val listJson = listsJson.optJSONObject(i) ?: continue
                val listId = listJson.optString("id").ifBlank { "list" + i }
                val name = listJson.optString("name").ifBlank { listJson.optString("id") }
                val items = mutableListOf<WItem>()
                val itemsJson = listJson.optJSONArray("items")
                if (itemsJson != null) {
                    for (j in 0 until itemsJson.length()) {
                        val itemJson = itemsJson.optJSONObject(j) ?: continue
                        items.add(
                            WItem(
                                itemJson.optString("id").ifBlank { listId + "-" + j },
                                itemJson.optString("text"),
                                itemJson.optBoolean("done", false)
                            )
                        )
                    }
                }
                lists.add(WList(listId, name, items))
            }
        }

        val reminders = mutableListOf<WReminder>()
        val remindersJson = root.optJSONArray("reminders")
        if (remindersJson != null) {
            for (i in 0 until remindersJson.length()) {
                val reminderJson = remindersJson.optJSONObject(i) ?: continue
                reminders.add(
                    WReminder(
                        reminderJson.optString("id").ifBlank { "reminder" + i },
                        reminderJson.optString("text"),
                        reminderJson.optString("when")
                    )
                )
            }
        }

        return Snapshot(
            root.optInt("rev", 0),
            root.optString("updated"),
            root.optBoolean("paired", true),
            lists,
            reminders
        )
    }

    /** "2026-12-22T04:52:36.206Z" -> "Updated 22 Dec, 10:22 am", in the phone's timezone. */
    fun prettyUpdated(raw: String): String {
        if (raw.isBlank()) return ""
        return try {
            val local = OffsetDateTime.parse(raw).atZoneSameInstant(ZoneId.systemDefault())
            val format = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.US)
            "Updated " + format.format(local)
        } catch (e: Exception) {
            "Updated " + raw.replace("T", " ").take(16)
        }
    }

    // ---- http --------------------------------------------------------------

    private fun request(method: String, url: String, body: String?): Pair<Int, String>? {
        var connection: HttpURLConnection? = null
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            connection = conn
            conn.requestMethod = method
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.setRequestProperty("Cache-Control", "no-cache")
            conn.setRequestProperty("User-Agent", "instinct-widget")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            code to text
        } catch (e: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
