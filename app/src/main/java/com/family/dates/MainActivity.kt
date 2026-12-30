package com.family.dates

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.format.DateFormat
import android.util.Log
import android.widget.*
import org.json.JSONException
import java.io.IOException
import java.time.DateTimeException
import java.time.LocalDate
import java.time.MonthDay

private const val TAG = "DatesApp"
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
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
        }
        fun row(vararg buttons: Pair<String, () -> Unit>) {
            val buttonRow = LinearLayout(this)
            buttons.forEach { (title, action) ->
                buttonRow.addView(Button(this).apply { text = title; setOnClickListener { action() } },
                    LinearLayout.LayoutParams(0, -2, 1f))
            }
            root.addView(buttonRow)
        }
        row("Add" to { edit(null) }, "Import" to { pick(IMPORT) },
            "Back up" to { pick(BACKUP) }, "Restore" to { pick(RESTORE) })
        row(
            "Test notification" to {
                if (!notifyToday(this)) toast("No dates today")
            },
            "Time" to { pickReminderTime() },
            "Sound" to { soundSettings() }
        )

        search = EditText(this).apply { hint = "Search name" }
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(editable: Editable?) = refresh()
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {}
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
        listView.setOnItemClickListener { _, _, position, _ -> edit(shown[position]) }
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

    private fun Int.dp(): Int = (this * resources.displayMetrics.density).toInt()

    private fun edit(entry: Entry?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 8.dp(), 20.dp(), 0)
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
        val typeLabels = EntryType.entries.map { it.label }
        type.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, typeLabels)
        type.setSelection(EntryType.entries.indexOf(entry?.type).coerceAtLeast(0))
        box.addView(type)
        val review = CheckBox(this).apply { text = "Needs review"; isChecked = entry?.review == true }
        box.addView(review)

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (entry == null) "Add date" else "Edit date")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Save") { _, _ ->
                val parsedDay = day.text.toString().toIntOrNull() ?: 0
                val parsedMonth = month.text.toString().toIntOrNull() ?: 0
                val rawYear = year.text.toString().trim()
                val parsedYear = rawYear.toIntOrNull()
                val invalidYear = rawYear.isNotEmpty() && (parsedYear == null || parsedYear !in 1..9999)
                if (name.text.isBlank() || runCatching { MonthDay.of(parsedMonth, parsedDay) }.isFailure) {
                    toast("Not saved: check name, day and month")
                } else if (invalidYear) {
                    toast("Not saved: year must be a number between 1 and 9999")
                } else {
                    val selectedType = EntryType.entries[type.selectedItemPosition]
                    val updated = Entry(
                        name = name.text.toString().trim(),
                        day = parsedDay,
                        month = parsedMonth,
                        year = parsedYear,
                        type = selectedType,
                        review = review.isChecked,
                        id = entry?.id ?: java.util.UUID.randomUUID().toString()
                    )
                    val index = if (entry != null) all.indexOfFirst { it.id == entry.id } else -1
                    if (index >= 0) all[index] = updated else all.add(updated)
                    commit()
                }
            }
            .setNegativeButton("Cancel", null)
        if (entry != null) dialog.setNeutralButton("Delete") { _, _ ->
            confirm("Delete ${entry.name}?") {
                val removed = all.removeAll { it.id == entry.id }
                if (removed) {
                    commit()
                } else {
                    toast("Entry was already removed")
                }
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

    private fun pickReminderTime() {
        val current = ReminderPrefs.load(this)
        TimePickerDialog(
            this,
            { _, hour, minute ->
                ReminderPrefs.save(this, hour, minute)
                schedule(this)
                toast("Daily reminder set for ${ReminderTime(hour, minute).formatted()}")
            },
            current.hour,
            current.minute,
            DateFormat.is24HourFormat(this)
        ).show()
    }

    private fun soundSettings() {
        startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channelId()))
    }

    private fun pick(requestCode: Int) {
        val intent = if (requestCode == BACKUP)
            Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "dates-backup-${LocalDate.now()}.json")
        else Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
        startActivityForResult(intent.addCategory(Intent.CATEGORY_OPENABLE), requestCode)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        try {
            if (requestCode == BACKUP) {
                val stream = contentResolver.openOutputStream(uri, "wt")
                    ?: throw IOException("Unable to open output stream for $uri")
                stream.use { it.write(Store.toJson(all).toByteArray()) }
                toast("Backup saved")
                return
            }
            val stream = contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open input stream for $uri")
            val text = stream.use { it.reader().readText() }
            if (requestCode == IMPORT) {
                val existingKeys = all.map { it.duplicateKey() }.toSet()
                val imported = Store.parseIcs(text).filter { it.duplicateKey() !in existingKeys }
                all.addAll(imported)
                commit()
                toast("Added ${imported.size} entries")
            } else {
                val restored = Store.parse(text)
                confirm("Replace everything with ${restored.size} entries from this backup?") {
                    all = restored
                    commit()
                }
            }
        } catch (exception: JSONException) {
            Log.e(TAG, "Invalid JSON in file", exception)
            toast("Invalid backup file format")
        } catch (exception: IllegalArgumentException) {
            Log.e(TAG, "Invalid entry data in file", exception)
            toast(exception.message ?: "Invalid data in file")
        } catch (exception: DateTimeException) {
            Log.e(TAG, "Invalid date in file", exception)
            toast("Invalid date found in file")
        } catch (exception: IOException) {
            Log.e(TAG, "File I/O failed", exception)
            toast("Could not read or write that file")
        } catch (exception: Exception) {
            Log.e(TAG, "Unexpected file error", exception)
            toast("Could not process that file")
        }
    }
}
