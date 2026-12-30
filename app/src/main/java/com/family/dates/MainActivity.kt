package com.family.dates

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.widget.*
import java.time.LocalDate
import java.time.MonthDay

private const val IMPORT = 1
private const val BACKUP = 2
private const val RESTORE = 3

class MainActivity : Activity() {
    private lateinit var all: MutableList<Entry>
    private var shown = listOf<Entry>()
    private lateinit var search: EditText
    private lateinit var reviewOnly: CheckBox
    private lateinit var adapter: ArrayAdapter<String>

	override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        all = Store.load(this)
        createChannel(this)
        schedule(this)
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
        }
        fun row(vararg buttons: Pair<String, () -> Unit>) {
            val r = LinearLayout(this)
            buttons.forEach { (title, action) ->
                r.addView(Button(this).apply { text = title; setOnClickListener { action() } },
                    LinearLayout.LayoutParams(0, -2, 1f))
            }
            root.addView(r)
        }
        row("Add" to { edit(null) }, "Import" to { pick(IMPORT) },
            "Back up" to { pick(BACKUP) }, "Restore" to { pick(RESTORE) })
        row("Test notification" to { notifyToday(this) }, "Sound" to { soundSettings() })

        search = EditText(this).apply { hint = "Search name" }
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = refresh()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        root.addView(search)
        reviewOnly = CheckBox(this).apply {
            text = "Needs review only"
            setOnCheckedChangeListener { _, _ -> refresh() }
        }
        root.addView(reviewOnly)

        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf<String>())
        val listView = ListView(this)
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, i, _ -> edit(shown[i]) }
        root.addView(listView, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        refresh()
    }

    /** Upcoming dates first. */
    private fun refresh() {
        val now = LocalDate.now()
        val todayKey = now.monthValue * 100 + now.dayOfMonth
        shown = all.filter {
            it.name.contains(search.text, true) && (!reviewOnly.isChecked || it.review)
        }.sortedBy { (it.month * 100 + it.day - todayKey + 1300) % 1300 }
        adapter.clear()
        adapter.addAll(shown.map { it.label() })
    }

    private fun commit() { Store.save(this, all); refresh() }

    private fun edit(entry: Entry?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 0)
        }
        fun field(hintText: String, value: String, number: Boolean = true) = EditText(this).apply {
            hint = hintText
            setText(value)
            if (number) inputType = InputType.TYPE_CLASS_NUMBER
            box.addView(this)
        }
        val name = field("Name", entry?.name ?: "", false)
        val day = field("Day", entry?.day?.toString() ?: "")
        val month = field("Month (1-12)", entry?.month?.toString() ?: "")
        val year = field("Year (optional)", entry?.year?.toString() ?: "")
        val type = Spinner(this)
        type.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, TYPES)
        type.setSelection(TYPES.indexOf(entry?.type).coerceAtLeast(0))
        box.addView(type)
        val review = CheckBox(this).apply { text = "Needs review"; isChecked = entry?.review == true }
        box.addView(review)

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (entry == null) "Add date" else "Edit date")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Save") { _, _ ->
                val d = day.text.toString().toIntOrNull() ?: 0
                val m = month.text.toString().toIntOrNull() ?: 0
                if (name.text.isBlank() || runCatching { MonthDay.of(m, d) }.isFailure) {
                    toast("Not saved: check name, day and month")
                } else {
                    val new = Entry(name.text.toString().trim(), d, m,
                        year.text.toString().toIntOrNull(),
                        type.selectedItem as String, review.isChecked)
                    val i = all.indexOfFirst { it === entry }
                    if (i >= 0) all[i] = new else all.add(new)
                    commit()
                }
            }
            .setNegativeButton("Cancel", null)
        if (entry != null) dialog.setNeutralButton("Delete") { _, _ ->
            confirm("Delete ${entry.name}?") {
                all.removeAt(all.indexOfFirst { it === entry })
                commit()
            }
        }
        dialog.show()
    }

    private fun confirm(message: String, action: () -> Unit) {
        AlertDialog.Builder(this).setMessage(message)
            .setPositiveButton("Yes") { _, _ -> action() }
            .setNegativeButton("No", null).show()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun soundSettings() {
        startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channelId()))
    }

    private fun pick(code: Int) {
        val intent = if (code == BACKUP)
            Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "dates-backup-${LocalDate.now()}.json")
        else Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
        startActivityForResult(intent.addCategory(Intent.CATEGORY_OPENABLE), code)
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val uri: Uri = data?.data ?: return
        if (result != RESULT_OK) return
        try {
            if (code == BACKUP) {
                contentResolver.openOutputStream(uri, "wt")!!.use {
                    it.write(Store.toJson(all).toByteArray())
                }
                toast("Backup saved")
                return
            }
            val text = contentResolver.openInputStream(uri)!!.use { it.reader().readText() }
            if (code == IMPORT) {
                val new = Store.parseIcs(text).filter { it !in all }
                all.addAll(new)
                commit()
                toast("Added ${new.size} entries")
            } else {
                val restored = Store.parse(text)
                confirm("Replace everything with ${restored.size} entries from this backup?") {
                    all = restored
                    commit()
                }
            }
        } catch (e: Exception) {
            toast("Could not read or write that file")
        }
    }
}
