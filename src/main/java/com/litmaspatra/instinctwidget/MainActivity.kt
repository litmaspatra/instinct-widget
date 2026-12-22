package com.litmaspatra.instinctwidget

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Pairing code, a preview of what the widget shows, and a refresh button. */
class MainActivity : Activity() {

    private lateinit var listContainer: LinearLayout
    private lateinit var pairBox: LinearLayout
    private lateinit var pairCode: TextView
    private lateinit var pairHint: TextView
    private lateinit var status: TextView
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#0F1116"))
        val pad = dp(20)
        root.setPadding(pad, pad, pad, pad)

        val title = TextView(this)
        title.text = "Instinct Widget"
        title.setTextColor(Color.WHITE)
        title.textSize = 22f
        title.setTypeface(Typeface.DEFAULT_BOLD)
        root.addView(title)

        val subtitle = TextView(this)
        subtitle.text = "Your lists and reminders, written from the Instinct chat."
        subtitle.setTextColor(Color.parseColor("#9AA0AA"))
        subtitle.textSize = 13f
        subtitle.setPadding(0, dp(6), 0, dp(16))
        root.addView(subtitle)

        pairBox = LinearLayout(this)
        pairBox.orientation = LinearLayout.VERTICAL
        pairBox.setBackgroundColor(Color.parseColor("#161A21"))
        pairBox.setPadding(dp(14), dp(12), dp(14), dp(14))
        pairBox.visibility = View.GONE

        val pairHeading = TextView(this)
        pairHeading.text = "PAIR THIS PHONE"
        pairHeading.setTextColor(Color.parseColor("#8D96A3"))
        pairHeading.textSize = 10f
        pairHeading.letterSpacing = 0.12f
        pairBox.addView(pairHeading)

        pairCode = TextView(this)
        pairCode.setTextColor(Color.WHITE)
        pairCode.textSize = 34f
        pairCode.typeface = Typeface.MONOSPACE
        pairCode.letterSpacing = 0.08f
        pairCode.setPadding(0, dp(6), 0, dp(6))
        pairBox.addView(pairCode)

        pairHint = TextView(this)
        pairHint.setTextColor(Color.parseColor("#9AA0AA"))
        pairHint.textSize = 12f
        pairBox.addView(pairHint)

        root.addView(
            pairBox,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        )

        val refresh = Button(this)
        refresh.text = "Refresh now"
        refresh.setOnClickListener { refreshNow() }
        root.addView(refresh)

        status = TextView(this)
        status.setTextColor(Color.parseColor("#8A8F98"))
        status.textSize = 12f
        status.setPadding(0, dp(10), 0, dp(10))
        root.addView(status)

        listContainer = LinearLayout(this)
        listContainer.orientation = LinearLayout.VERTICAL

