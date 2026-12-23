package com.litmaspatra.instinctwidget

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.UUID

/** Pairing, and the lists themselves: add, rename, delete. The items live on the widget. */
class MainActivity : Activity() {

    private lateinit var pairBox: LinearLayout
    private lateinit var pairCode: TextView
    private lateinit var pairHint: TextView
    private lateinit var listsBox: LinearLayout
    private lateinit var updatedLine: TextView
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
        status.setPadding(0, dp(10), 0, dp(4))
        root.addView(status)

        updatedLine = TextView(this)
        updatedLine.setTextColor(Color.parseColor("#5D6672"))
        updatedLine.textSize = 11f
        updatedLine.setPadding(0, 0, 0, dp(6))
        root.addView(updatedLine)

        val scroll = ScrollView(this)
        val scrollBody = LinearLayout(this)
        scrollBody.orientation = LinearLayout.VERTICAL

        listsBox = LinearLayout(this)
        listsBox.orientation = LinearLayout.VERTICAL
        scrollBody.addView(listsBox)

        val newList = Button(this)
        newList.text = "New list"
        newList.setOnClickListener { askForListName(null) }
        scrollBody.addView(newList)

        scroll.addView(scrollBody)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        setContentView(root)

        RefreshWorker.schedule(this)
        render()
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
            if (Store.isPaired(applicationContext)) Store.push(applicationContext)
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

        val snapshot = Store.snapshot(this)
        updatedLine.text = if (snapshot == null || snapshot.updated.isBlank()) {
            "Not synced yet"
        } else {
            Store.prettyUpdated(snapshot.updated)
        }

        listsBox.removeAllViews()
        val lists = snapshot?.lists ?: emptyList()
        if (lists.isEmpty()) {
            val empty = TextView(this)
            empty.text = if (paired) {
                "No lists yet. Add one below."
            } else {
                "Pair this phone first, then add a list."
            }
            empty.setTextColor(Color.parseColor("#6E7783"))
            empty.textSize = 13f
            empty.setPadding(0, dp(12), 0, dp(12))
            listsBox.addView(empty)
        }
        for (list in lists) {
            listsBox.addView(listRow(list))
        }
    }

    private fun listRow(list: WList): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = android.view.Gravity.CENTER_VERTICAL
        row.setPadding(0, dp(10), 0, dp(10))

        val name = TextView(this)
        name.text = list.name
        name.setTextColor(Color.WHITE)
        name.textSize = 16f
        name.setTypeface(Typeface.DEFAULT_BOLD)
        row.addView(
            name,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        val count = TextView(this)
        count.text = list.items.size.toString()
        count.setTextColor(Color.parseColor("#6E7783"))
        count.textSize = 12f
        count.setPadding(0, 0, dp(12), 0)
        row.addView(count)

        val rename = Button(this)
        rename.text = "Rename"
        rename.setOnClickListener { askForListName(list) }
        row.addView(rename)

        val delete = Button(this)
        delete.text = "Delete"
        delete.isEnabled = listsCount() > 1
        delete.setOnClickListener { confirmDeleteList(list) }
        row.addView(delete)

        return row
    }

    private fun listsCount(): Int = Store.snapshot(this)?.lists?.size ?: 0

    private fun askForListName(existing: WList?) {
        val input = EditText(this)
        input.setSingleLine(true)
        input.setText(existing?.name ?: "")
        input.setHint("List name")
        input.setTextColor(Color.parseColor("#E7E9EC"))
        input.setHintTextColor(Color.parseColor("#6E7783"))
        input.setPadding(dp(20), dp(8), dp(20), dp(8))

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "New list" else "Rename list")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    if (existing == null) {
                        Store.edit(this, Store.opAddList(UUID.randomUUID().toString(), name))
                    } else {
                        Store.edit(this, Store.opRenameList(existing.id, name))
                    }
                    afterEdit()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDeleteList(list: WList) {
        AlertDialog.Builder(this)
            .setTitle("Delete " + list.name + "?")
            .setMessage(
                if (list.items.isEmpty()) "The list is empty."
                else "Its " + list.items.size + " items go with it."
            )
            .setPositiveButton("Delete") { _, _ ->
                Store.edit(this, Store.opDeleteList(list.id))
                afterEdit()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun afterEdit() {
        render()
        WidgetRender.updateAll(this)
        val app = applicationContext
        Thread { Store.push(app) }.start()
    }

    private fun copyCode(code: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Instinct pairing code", code))
        Toast.makeText(this, "Code copied", Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
