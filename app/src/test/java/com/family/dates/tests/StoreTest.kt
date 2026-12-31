package com.family.dates.tests

import android.content.Context
import android.content.ContextWrapper
import com.family.dates.Entry
import com.family.dates.EntryType
import com.family.dates.Store
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.DateTimeException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StoreTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        File(context.filesDir, "dates.json").delete()
        File(context.filesDir, "dates.json.tmp").delete()
    }

    @Test
    fun load_returnsEmptyListWhenFileDoesNotExist() {
        assertTrue(Store.load(context).isEmpty())
    }

    @Test
    fun saveAndLoad_roundTripsEntriesAndOverwritesExistingFile() {
        val initial = listOf(
            Entry(name = "Jane", day = 14, month = 5, year = 1990, type = EntryType.BIRTHDAY, review = false, id = "id-1"),
            Entry(name = "Bob", day = 29, month = 2, year = null, type = EntryType.REMEMBRANCE, review = true, id = "id-2")
        )
        Store.save(context, initial)

        val loaded = Store.load(context)
        assertEquals(initial, loaded)
        assertFalse(File(context.filesDir, "dates.json.tmp").exists())

        val updated = listOf(
            Entry(name = "Alice", day = 1, month = 12, year = 2001, type = EntryType.ANNIVERSARY, review = false, id = "id-3")
        )
        Store.save(context, updated)
        assertEquals(updated, Store.load(context))
    }

    @Test
    fun save_cleansUpTempFileWhenWriteOrMoveFails() {
        val nonExistentParent = File(context.filesDir, "missing-dir-${System.nanoTime()}")
        // Create a regular file where a directory is expected so writing temp inside it fails
        nonExistentParent.writeText("blocker")
        val badContext = object : ContextWrapper(context) {
            override fun getFilesDir(): File = nonExistentParent
        }

        val failed = runCatching {
            Store.save(badContext, listOf(Entry("Jane", 1, 1, type = EntryType.BIRTHDAY)))
        }
        assertTrue(failed.isFailure)
        assertFalse(File(nonExistentParent, "dates.json.tmp").exists())
        nonExistentParent.delete()
    }

    @Test
    fun toJson_includesSchemaVersionAndAllFields() {
        val entries = listOf(
            Entry(name = "Jane", day = 14, month = 5, year = 1990, type = EntryType.BIRTHDAY, review = true, id = "abc"),
            Entry(name = "Sam", day = 2, month = 3, year = null, type = EntryType.OCCASION, review = false, id = "def")
        )
        val root = JSONObject(Store.toJson(entries))
        assertEquals(Store.SCHEMA_VERSION, root.getInt("version"))

        val array = root.getJSONArray("entries")
        assertEquals(2, array.length())

        val first = array.getJSONObject(0)
        assertEquals("abc", first.getString("id"))
        assertEquals("Jane", first.getString("name"))
        assertEquals(14, first.getInt("day"))
        assertEquals(5, first.getInt("month"))
        assertEquals(1990, first.getInt("year"))
        assertEquals("Birthday", first.getString("type"))
        assertTrue(first.getBoolean("review"))

        val second = array.getJSONObject(1)
        assertEquals("def", second.getString("id"))
        assertTrue(second.isNull("year"))
        assertEquals("Occasion", second.getString("type"))
        assertFalse(second.getBoolean("review"))
    }

    @Test
    fun parse_supportsLegacyArrayAndV1Envelope() {
        val legacyJson = """
            [
              {"name": "  Alice  ", "day": 3, "month": 4, "year": 1985, "type": "anniversary"},
              {"name": "Bob", "day": 29, "month": 2, "year": 0, "type": "UnknownType", "review": true, "id": "   "}
            ]
        """.trimIndent()

        val legacy = Store.parse(legacyJson)
        assertEquals(2, legacy.size)
        assertEquals("Alice", legacy[0].name)
        assertEquals(3, legacy[0].day)
        assertEquals(4, legacy[0].month)
        assertEquals(1985, legacy[0].year)
        assertEquals(EntryType.ANNIVERSARY, legacy[0].type)
        assertFalse(legacy[0].review)
        assertTrue(legacy[0].id.isNotBlank())

        assertEquals("Bob", legacy[1].name)
        assertNull(legacy[1].year)
        assertEquals(EntryType.OCCASION, legacy[1].type)
        assertTrue(legacy[1].review)
        assertTrue(legacy[1].id.isNotBlank())

        val roundTripped = Store.parse(Store.toJson(legacy))
        assertEquals(legacy, roundTripped)
    }

    @Test
    fun parse_handlesNegativeAndNullYear() {
        val json = """
            {
              "version": 1,
              "entries": [
                {"name": "Neg", "day": 1, "month": 1, "year": -5, "type": "Birthday"},
                {"name": "NullYear", "day": 2, "month": 1, "year": null, "type": "Birthday"}
              ]
            }
        """.trimIndent()

        val parsed = Store.parse(json)
        assertNull(parsed[0].year)
        assertNull(parsed[1].year)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parse_rejectsUnsupportedVersionTooHigh() {
        Store.parse("""{"version": 99, "entries": []}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parse_rejectsMissingVersion() {
        Store.parse("""{"entries": []}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parse_rejectsVersionZero() {
        Store.parse("""{"version": 0, "entries": []}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parse_rejectsInvalidRootFormat() {
        Store.parse("not json at all")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parse_rejectsBlankName() {
        Store.parse("""{"version": 1, "entries": [{"name": "   ", "day": 1, "month": 1, "type": "Birthday"}]}""")
    }

    @Test(expected = DateTimeException::class)
    fun parse_rejectsInvalidDate() {
        Store.parse("""{"version": 1, "entries": [{"name": "Bad", "day": 30, "month": 2, "type": "Birthday"}]}""")
    }

    @Test(expected = JSONException::class)
    fun parse_rejectsMalformedJson() {
        Store.parse("""{"version": 1, "entries": [""")
    }

    @Test
    fun parseIcs_parsesAllEntryTypesYearsAndColonInName() {
        val ics = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20260514
            SUMMARY:Birthday: Jane Doe
            DESCRIPTION:Born 1990
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20260615
            SUMMARY:anniversary: Alex & Jo
            DESCRIPTION:Married 2015.
            END:VEVENT
            BEGIN:VEVENT
            DTSTART:20260716
            SUMMARY:Remembrance: Grandpa
            DESCRIPTION:Passed away 1998  
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20260817
            SUMMARY:Occasion: Graduation: Honors
            DESCRIPTION:No year here
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20260918
            SUMMARY:Housewarming Party
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20240229
            SUMMARY:Birthday: Leap Baby
            DESCRIPTION:2000
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val entries = Store.parseIcs(ics)
        assertEquals(6, entries.size)

        assertEquals("Jane Doe", entries[0].name)
        assertEquals(14, entries[0].day)
        assertEquals(5, entries[0].month)
        assertEquals(1990, entries[0].year)
        assertEquals(EntryType.BIRTHDAY, entries[0].type)

        assertEquals("Alex & Jo", entries[1].name)
        assertEquals(2015, entries[1].year)
        assertEquals(EntryType.ANNIVERSARY, entries[1].type)

        assertEquals("Grandpa", entries[2].name)
        assertEquals(1998, entries[2].year)
        assertEquals(EntryType.REMEMBRANCE, entries[2].type)

        assertEquals("Graduation: Honors", entries[3].name)
        assertNull(entries[3].year)
        assertEquals(EntryType.OCCASION, entries[3].type)

        assertEquals("Housewarming Party", entries[4].name)
        assertNull(entries[4].year)
        assertEquals(EntryType.OCCASION, entries[4].type)

        assertEquals("Leap Baby", entries[5].name)
        assertEquals(29, entries[5].day)
        assertEquals(2, entries[5].month)
        assertEquals(2000, entries[5].year)
    }

    @Test
    fun parseIcs_unfoldsLinesUnescapesValuesAndDeduplicates() {
        val ics = "BEGIN:VCALENDAR\r\n" +
            "BEGIN:VEVENT\r\n" +
            "DTSTART;VALUE=DATE:20260105\r\n" +
            "SUMMARY:Birthday: Jane\\, \r\n" +
            " Doe\\; Jr\\nNote\\NEnd\\\\\r\n" +
            "DESCRIPTION:Born\r\n" +
            "\t 1988\r\n" +
            "END:VEVENT\r\n" +
            "BEGIN:VEVENT\r\n" +
            "DTSTART;VALUE=DATE:20260105\r\n" +
            "SUMMARY:birthday: jane, doe; jr note end\\\r\n" +
            "END:VEVENT\r\n" +
            "BEGIN:VEVENT\r\n" +
            "DTSTART;VALUE=DATE:20260201\r\n" +
            "DTSTART;VALUE=DATE:20260301\r\n" +
            "SUMMARY:First Wins\r\n" +
            "END:VEVENT\r\n" +
            "END:VCALENDAR\r"

        val entries = Store.parseIcs(ics)
        assertEquals(2, entries.size)
        assertEquals("Jane, Doe; Jr Note End\\", entries[0].name)
        assertEquals(1988, entries[0].year)
        assertEquals(2, entries[1].month)
        assertEquals(1, entries[1].day)
        assertEquals("First Wins", entries[1].name)
    }

    @Test
    fun parseIcs_skipsMalformedAndIncompleteEvents() {
        val ics = """
            Leading garbage without event
            BEGIN:VEVENT
            SUMMARY:Missing Date
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:notadate
            SUMMARY:Bad Date Format
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20261301
            SUMMARY:Invalid Month
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20260230
            SUMMARY:Invalid Day
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20260501
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20260501
            SUMMARY:   
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20260501
            SUMMARY:Birthday:   
            END:VEVENT
            BEGIN:VEVENT
            LINE_WITHOUT_COLON
            DTSTART;VALUE=DATE:20260502
            SUMMARY:Valid Without End
        """.trimIndent()

        val entries = Store.parseIcs(ics)
        assertEquals(1, entries.size)
        assertEquals("Valid Without End", entries[0].name)
        assertEquals(2, entries[0].day)
        assertEquals(5, entries[0].month)
    }

    @Test
    fun parseIcs_emptyInputReturnsEmptyList() {
        assertTrue(Store.parseIcs("").isEmpty())
    }
}
