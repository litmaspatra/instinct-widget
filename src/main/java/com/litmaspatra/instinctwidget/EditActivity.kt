package com.litmaspatra.instinctwidget

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.util.UUID

/** One small screen to add a task, rename one, or edit a reminder. Opened from the widget. */
class EditActivity : Activity() {

    private var mode = MODE_ADD
    private var listId = ""
    private var itemId = ""

    private lateinit var input: EditText
    private lateinit var whenInput: EditText
    private lateinit var delete: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = intent.getStringExtra("mode") ?: MODE_ADD
        listId = intent.getStringExtra("listId") ?: ""
        itemId = intent.getStringExtra("itemId") ?: ""

        val snapshot = Store.snapshot(this)
        val item = snapshot?.lists?.firstOrNull { it.id == listId }?.items?.firstOrNull { it.id == itemId }
        val reminder = snapshot?.reminders?.firstOrNull { it.id == itemId }

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#0F1116"))
        val pad = dp(20)
        root.setPadding(pad, pad, pad, pad)

        val title = TextView(this)
        title.text = when (mode) {
            MODE_EDIT -> "Edit task"
            MODE_REMINDER -> "Edit reminder"
            else -> "New task"
        }
        title.setTextColor(Color.WHITE)
        title.textSize = 20f
        title.setTypeface(Typeface.DEFAULT_BOLD)
        root.addView(title)

        input = EditText(this)
        input.setTextColor(Color.parseColor("#E7E9EC"))
        input.setHintTextColor(Color.parseColor("#6E7783"))
        input.hint = if (mode == MODE_REMINDER) "What is it about?" else "What needs doing?"
        input.textSize = 16f
        input.setSingleLine(mode != MODE_REMINDER)
        input.setText(
            when (mode) {
                MODE_EDIT -> item?.text ?: ""
                MODE_REMINDER -> reminder?.text ?: ""
                else -> ""
            }
        )
        root.addView(input)

        whenInput = EditText(this)
        whenInput.setTextColor(Color.parseColor("#E7E9EC"))
        whenInput.setHintTextColor(Color.parseColor("#6E7783"))
        whenInput.hint = "When, for example Wed 23 Dec, 7:00 pm"
        whenInput.textSize = 16f
        whenInput.setSingleLine(true)
        whenInput.setText(reminder?.whenText ?: "")
        whenInput.visibility = if (mode == MODE_REMINDER) View.VISIBLE else View.GONE
        root.addView(whenInput)

        val save = Button(this)
        save.text = "Save"
        save.setOnClickListener { save() }
        root.addView(save)

        val moveUp = Button(this)
        moveUp.text = "Move up"
        moveUp.visibility = if (mode == MODE_EDIT) View.VISIBLE else View.GONE
        moveUp.setOnClickListener { move(-1) }
        root.addView(moveUp)

        val moveDown = Button(this)
        moveDown.text = "Move down"
        moveDown.visibility = if (mode == MODE_EDIT) View.VISIBLE else View.GONE
        moveDown.setOnClickListener { move(1) }
        root.addView(moveDown)

        delete = Button(this)
        delete.text = "Delete"
        delete.visibility = if (mode == MODE_ADD) View.GONE else View.VISIBLE
        delete.setOnClickListener { remove() }
        root.addView(delete)

        val cancel = Button(this)
        cancel.text = "Cancel"
        cancel.setOnClickListener { finish() }
        root.addView(cancel)

        setContentView(root)
        if (mode != MODE_EDIT) {
            input.requestFocus()
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }
    }

    private fun save() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) {
            finish()
            return
        }
        val op = when (mode) {
            MODE_EDIT -> Store.opSetText(listId, itemId, text)
            MODE_REMINDER -> Store.opSetReminder(itemId, text, whenInput.text.toString().trim())
            else -> Store.opAddItem(listId, UUID.randomUUID().toString(), text)
        }
        Store.edit(this, op)
        WidgetRender.updateAll(this)
        finish()
        pushInBackground()
    }

    private fun move(delta: Int) {
        if (mode != MODE_EDIT) {
            finish()
            return
        }
        Store.edit(this, Store.opMoveItem(listId, itemId, delta))
        WidgetRender.updateAll(this)
        finish()
        pushInBackground()
    }

    private fun remove() {
        if (mode == MODE_EDIT) {
            val list = Store.snapshot(this)?.lists?.firstOrNull { it.id == listId }
            val index = list?.items?.indexOfFirst { it.id == itemId } ?: -1
            val item = list?.items?.getOrNull(index)
            if (item != null) Store.rememberUndo(this, listId, item, index)
        }
        val op = when (mode) {
            MODE_REMINDER -> Store.opDeleteReminder(itemId)
            else -> Store.opDeleteItem(listId, itemId)
        }
        Store.edit(this, op)
        WidgetRender.updateAll(this)
        finish()
        pushInBackground()
    }

    private fun pushInBackground() {
        val app = applicationContext
        Thread { Store.push(app) }.start()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val MODE_ADD = "add"
        const val MODE_EDIT = "edit"
        const val MODE_REMINDER = "reminder"

        fun addIntent(context: Context, listId: String): Intent =
            Intent(context, EditActivity::class.java)
                .putExtra("mode", MODE_ADD)
                .putExtra("listId", listId)

        fun editIntent(context: Context, listId: String, itemId: String): Intent =
            Intent(context, EditActivity::class.java)
                .putExtra("mode", MODE_EDIT)
                .putExtra("listId", listId)
                .putExtra("itemId", itemId)

        fun reminderIntent(context: Context, itemId: String): Intent =
            Intent(context, EditActivity::class.java)
                .putExtra("mode", MODE_REMINDER)
                .putExtra("itemId", itemId)
    }
}
