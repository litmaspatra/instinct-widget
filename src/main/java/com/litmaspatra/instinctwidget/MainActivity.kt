package com.litmaspatra.instinctwidget

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** A preview of what the widget shows, plus a refresh button. Nothing else. */
class MainActivity : Activity() {

    private lateinit var listContainer: LinearLayout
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
        subtitle.text = "Your lists and reminders, updated from the Instinct chat."
        subtitle.setTextColor(Color.parseColor("#9AA0AA"))
        subtitle.textSize = 13f
        subtitle.setPadding(0, dp(6), 0, dp(16))
        root.addView(subtitle)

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
        if (Store.cachedJson(this) == null) refreshNow()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun refreshNow() {
        if (busy) return
        busy = true
        status.text = "Refreshing..."
        Thread {
            val ok = Store.refresh(applicationContext)
            runOnUiThread {
                busy = false
                status.text = if (ok) {
                    "Updated from GitHub."
                } else {
                    "Could not reach GitHub. Showing the last saved copy."
                }
                render()
                WidgetRender.updateAll(applicationContext)
            }
        }.start()
    }

    private fun render() {
        listContainer.removeAllViews()
        val snapshot = Store.snapshot(this)
        if (snapshot == null) {
            listContainer.addView(body("No data saved yet. Tap Refresh now.", "#9AA0AA", 13f))
            listContainer.addView(heading("How this works"))
            listContainer.addView(body(HELP, "#9AA0AA", 13f))
            return
        }

        if (snapshot.updated.isNotBlank()) {
            val shown = snapshot.updated.replace("T", " ").replace("+05:30", "")
            listContainer.addView(body("Updated " + shown.take(16), "#5D6672", 11f))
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
                "The widget reads data/lists.json from github.com/litmaspatra/instinct-widget. " +
                "To change what it shows, tell Instinct in the chat. The widget picks up the new " +
                "file within 15 minutes, or right away when you tap refresh."
    }
}
