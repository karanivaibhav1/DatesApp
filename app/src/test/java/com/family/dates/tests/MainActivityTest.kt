package com.family.dates.tests

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TimePicker
import com.family.dates.Entry
import com.family.dates.EntryType
import com.family.dates.MainActivity
import com.family.dates.ReminderPrefs
import com.family.dates.ReminderTime
import com.family.dates.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.FileNotFoundException
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        File(context.filesDir, "dates.json").delete()
        context.getSharedPreferences("dates_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        ShadowToast.reset()
        ShadowDialog.reset()
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun launch(entries: List<Entry> = emptyList()): MainActivity {
        if (entries.isNotEmpty()) {
            Store.save(context, entries)
        }
        return Robolectric.buildActivity(MainActivity::class.java).setup().get()
    }

    private fun findViews(root: View): List<View> {
        val result = mutableListOf(root)
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                result.addAll(findViews(root.getChildAt(i)))
            }
        }
        return result
    }

    private fun MainActivity.findButton(label: String): Button =
        findViews(window.decorView).filterIsInstance<Button>().first { it.text.toString() == label }

    private fun MainActivity.findSearch(): EditText =
        findViews(window.decorView).filterIsInstance<EditText>().first()

    private fun MainActivity.findReviewOnlyCheckBox(): CheckBox =
        findViews(window.decorView).filterIsInstance<CheckBox>().first { it.text.toString() == "Needs review only" }

    private fun MainActivity.findListView(): ListView =
        findViews(window.decorView).filterIsInstance<ListView>().first()

    private fun AlertDialog.clickButton(which: Int) {
        getButton(which).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun AlertDialog.dialogContentRoot(): View {
        val customPanel = findViewById<ViewGroup>(android.R.id.custom)
        val scroll = findViews(customPanel).filterIsInstance<ScrollView>().first()
        return scroll.getChildAt(0)
    }

    @Test
    fun onCreate_requestsNotificationPermissionWhenNotGranted() {
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val activity = launch()
        val requested = shadowOf(activity).lastRequestedPermission
        assertNotNull(requested)
        assertEquals(Manifest.permission.POST_NOTIFICATIONS, requested.requestedPermissions[0])
    }

    @Test
    fun onCreate_sortsUpcomingDatesFirstAndFiltersBySearchAndReview() {
        val today = LocalDate.now()
        val soon = today.plusDays(2)
        val later = today.plusDays(10)
        val past = today.minusDays(5)

        val entries = listOf(
            Entry("Past Entry", past.dayOfMonth, past.monthValue, type = EntryType.BIRTHDAY),
            Entry("Later Review", later.dayOfMonth, later.monthValue, type = EntryType.ANNIVERSARY, review = true),
            Entry("Soon Normal", soon.dayOfMonth, soon.monthValue, type = EntryType.OCCASION),
            Entry("Soon Review", soon.dayOfMonth, soon.monthValue, type = EntryType.BIRTHDAY, review = true)
        )
        val activity = launch(entries)
        val listView = activity.findListView()
        assertEquals(4, listView.adapter.count)
        assertTrue(listView.adapter.getItem(0).toString().contains("Soon"))
        assertTrue(listView.adapter.getItem(3).toString().contains("Past Entry"))

        activity.findSearch().setText("review")
        assertEquals(2, listView.adapter.count)

        activity.findSearch().setText("")
        activity.findReviewOnlyCheckBox().isChecked = true
        assertEquals(2, listView.adapter.count)
        assertTrue(listView.adapter.getItem(0).toString().contains("Soon Review"))
        assertTrue(listView.adapter.getItem(1).toString().contains("Later Review"))
    }

    @Test
    fun testNotificationButton_showsToastWhenEmptyAndPostsWhenDateMatches() {
        val activity = launch()
        activity.findButton("Test notification").performClick()
        assertEquals("No dates today", ShadowToast.getTextOfLatestToast())

        val today = LocalDate.now()
        val activityWithEntry = launch(
            listOf(Entry("Today Person", today.dayOfMonth, today.monthValue, type = EntryType.BIRTHDAY))
        )
        ShadowToast.reset()
        activityWithEntry.findButton("Test notification").performClick()
        assertEquals(null, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun soundButton_opensNotificationChannelSettings() {
        val activity = launch()
        activity.findButton("Sound").performClick()
        val started = shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, started.action)
        assertEquals(activity.packageName, started.getStringExtra(Settings.EXTRA_APP_PACKAGE))
        assertEquals("daily_dates", started.getStringExtra(Settings.EXTRA_CHANNEL_ID))
    }

    @Test
    fun timeButton_opensPickerSavesReminderAndShowsToast() {
        val activity = launch()
        activity.findButton("Time").performClick()

        val pickerDialog = ShadowDialog.getLatestDialog() as TimePickerDialog
        val picker = findViews(pickerDialog.window!!.decorView).filterIsInstance<TimePicker>().first()
        picker.hour = 9
        picker.minute = 5
        pickerDialog.clickButton(DialogInterface.BUTTON_POSITIVE)

        assertEquals(ReminderTime(9, 5), ReminderPrefs.load(context))
        assertEquals("Daily reminder set for 09:05", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun addDialog_savesValidEntryAndRejectsInvalidInputs() {
        val activity = launch()

        // Invalid name / date
        activity.findButton("Add").performClick()
        var dialog = ShadowAlertDialog.getLatestAlertDialog()
        var root = dialog.dialogContentRoot()
        var fields = findViews(root).filterIsInstance<EditText>()
        fields[0].setText("")
        fields[1].setText("31")
        fields[2].setText("2")
        dialog.clickButton(DialogInterface.BUTTON_POSITIVE)
        assertEquals("Not saved: check name, day and month", ShadowToast.getTextOfLatestToast())
        assertTrue(Store.load(context).isEmpty())

        // Invalid year (out of range and non-numeric)
        activity.findButton("Add").performClick()
        dialog = ShadowAlertDialog.getLatestAlertDialog()
        fields = findViews(dialog.dialogContentRoot()).filterIsInstance<EditText>()
        fields[0].setText("Jane")
        fields[1].setText("10")
        fields[2].setText("5")
        fields[3].setText("10000")
        dialog.clickButton(DialogInterface.BUTTON_POSITIVE)
        assertEquals("Not saved: year must be a number between 1 and 9999", ShadowToast.getTextOfLatestToast())

        activity.findButton("Add").performClick()
        dialog = ShadowAlertDialog.getLatestAlertDialog()
        fields = findViews(dialog.dialogContentRoot()).filterIsInstance<EditText>()
        fields[0].setText("Jane")
        fields[1].setText("10")
        fields[2].setText("5")
        fields[3].setText("abc")
        dialog.clickButton(DialogInterface.BUTTON_POSITIVE)
        assertEquals("Not saved: year must be a number between 1 and 9999", ShadowToast.getTextOfLatestToast())

        // Valid entry
        activity.findButton("Add").performClick()
        dialog = ShadowAlertDialog.getLatestAlertDialog()
        root = dialog.dialogContentRoot()
        fields = findViews(root).filterIsInstance<EditText>()
        fields[0].setText("  Jane Doe ")
        fields[1].setText("14")
        fields[2].setText("5")
        fields[3].setText("1990")
        findViews(root).filterIsInstance<Spinner>().first().setSelection(EntryType.ANNIVERSARY.ordinal)
        findViews(root).filterIsInstance<CheckBox>().first().isChecked = true
        dialog.clickButton(DialogInterface.BUTTON_POSITIVE)

        val saved = Store.load(context)
        assertEquals(1, saved.size)
        assertEquals("Jane Doe", saved[0].name)
        assertEquals(14, saved[0].day)
        assertEquals(5, saved[0].month)
        assertEquals(1990, saved[0].year)
        assertEquals(EntryType.ANNIVERSARY, saved[0].type)
        assertTrue(saved[0].review)
        assertEquals(1, activity.findListView().adapter.count)
    }

    @Test
    fun editAndDeleteDialog_updatesAndDeletesEntry() {
        val existing = Entry("Alice", 20, 6, 1985, EntryType.BIRTHDAY, review = false, id = "alice-1")
        val activity = launch(listOf(existing))

        // Edit existing entry
        activity.findListView().performItemClick(null, 0, 0)
        var dialog = ShadowAlertDialog.getLatestAlertDialog()
        var root = dialog.dialogContentRoot()
        val fields = findViews(root).filterIsInstance<EditText>()
        assertEquals("Alice", fields[0].text.toString())
        fields[0].setText("Alice Updated")
        fields[3].setText("")
        dialog.clickButton(DialogInterface.BUTTON_POSITIVE)

        val afterEdit = Store.load(context)
        assertEquals(1, afterEdit.size)
        assertEquals("alice-1", afterEdit[0].id)
        assertEquals("Alice Updated", afterEdit[0].name)
        assertEquals(null, afterEdit[0].year)

        // Delete -> No keeps it
        activity.findListView().performItemClick(null, 0, 0)
        dialog = ShadowAlertDialog.getLatestAlertDialog()
        dialog.clickButton(DialogInterface.BUTTON_NEUTRAL)
        var confirmDialog = ShadowAlertDialog.getLatestAlertDialog()
        confirmDialog.clickButton(DialogInterface.BUTTON_NEGATIVE)
        assertEquals(1, Store.load(context).size)

        // Delete -> Yes removes it
        activity.findListView().performItemClick(null, 0, 0)
        dialog = ShadowAlertDialog.getLatestAlertDialog()
        dialog.clickButton(DialogInterface.BUTTON_NEUTRAL)
        confirmDialog = ShadowAlertDialog.getLatestAlertDialog()
        confirmDialog.clickButton(DialogInterface.BUTTON_POSITIVE)
        assertTrue(Store.load(context).isEmpty())
    }

    @Test
    fun pickButtons_launchDocumentIntents() {
        val activity = launch()

        activity.findButton("Import").performClick()
        var intent = shadowOf(activity).nextStartedActivityForResult.intent
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertEquals("*/*", intent.type)
        assertTrue(intent.hasCategory(Intent.CATEGORY_OPENABLE))

        activity.findButton("Back up").performClick()
        intent = shadowOf(activity).nextStartedActivityForResult.intent
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, intent.action)
        assertEquals("application/json", intent.type)
        assertTrue(intent.getStringExtra(Intent.EXTRA_TITLE)!!.startsWith("dates-backup-"))

        activity.findButton("Restore").performClick()
        intent = shadowOf(activity).nextStartedActivityForResult.intent
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
    }

    private fun MainActivity.deliverResult(buttonLabel: String, resultCode: Int, data: Intent?) {
        findButton(buttonLabel).performClick()
        val requestIntent = shadowOf(this).nextStartedActivityForResult.intent
        shadowOf(this).receiveResult(requestIntent, resultCode, data)
    }

    @Test
    fun onActivityResult_ignoresCanceledAndMissingData() {
        val activity = launch()
        activity.deliverResult("Import", Activity.RESULT_CANCELED, Intent().setData(Uri.parse("file:///nope")))
        activity.deliverResult("Import", Activity.RESULT_OK, null)
        activity.deliverResult("Import", Activity.RESULT_OK, Intent())
        assertEquals(null, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun onActivityResult_backupWritesJsonToUri() {
        val existing = Entry("Jane", 14, 5, 1990, EntryType.BIRTHDAY, id = "id-1")
        val activity = launch(listOf(existing))
        val targetFile = File(context.cacheDir, "backup-test.json")
        targetFile.delete()

        activity.deliverResult("Back up", Activity.RESULT_OK, Intent().setData(Uri.fromFile(targetFile)))
        assertEquals("Backup saved", ShadowToast.getTextOfLatestToast())
        assertEquals(listOf(existing), Store.parse(targetFile.readText()))
        targetFile.delete()
    }

    @Test
    fun onActivityResult_importAddsOnlyNewEntries() {
        val existing = Entry("Jane Doe", 14, 5, 1990, EntryType.BIRTHDAY, id = "id-1")
        val activity = launch(listOf(existing))

        val icsFile = File(context.cacheDir, "import-test.ics")
        icsFile.writeText(
            """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20260514
            SUMMARY:Birthday: jane doe
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20260820
            SUMMARY:Anniversary: Sam
            DESCRIPTION:2010
            END:VEVENT
            END:VCALENDAR
            """.trimIndent()
        )

        activity.deliverResult("Import", Activity.RESULT_OK, Intent().setData(Uri.fromFile(icsFile)))
        assertEquals("Added 1 entries", ShadowToast.getTextOfLatestToast())
        assertEquals(2, Store.load(context).size)
        icsFile.delete()
    }

    @Test
    fun onActivityResult_restoreReplacesEntriesOnlyAfterConfirmation() {
        val existing = Entry("Old", 1, 1, type = EntryType.BIRTHDAY, id = "old")
        val restored = listOf(
            Entry("New A", 2, 2, type = EntryType.ANNIVERSARY, id = "new-a"),
            Entry("New B", 3, 3, type = EntryType.OCCASION, id = "new-b")
        )
        val activity = launch(listOf(existing))
        val backupFile = File(context.cacheDir, "restore-test.json")
        backupFile.writeText(Store.toJson(restored))

        activity.deliverResult("Restore", Activity.RESULT_OK, Intent().setData(Uri.fromFile(backupFile)))
        var confirm = ShadowAlertDialog.getLatestAlertDialog()
        confirm.clickButton(DialogInterface.BUTTON_NEGATIVE)
        assertEquals(1, Store.load(context).size)

        activity.deliverResult("Restore", Activity.RESULT_OK, Intent().setData(Uri.fromFile(backupFile)))
        confirm = ShadowAlertDialog.getLatestAlertDialog()
        confirm.clickButton(DialogInterface.BUTTON_POSITIVE)
        assertEquals(restored, Store.load(context))
        backupFile.delete()
    }

    @Test
    fun onActivityResult_handlesFileAndFormatErrorsGracefully() {
        val activity = launch()

        // JSONException
        val badJson = File(context.cacheDir, "bad.json").apply { writeText("{broken") }
        activity.deliverResult("Restore", Activity.RESULT_OK, Intent().setData(Uri.fromFile(badJson)))
        assertEquals("Invalid backup file format", ShadowToast.getTextOfLatestToast())
        badJson.delete()

        // IllegalArgumentException
        val badVersion = File(context.cacheDir, "bad-ver.json").apply { writeText("""{"version": 9, "entries": []}""") }
        activity.deliverResult("Restore", Activity.RESULT_OK, Intent().setData(Uri.fromFile(badVersion)))
        assertEquals("Unsupported backup version: 9", ShadowToast.getTextOfLatestToast())
        badVersion.delete()

        // DateTimeException
        val badDate = File(context.cacheDir, "bad-date.json").apply {
            writeText("""{"version": 1, "entries": [{"name": "X", "day": 31, "month": 2, "type": "Birthday"}]}""")
        }
        activity.deliverResult("Restore", Activity.RESULT_OK, Intent().setData(Uri.fromFile(badDate)))
        assertEquals("Invalid date found in file", ShadowToast.getTextOfLatestToast())
        badDate.delete()

        // IOException (missing file)
        val missing = File(context.cacheDir, "does-not-exist.json").apply { delete() }
        activity.deliverResult("Restore", Activity.RESULT_OK, Intent().setData(Uri.fromFile(missing)))
        assertEquals("Could not read or write that file", ShadowToast.getTextOfLatestToast())

        // Unexpected Exception via custom ContentProvider
        Robolectric.buildContentProvider(ThrowingContentProvider::class.java).create("com.family.dates.test.throwing")
        val throwingUri = Uri.parse("content://com.family.dates.test.throwing/boom")
        activity.deliverResult("Restore", Activity.RESULT_OK, Intent().setData(throwingUri))
        assertEquals("Could not process that file", ShadowToast.getTextOfLatestToast())
    }

    class ThrowingContentProvider : ContentProvider() {
        override fun onCreate(): Boolean = true
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
            if (uri.lastPathSegment == "boom") {
                throw SecurityException("boom")
            }
            throw FileNotFoundException(uri.toString())
        }
        override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }
}