        val scroll = ScrollView(this)
        scroll.addView(
            listContainer,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(
            scroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        setContentView(root)

        RefreshWorker.schedule(this)
        render()
        // First run: make this phone's identity and ask for a pairing code.
        Thread {
            Store.ensureRegistration(applicationContext)
            Store.refresh(applicationContext)
            runOnUiThread {
                render()
                WidgetRender.updateAll(applicationContext)
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        render()
        if (Store.isPaired(this)) refreshNow()
    }

    private fun refreshNow() {
        if (busy) return
        busy = true
        status.text = "Refreshing..."
        Thread {
            if (!Store.isPaired(applicationContext)) {
                Store.ensureRegistration(applicationContext)
            }
            val ok = Store.refresh(applicationContext)
            runOnUiThread {
                busy = false
                status.text = when {
                    ok && Store.isPaired(applicationContext) -> "Updated from Instinct."
                    ok -> "Waiting for the pairing to be completed."
                    else -> "Could not reach the server. Showing the last saved copy."
                }
                render()
                WidgetRender.updateAll(applicationContext)
            }
        }.start()
    }

    private fun render() {
        val paired = Store.isPaired(this)
        val code = Store.pairingCode(this)

        if (paired) {
            pairBox.visibility = View.GONE
        } else if (!code.isNullOrBlank()) {
            pairBox.visibility = View.VISIBLE
            pairCode.text = code
            val minutes = ((Store.pairingCodeExpiresAt(this) - System.currentTimeMillis()) / 60000L)
                .coerceAtLeast(0L)
            pairHint.text = if (minutes > 0) {
                "Send this code to Instinct in the chat. It works for about $minutes more " +
                    "minutes, then tap Refresh now for a new one. Tap the code to copy it."
            } else {
                "This code has expired. Tap Refresh now for a new one."
            }
            pairCode.setOnClickListener { copyCode(code) }
        } else {
            pairBox.visibility = View.VISIBLE
            pairCode.text = "\u2013 \u2013 \u2013"
            pairHint.text = "No pairing code yet. Tap Refresh now to get one."
            pairCode.setOnClickListener(null)
        }

        listContainer.removeAllViews()
        val snapshot = Store.snapshot(this)
        if (snapshot == null) {
            if (paired) {
                listContainer.addView(body("No data saved yet. Tap Refresh now.", "#9AA0AA", 13f))
            } else {
                listContainer.addView(
                    body("Waiting for the pairing to be completed.", "#9AA0AA", 13f)
                )
            }
            listContainer.addView(heading("How this works"))
            listContainer.addView(body(HELP, "#9AA0AA", 13f))
            return
        }

        if (snapshot.updated.isNotBlank()) {
            listContainer.addView(body(Store.prettyUpdated(snapshot.updated), "#5D6672", 11f))
        }

        for (list in snapshot.lists) {
            listContainer.addView(heading(list.name))
            if (list.items.isEmpty()) {
                listContainer.addView(body("Empty", "#6E7783", 13f))
            }
            for (item in list.items) {
                val line = body(
                    "\u2022 " + item.text,
                    if (item.done) "#6E7783" else "#E7E9EC",
                    14f
                )
                if (item.done) {
                    val struck = SpannableString(line.text)
                    struck.setSpan(
                        StrikethroughSpan(),
                        0,
                        struck.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    line.text = struck
                }
                listContainer.addView(line)
            }
        }

        listContainer.addView(heading("Reminders"))
        if (snapshot.reminders.isEmpty()) {
            listContainer.addView(body("Nothing due", "#6E7783", 13f))
        }
        for (reminder in snapshot.reminders) {
            val whenText = if (reminder.whenText.isBlank()) "" else "  \u00B7  " + reminder.whenText
            listContainer.addView(body("\u2022 " + reminder.text + whenText, "#E7E9EC", 14f))
        }

        listContainer.addView(heading("How this works"))
        listContainer.addView(body(HELP, "#9AA0AA", 13f))
    }

    private fun copyCode(code: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Instinct pairing code", code))
        Toast.makeText(this, "Code copied", Toast.LENGTH_SHORT).show()
    }

    private fun heading(text: String): TextView {
        val view = TextView(this)
        view.text = text
        view.setTextColor(Color.parseColor("#FFFFFF"))
        view.textSize = 16f
        view.setTypeface(Typeface.DEFAULT_BOLD)
        view.setPadding(0, dp(18), 0, dp(6))
        return view
    }

    private fun body(text: String, color: String, size: Float): TextView {
        val view = TextView(this)
        view.text = text
        view.setTextColor(Color.parseColor(color))
        view.textSize = size
        view.setPadding(0, dp(2), 0, dp(2))
        return view
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val HELP =
            "1. Long-press an empty spot on your home screen and pick Widgets.\n" +
                "2. Find Instinct Widget and drag it onto the screen.\n" +
                "3. Tap the title to switch lists. Tap the refresh arrow for the latest copy.\n\n" +
                "The widget reads this phone's own list from a private endpoint. " +
                "To change what it shows, tell Instinct in the chat."
    }
}
