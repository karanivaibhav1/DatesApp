package com.family.dates

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.MonthDay
import java.time.Year
import java.util.UUID

enum class EntryType(val label: String) {
    BIRTHDAY("Birthday"),
    ANNIVERSARY("Anniversary"),
    REMEMBRANCE("Remembrance"),
    OCCASION("Occasion");

    companion object {
        fun fromLabel(label: String): EntryType =
            entries.firstOrNull { it.label.equals(label.trim(), ignoreCase = true) } ?: OCCASION
    }
}

data class Entry(
    val name: String,
    val day: Int,
    val month: Int,
    val year: Int? = null,
    val type: EntryType,
    val review: Boolean = false,
    val id: String = UUID.randomUUID().toString()
) {
    fun label(): String = "$day/$month  $name\n${type.label}" +
        (year?.let { ", $it" } ?: "") +
        (if (review) "  (needs review)" else "")

    fun duplicateKey(): List<Any> =
        listOf(name.trim().lowercase(), day, month, type)

    fun isLeapDay(): Boolean = month == 2 && day == 29

    /** Returns the date this entry is observed in [year] (Feb 28 for Feb 29 entries in non-leap years). */
    fun observedDateInYear(year: Int): LocalDate =
        if (isLeapDay() && !Year.isLeap(year.toLong())) {
            LocalDate.of(year, 2, 28)
        } else {
            LocalDate.of(year, month, day)
        }

    /** Returns the next date on or after [today] when this entry is observed. */
    fun nextOccurrence(today: LocalDate): LocalDate {
        val thisYear = observedDateInYear(today.year)
        return if (!thisYear.isBefore(today)) thisYear else observedDateInYear(today.year + 1)
    }

    /** Returns true if this entry should trigger a notification on [today]. */
    fun occursOn(today: LocalDate): Boolean =
        observedDateInYear(today.year) == today

    /** Returns true when a Feb 29 entry is observed early on Feb 28 in a non-leap year. */
    fun isObservedEarlyOn(today: LocalDate): Boolean =
        isLeapDay() && !today.isLeapYear && today.monthValue == 2 && today.dayOfMonth == 28
}

object Store {
    private const val FILE_NAME = "dates.json"
    private const val TEMP_FILE_NAME = "dates.json.tmp"
    const val SCHEMA_VERSION = 1

    private val icsDateRegex = Regex("""^(\d{4})(\d{2})(\d{2})""")
    private val icsYearRegex = Regex("""\b(\d{4})\s*\.?\s*$""")

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    fun load(context: Context): MutableList<Entry> =
        if (file(context).exists()) parse(file(context).readText()) else mutableListOf()

    fun save(context: Context, list: List<Entry>) {
        val target = file(context)
        val temp = File(context.filesDir, TEMP_FILE_NAME)
        val content = toJson(list)
        try {
            temp.writeText(content)
            try {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (exception: Exception) {
            temp.delete()
            throw exception
        }
    }

    fun toJson(list: List<Entry>): String {
        val entriesArray = JSONArray()
        list.forEach { entry ->
            entriesArray.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("name", entry.name)
                    .put("day", entry.day)
                    .put("month", entry.month)
                    .put("year", entry.year ?: JSONObject.NULL)
                    .put("type", entry.type.label)
                    .put("review", entry.review)
            )
        }
        return JSONObject()
            .put("version", SCHEMA_VERSION)
            .put("entries", entriesArray)
            .toString(2)
    }

    fun parse(text: String): MutableList<Entry> {
        val trimmed = text.trim()
        val array = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> {
                val root = JSONObject(trimmed)
                val version = root.optInt("version", -1)
                if (version !in 1..SCHEMA_VERSION) {
                    throw IllegalArgumentException("Unsupported backup version: $version")
                }
                root.getJSONArray("entries")
            }
            else -> throw IllegalArgumentException("Invalid JSON backup format")
        }

        return MutableList(array.length()) { index ->
            val obj = array.getJSONObject(index)
            val name = obj.getString("name").trim()
            if (name.isBlank()) {
                throw IllegalArgumentException("Entry $index has a blank name")
            }
            val day = obj.getInt("day")
            val month = obj.getInt("month")
            MonthDay.of(month, day)
            val year = if (obj.isNull("year")) null else obj.optInt("year").takeIf { it > 0 }
            val id = obj.optString("id").takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            Entry(
                name = name,
                day = day,
                month = month,
                year = year,
                type = EntryType.fromLabel(obj.getString("type")),
                review = obj.optBoolean("review"),
                id = id
            )
        }
    }

    /** Reads the .ics calendar file made from the diary. */
    fun parseIcs(text: String): List<Entry> {
        val unfolded = unfoldIcsLines(text)
        val seenKeys = mutableSetOf<List<Any>>()
        return unfolded.split("BEGIN:VEVENT").drop(1).mapNotNull { rawBlock ->
            val block = rawBlock.substringBefore("END:VEVENT")
            val fields = linkedMapOf<String, String>()
            block.lineSequence()
                .map { it.trim() }
                .filter { ':' in it }
                .forEach { line ->
                    val key = line.substringBefore(':').substringBefore(';').uppercase()
                    val value = line.substringAfter(':').trim()
                    fields.putIfAbsent(key, value)
                }

            val rawDate = fields["DTSTART"] ?: return@mapNotNull null
            val dateMatch = icsDateRegex.find(rawDate) ?: return@mapNotNull null
            val month = dateMatch.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            val day = dateMatch.groupValues[3].toIntOrNull() ?: return@mapNotNull null
            if (runCatching { MonthDay.of(month, day) }.isFailure) return@mapNotNull null

            val rawSummary = unescapeIcs(fields["SUMMARY"] ?: return@mapNotNull null).trim()
            if (rawSummary.isBlank()) return@mapNotNull null

            val matchedType = EntryType.entries.firstOrNull {
                rawSummary.startsWith("${it.label}:", ignoreCase = true)
            }
            val type = matchedType ?: EntryType.OCCASION
            val name = (if (matchedType != null) rawSummary.substringAfter(':') else rawSummary).trim()
            if (name.isBlank()) return@mapNotNull null

            val description = fields["DESCRIPTION"]?.let { unescapeIcs(it).trim() }
            val year = description?.let { icsYearRegex.find(it)?.groupValues?.get(1)?.toIntOrNull() }

            val entry = Entry(
                name = name,
                day = day,
                month = month,
                year = year,
                type = type
            )
            if (seenKeys.add(entry.duplicateKey())) entry else null
        }
    }

    private fun unfoldIcsLines(text: String): String {
        val normalized = text.replace("\r\n", "\n").replace("\r", "\n")
        val builder = StringBuilder(normalized.length)
        normalized.lineSequence().forEach { line ->
            if (line.startsWith(' ') || line.startsWith('\t')) {
                builder.append(line.substring(1))
            } else {
                if (builder.isNotEmpty()) builder.append('\n')
                builder.append(line)
            }
        }
        return builder.toString()
    }

    private fun unescapeIcs(value: String): String =
        value.replace("\\n", " ")
            .replace("\\N", " ")
            .replace("\\,", ",")
            .replace("\\;", ";")
            .replace("\\\\", "\\")
}
