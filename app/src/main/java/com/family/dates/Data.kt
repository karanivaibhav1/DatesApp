package com.family.dates

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

val TYPES = listOf("Birthday", "Anniversary", "Remembrance", "Occasion")

data class Entry(
    var name: String, var day: Int, var month: Int, var year: Int?,
    var type: String, var review: Boolean = false
) {
    fun label() = "$day/$month  $name\n$type" + (year?.let { ", $it" } ?: "") +
        (if (review) "  (needs review)" else "")
}

object Store {
    private fun file(context: Context) = File(context.filesDir, "dates.json")

    fun load(context: Context): MutableList<Entry> =
        if (file(context).exists()) parse(file(context).readText()) else mutableListOf()

    fun save(context: Context, list: List<Entry>) = file(context).writeText(toJson(list))

    fun toJson(list: List<Entry>): String {
        val array = JSONArray()
        list.forEach { entry ->
            array.put(
                JSONObject()
                    .put("name", entry.name)
                    .put("day", entry.day)
                    .put("month", entry.month)
                    .put("year", entry.year ?: 0)
                    .put("type", entry.type)
                    .put("review", entry.review)
            )
        }
        return array.toString(1)
    }

    fun parse(text: String): MutableList<Entry> {
        val array = JSONArray(text)
        return MutableList(array.length()) { index ->
            val obj = array.getJSONObject(index)
            Entry(
                name = obj.getString("name"),
                day = obj.getInt("day"),
                month = obj.getInt("month"),
                year = obj.optInt("year").takeIf { it > 0 },
                type = obj.getString("type"),
                review = obj.optBoolean("review")
            )
        }
    }

    /** Reads the .ics calendar file made from the diary. */
    fun parseIcs(text: String): List<Entry> =
        text.split("BEGIN:VEVENT").drop(1).mapNotNull { block ->
            val fields = block.lines().filter { ':' in it }
                .associate { it.substringBefore(':') to it.substringAfter(':').trim() }
            val date = fields["DTSTART;VALUE=DATE"] ?: return@mapNotNull null
            val summary = fields["SUMMARY"] ?: return@mapNotNull null
            val type = TYPES.firstOrNull { summary.startsWith(it) } ?: "Occasion"
            Entry(
                name = summary.substringAfter(": "),
                day = date.substring(6, 8).toInt(),
                month = date.substring(4, 6).toInt(),
                year = fields["DESCRIPTION"]?.takeLast(4)?.toIntOrNull(),
                type = type
            )
        }
}
