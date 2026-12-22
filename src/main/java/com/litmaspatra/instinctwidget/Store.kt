package com.litmaspatra.instinctwidget

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

data class Item(val text: String, val done: Boolean)

data class TaskList(val name: String, val items: List<Item>)

data class Reminder(val text: String, val whenText: String)

data class Snapshot(
    val updated: String,
    val lists: List<TaskList>,
    val reminders: List<Reminder>,
    val paired: Boolean
)

/**
 * Talks to the private lists endpoint.
 *
 * The phone makes its own identity on first run: a random device id and a random device secret,
 * kept in app-private storage. It registers that identity once and shows a short pairing code;
 * the code is claimed on the other side, and only then does the phone's data start arriving.
 * The last good copy is kept on the phone, so the widget draws with no network.
 */
object Store {

    const val BASE_URL = "https://instinct-widget.tankanapp.workers.dev"
    private const val READ_URL = BASE_URL + "/read"
    private const val REGISTER_URL = BASE_URL + "/register"

    private const val PREFS = "instinct_widget"
    private const val KEY_JSON = "json"
    private const val KEY_INDEX = "list_index"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_DEVICE_SECRET = "device_secret"
    private const val KEY_CODE = "pair_code"
    private const val KEY_CODE_EXPIRES = "pair_code_expires"
    private const val KEY_PAIRED = "paired"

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

    fun pairingCode(context: Context): String? {
        val code = prefs(context).getString(KEY_CODE, null)
        if (code.isNullOrBlank()) return null
        return code
    }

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
        var connection: HttpURLConnection? = null
        return try {
            val body = JSONObject()
                .put("deviceId", deviceId(context))
                .put("secret", deviceSecret(context))
                .toString()
            val conn = URL(REGISTER_URL).openConnection() as HttpURLConnection
            connection = conn
            conn.requestMethod = "POST"
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("User-Agent", "instinct-widget")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                null
            } else {
                val response = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(response)
                val code = json.optString("code")
                if (code.isBlank()) {
                    null
                } else {
                    saveRegistration(
                        context,
                        code,
                        json.optInt("expiresIn", 900),
                        json.optBoolean("paired", false)
                    )
                    code
                }
            }
        } catch (e: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Makes sure the phone has an identity and a live pairing code.
     * Returns the code to show, or null when the endpoint could not be reached.
     */
    fun ensureRegistration(context: Context): String? {
        val code = pairingCode(context)
        val expires = pairingCodeExpiresAt(context)
        if (!code.isNullOrBlank() && System.currentTimeMillis() < expires - 60_000L) return code
        return register(context)
    }

    // ---- data --------------------------------------------------------------

    /** Fetches a fresh copy and stores it. Returns true only when a new copy was saved. */
    fun refresh(context: Context): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(
                READ_URL + "?device=" + deviceId(context) + "&key=" + deviceSecret(context) +
                    "&t=" + System.currentTimeMillis()
            )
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
                    val parsed = parse(body)
                    saveJson(context, body)
                    prefs(context).edit().putBoolean(KEY_PAIRED, parsed.paired).apply()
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

        return Snapshot(
            root.optString("updated"),
            lists,
            reminders,
            root.optBoolean("paired", false)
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
