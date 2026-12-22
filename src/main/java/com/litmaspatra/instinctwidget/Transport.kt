package com.litmaspatra.instinctwidget

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The one seam between the widget and however its copy travels.
 *
 * Everything above this line (the widget, the list view, the edit screen, the operations and
 * their conflict handling) works on [Snapshot] and knows nothing about the network. Everything
 * below it is transport: today a plain HTTPS call to the lists endpoint, later also a push that
 * says "the list changed, refresh now" without the widget or the endpoint changing.
 *
 * To swap it, implement [ListTransport] and assign it to [Transports.current]. The endpoint
 * contract stays as it is: register, read, push with a base revision.
 */
interface ListTransport {
    /** Gets a pairing code for this phone, or null when the endpoint could not be reached. */
    fun register(context: Context): Registration?

    /** Fetches the current copy, or null when it could not be reached. */
    fun read(context: Context): Snapshot?

    /** Sends a copy with the revision this phone last saw. */
    fun push(context: Context, snapshot: Snapshot): PushResult
}

data class Registration(val code: String, val expiresIn: Int, val paired: Boolean)

sealed class PushResult {
    data class Ok(val snapshot: Snapshot) : PushResult()
    data class Conflict(val snapshot: Snapshot) : PushResult()
    object NotPaired : PushResult()
    object Failed : PushResult()
}

object Transports {
    @Volatile
    var current: ListTransport = HttpTransport
}

/** The only implementation today: plain HTTPS against the lists endpoint. */
object HttpTransport : ListTransport {

    private const val BASE_URL = "https://instinct-widget.tankanapp.workers.dev"
    private const val REGISTER_URL = "$BASE_URL/register"
    private const val READ_URL = "$BASE_URL/read"
    private const val PUSH_URL = "$BASE_URL/push"

    override fun register(context: Context): Registration? {
        val identity = Store.identity(context)
        val body = JSONObject()
            .put("deviceId", identity.first)
            .put("secret", identity.second)
            .toString()
        val response = request("POST", REGISTER_URL, body) ?: return null
        if (response.first != 200) return null
        return try {
            val json = JSONObject(response.second)
            val code = json.optString("code")
            if (code.isBlank()) null
            else Registration(code, json.optInt("expiresIn", 900), json.optBoolean("paired", false))
        } catch (e: Exception) {
            null
        }
    }

    override fun read(context: Context): Snapshot? {
        val identity = Store.identity(context)
        val url = READ_URL + "?device=" + identity.first + "&key=" + identity.second +
            "&t=" + System.currentTimeMillis()
        val response = request("GET", url, null) ?: return null
        if (response.first != 200) return null
        return try {
            Store.parse(response.second)
        } catch (e: Exception) {
            null
        }
    }

    override fun push(context: Context, snapshot: Snapshot): PushResult {
        val identity = Store.identity(context)
        val body = JSONObject()
            .put("deviceId", identity.first)
            .put("secret", identity.second)
            .put("baseRev", snapshot.rev)
            .put("data", snapshot.payloadJson())
            .toString()
        val response = request("POST", PUSH_URL, body) ?: return PushResult.Failed
        return when (response.first) {
            200 -> try {
                PushResult.Ok(Store.parse(response.second))
            } catch (e: Exception) {
                PushResult.Failed
            }
            409 -> try {
                PushResult.Conflict(Store.parse(response.second))
            } catch (e: Exception) {
                PushResult.Failed
            }
            403 -> PushResult.NotPaired
            else -> PushResult.Failed
        }
    }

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
