package com.family.dates.tests

import com.family.dates.Entry
import com.family.dates.EntryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class EntryTest {

    @Test
    fun entryTypeFromLabel_matchesKnownLabelsCaseInsensitivelyAndWithWhitespace() {
        assertEquals(EntryType.BIRTHDAY, EntryType.fromLabel("Birthday"))
        assertEquals(EntryType.BIRTHDAY, EntryType.fromLabel("  birthday  "))
        assertEquals(EntryType.ANNIVERSARY, EntryType.fromLabel("ANNIVERSARY"))
        assertEquals(EntryType.REMEMBRANCE, EntryType.fromLabel("remembrance"))
        assertEquals(EntryType.OCCASION, EntryType.fromLabel("Occasion"))
    }

    @Test
    fun entryTypeFromLabel_unknownOrBlankDefaultsToOccasion() {
        assertEquals(EntryType.OCCASION, EntryType.fromLabel("Holiday"))
        assertEquals(EntryType.OCCASION, EntryType.fromLabel(""))
        assertEquals(EntryType.OCCASION, EntryType.fromLabel("   "))
    }

    @Test
    fun label_formatsWithAndWithoutYearAndReview() {
        val simple = Entry(name = "Jane", day = 5, month = 3, type = EntryType.BIRTHDAY)
        assertEquals("5/3  Jane\nBirthday", simple.label())

        val withYear = Entry(name = "Alice", day = 12, month = 7, year = 1990, type = EntryType.ANNIVERSARY)
        assertEquals("12/7  Alice\nAnniversary, 1990", withYear.label())

        val withReview = Entry(name = "Bob", day = 1, month = 1, type = EntryType.REMEMBRANCE, review = true)
        assertEquals("1/1  Bob\nRemembrance  (needs review)", withReview.label())

        val withBoth = Entry(name = "Sam", day = 29, month = 2, year = 2000, type = EntryType.OCCASION, review = true)
        assertEquals("29/2  Sam\nOccasion, 2000  (needs review)", withBoth.label())
    }

    @Test
    fun duplicateKey_normalizesNameCaseAndWhitespace() {
        val a = Entry(name = "  Jane Doe ", day = 14, month = 5, year = 1990, type = EntryType.BIRTHDAY, review = false)
        val b = Entry(name = "jane doe", day = 14, month = 5, year = 1991, type = EntryType.BIRTHDAY, review = true)
        val differentType = Entry(name = "Jane Doe", day = 14, month = 5, type = EntryType.OCCASION)
        val differentDay = Entry(name = "Jane Doe", day = 15, month = 5, type = EntryType.BIRTHDAY)
        val differentMonth = Entry(name = "Jane Doe", day = 14, month = 6, type = EntryType.BIRTHDAY)

        assertEquals(a.duplicateKey(), b.duplicateKey())
        assertNotEquals(a.duplicateKey(), differentType.duplicateKey())
        assertNotEquals(a.duplicateKey(), differentDay.duplicateKey())
        assertNotEquals(a.duplicateKey(), differentMonth.duplicateKey())
    }

    @Test
    fun defaultId_isUniqueAcrossEntries() {
        val a = Entry(name = "A", day = 1, month = 1, type = EntryType.BIRTHDAY)
        val b = Entry(name = "A", day = 1, month = 1, type = EntryType.BIRTHDAY)
        assertTrue(a.id.isNotBlank())
        assertNotEquals(a.id, b.id)
    }

    @Test
    fun isLeapDay_onlyTrueForFeb29() {
        assertTrue(Entry(name = "Leap", day = 29, month = 2, type = EntryType.BIRTHDAY).isLeapDay())
        assertFalse(Entry(name = "Feb28", day = 28, month = 2, type = EntryType.BIRTHDAY).isLeapDay())
        assertFalse(Entry(name = "Mar29", day = 29, month = 3, type = EntryType.BIRTHDAY).isLeapDay())
    }

    @Test
    fun observedDateInYear_handlesNormalAndLeapDayEntries() {
        val normal = Entry(name = "Jane", day = 15, month = 6, type = EntryType.BIRTHDAY)
        assertEquals(LocalDate.of(2025, 6, 15), normal.observedDateInYear(2025))
        assertEquals(LocalDate.of(2024, 6, 15), normal.observedDateInYear(2024))

        val leap = Entry(name = "Leap", day = 29, month = 2, type = EntryType.BIRTHDAY)
        assertEquals(LocalDate.of(2024, 2, 29), leap.observedDateInYear(2024))
        assertEquals(LocalDate.of(2025, 2, 28), leap.observedDateInYear(2025))
        assertEquals(LocalDate.of(2028, 2, 29), leap.observedDateInYear(2028))
        assertEquals(LocalDate.of(2100, 2, 28), leap.observedDateInYear(2100))
    }

    @Test
    fun nextOccurrence_handlesBeforeOnAndAfterToday() {
        val entry = Entry(name = "Jane", day = 10, month = 5, type = EntryType.BIRTHDAY)

        assertEquals(LocalDate.of(2025, 5, 10), entry.nextOccurrence(LocalDate.of(2025, 5, 9)))
        assertEquals(LocalDate.of(2025, 5, 10), entry.nextOccurrence(LocalDate.of(2025, 5, 10)))
        assertEquals(LocalDate.of(2026, 5, 10), entry.nextOccurrence(LocalDate.of(2025, 5, 11)))
    }

    @Test
    fun nextOccurrence_handlesLeapDayAcrossLeapAndNonLeapYears() {
        val leap = Entry(name = "Leap", day = 29, month = 2, type = EntryType.BIRTHDAY)

        assertEquals(LocalDate.of(2024, 2, 29), leap.nextOccurrence(LocalDate.of(2024, 2, 28)))
        assertEquals(LocalDate.of(2024, 2, 29), leap.nextOccurrence(LocalDate.of(2024, 2, 29)))
        assertEquals(LocalDate.of(2025, 2, 28), leap.nextOccurrence(LocalDate.of(2024, 3, 1)))
        assertEquals(LocalDate.of(2025, 2, 28), leap.nextOccurrence(LocalDate.of(2025, 2, 28)))
        assertEquals(LocalDate.of(2026, 2, 28), leap.nextOccurrence(LocalDate.of(2025, 3, 1)))
        assertEquals(LocalDate.of(2028, 2, 29), leap.nextOccurrence(LocalDate.of(2027, 3, 1)))
    }

    @Test
    fun occursOn_matchesObservedDate() {
        val normal = Entry(name = "Jane", day = 10, month = 5, type = EntryType.BIRTHDAY)
        assertTrue(normal.occursOn(LocalDate.of(2025, 5, 10)))
        assertFalse(normal.occursOn(LocalDate.of(2025, 5, 11)))

        val leap = Entry(name = "Leap", day = 29, month = 2, type = EntryType.BIRTHDAY)
        assertTrue(leap.occursOn(LocalDate.of(2024, 2, 29)))
        assertFalse(leap.occursOn(LocalDate.of(2024, 2, 28)))
        assertTrue(leap.occursOn(LocalDate.of(2025, 2, 28)))
        assertFalse(leap.occursOn(LocalDate.of(2025, 3, 1)))
    }

    @Test
    fun isObservedEarlyOn_onlyTrueForLeapDayOnFeb28InNonLeapYear() {
        val leap = Entry(name = "Leap", day = 29, month = 2, type = EntryType.BIRTHDAY)
        val regular = Entry(name = "Feb28", day = 28, month = 2, type = EntryType.BIRTHDAY)

        assertTrue(leap.isObservedEarlyOn(LocalDate.of(2025, 2, 28)))
        assertFalse(leap.isObservedEarlyOn(LocalDate.of(2025, 2, 27)))
        assertFalse(leap.isObservedEarlyOn(LocalDate.of(2025, 3, 1)))
        assertFalse(leap.isObservedEarlyOn(LocalDate.of(2024, 2, 28)))
        assertFalse(leap.isObservedEarlyOn(LocalDate.of(2024, 2, 29)))
        assertFalse(regular.isObservedEarlyOn(LocalDate.of(2025, 2, 28)))
    }
}
