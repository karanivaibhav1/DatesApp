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
    private fun file(c: Context) = File(c.filesDir, "dates.json")

    fun load(c: Context): MutableList<Entry> =
        if (file(c).exists()) parse(file(c).readText()) else mutableListOf()

    fun save(c: Context, list: List<Entry>) = file(c).writeText(toJson(list))

    fun toJson(list: List<Entry>): String {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("name", it.name).put("day", it.day).put("month", it.month)
                .put("year", it.year ?: 0).put("type", it.type).put("review", it.review))
        }
        return a.toString(1)
    }

    fun parse(text: String): MutableList<Entry> {
        val a = JSONArray(text)
        return MutableList(a.length()) { i ->
            val o = a.getJSONObject(i)
            Entry(o.getString("name"), o.getInt("day"), o.getInt("month"),
                o.optInt("year").takeIf { it > 0 }, o.getString("type"), o.optBoolean("review"))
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
            Entry(summary.substringAfter(": "), date.substring(6, 8).toInt(),
                date.substring(4, 6).toInt(),
                fields["DESCRIPTION"]?.takeLast(4)?.toIntOrNull(), type)
        }
}
