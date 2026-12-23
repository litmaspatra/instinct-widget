package com.litmaspatra.instinctwidget

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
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

    private const val PREFS = "instinct_widget"
    private const val KEY_JSON = "json"
    private const val KEY_INDEX = "list_index"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_DEVICE_SECRET = "device_secret"
    private const val KEY_CODE = "pair_code"
    private const val KEY_CODE_EXPIRES = "pair_code_expires"
    private const val KEY_PAIRED = "paired"
    private const val KEY_OPS = "pending_ops"
    private const val KEY_UNDO = "undo"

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

    /** The device id and device secret, created on first use and kept in app-private storage. */
    fun identity(context: Context): Pair<String, String> = deviceId(context) to deviceSecret(context)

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
        val registration = Transports.current.register(context) ?: return null
        saveRegistration(context, registration.code, registration.expiresIn, registration.paired)
        return registration.code
    }

    fun ensureRegistration(context: Context): String? {
        val code = pairingCode(context)
        val expires = pairingCodeExpiresAt(context)
        if (!code.isNullOrBlank() && System.currentTimeMillis() < expires - 60_000L) return code
        return register(context)
    }

    // ---- reading -----------------------------------------------------------

    fun refresh(context: Context): Boolean {
        val server = Transports.current.read(context) ?: return false
        val ops = pendingOps(context)
        val merged = if (ops.isEmpty()) server else ops.fold(server) { acc, op -> applyOp(acc, op) }
        saveSnapshot(context, merged)
        return true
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
     * Pushes the local copy with the revision this phone last saw. A conflict means the other
     * side wrote in between: replay the queued edits on top of its copy and try again.
     */
    fun push(context: Context): Boolean {
        var current = snapshot(context) ?: return false
        var attempt = 0
        while (attempt < 3) {
            when (val result = Transports.current.push(context, current)) {
                is PushResult.Ok -> {
                    saveSnapshot(context, result.snapshot)
                    savePendingOps(context, emptyList())
                    return true
                }
                is PushResult.Conflict -> {
                    var merged = result.snapshot
                    for (op in pendingOps(context)) merged = applyOp(merged, op)
                    saveSnapshot(context, merged)
                    current = merged
                    attempt++
                }
                PushResult.NotPaired, PushResult.Failed -> return false
            }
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

    fun opAddItemAt(listId: String, itemId: String, text: String, index: Int): JSONObject =
        JSONObject().put("type", "add").put("listId", listId).put("itemId", itemId)
            .put("text", text).put("index", index)

    fun opMoveItem(listId: String, itemId: String, delta: Int): JSONObject =
        JSONObject().put("type", "move").put("listId", listId).put("itemId", itemId).put("delta", delta)

    fun opAddList(listId: String, name: String): JSONObject =
        JSONObject().put("type", "addList").put("listId", listId).put("name", name)

    fun opRenameList(listId: String, name: String): JSONObject =
        JSONObject().put("type", "renameList").put("listId", listId).put("name", name)

    fun opDeleteList(listId: String): JSONObject =
        JSONObject().put("type", "deleteList").put("listId", listId)

    // ---- undo --------------------------------------------------------------

    fun rememberUndo(context: Context, listId: String, item: WItem, index: Int) {
        prefs(context).edit()
            .putString(
                KEY_UNDO,
                JSONObject().put("listId", listId).put("id", item.id).put("text", item.text)
                    .put("done", item.done).put("index", index).toString()
            )
            .apply()
    }

    fun undo(context: Context): JSONObject? {
        val raw = prefs(context).getString(KEY_UNDO, null) ?: return null
        return try {
            JSONObject(raw)
        } catch (e: Exception) {
            null
        }
    }

    fun clearUndo(context: Context) {
        prefs(context).edit().remove(KEY_UNDO).apply()
    }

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
                        else {
                            val index = op.optInt("index", -1)
                            val items = list.items.toMutableList()
                            if (index in 0..items.size) items.add(index, WItem(itemId, text, false))
                            else items.add(WItem(itemId, text, false))
                            list.copy(items = items)
                        }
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
            "move" -> {
                val delta = op.optInt("delta", 0)
                lists = lists.map { list ->
                    if (list.id != listId) list
                    else {
                        val items = list.items.toMutableList()
                        val from = items.indexOfFirst { it.id == itemId }
                        val to = from + delta
                        if (from >= 0 && to in items.indices) {
                            val moved = items.removeAt(from)
                            items.add(to, moved)
                        }
                        list.copy(items = items)
                    }
                }
            }
            "addList" -> {
                val name = op.optString("name").trim()
                if (name.isNotEmpty() && lists.none { it.id == listId }) {
                    lists = lists + WList(listId, name, emptyList())
                }
            }
            "renameList" -> {
                val name = op.optString("name").trim()
                if (name.isNotEmpty()) {
                    lists = lists.map { if (it.id == listId) it.copy(name = name) else it }
                }
            }
            "deleteList" -> if (lists.size > 1) {
                lists = lists.filterNot { it.id == listId }
            }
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

}
