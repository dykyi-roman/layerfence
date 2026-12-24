package io.github.dykyiroman.layerfence.report

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser

/** Finds the report among whatever else was printed: an object that opens at a line start and has a `Report` key. */
internal object ReportLocator {
    /** [start] and [end] are the bounds of the JSON text, [end] exclusive. */
    data class Found(val json: JsonObject, val start: Int, val end: Int)

    fun locate(text: String): Found? {
        var start = nextCandidate(text, 0)
        while (start >= 0) {
            val end = objectEnd(text, start)
            val json = end?.let { parse(text.substring(start, it)) }
            if (json != null && json.has("Report")) return Found(json, start, end)
            // A closed object is skipped as a whole; after a stray brace the search goes on at the next line.
            start = nextCandidate(text, if (json != null) end else start + 1)
        }
        return null
    }

    private fun nextCandidate(text: String, from: Int): Int {
        var index = text.indexOf('{', from)
        while (index > 0 && text[index - 1] != '\n') index = text.indexOf('{', index + 1)
        return index
    }

    /** The position after the brace that closes the one at [start], or null when the text ends first. */
    private fun objectEnd(text: String, start: Int): Int? {
        var depth = 0
        var inString = false
        var index = start
        while (index < text.length) {
            val char = text[index]
            if (inString) {
                if (char == '\\') index++ else if (char == '"') inString = false
            } else {
                when (char) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> if (--depth == 0) return index + 1
                }
            }
            index++
        }
        return null
    }

    private fun parse(json: String): JsonObject? = try {
        JsonParser.parseString(json) as? JsonObject
    } catch (_: JsonParseException) {
        null
    }
}
