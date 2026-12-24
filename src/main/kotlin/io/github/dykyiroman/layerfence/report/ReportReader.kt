package io.github.dykyiroman.layerfence.report

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive

/** Turns the report object into the model. Returns null on a shape it does not understand, ignores unknown fields. */
internal object ReportReader {
    fun read(json: JsonObject, notices: List<Notice>): DeptracReport? {
        val summary = readSummary(json.get("Report") as? JsonObject ?: return null) ?: return null
        val violations = readFiles(json.get("files") ?: return null) ?: return null
        return DeptracReport(summary, violations, notices)
    }

    private fun readSummary(report: JsonObject): Summary? {
        return Summary(
            violations = report.count("Violations") ?: return null,
            skippedViolations = report.count("Skipped violations") ?: return null,
            uncovered = report.count("Uncovered") ?: return null,
            allowed = report.count("Allowed") ?: return null,
            warnings = report.count("Warnings") ?: return null,
            errors = report.count("Errors") ?: return null,
        )
    }

    /** Deptrac prints `[]` when there is nothing to report and an object keyed by path otherwise. */
    private fun readFiles(files: JsonElement): List<Violation>? {
        if (files.isJsonArray && files.asJsonArray.isEmpty) return emptyList()
        if (files !is JsonObject) return null

        val violations = mutableListOf<Violation>()
        for ((path, entry) in files.entrySet()) {
            val messages = (entry as? JsonObject)?.get("messages")?.takeIf { it.isJsonArray } ?: return null
            for (message in messages.asJsonArray) {
                violations += readViolation(path, message as? JsonObject ?: return null) ?: return null
            }
        }
        return violations
    }

    private fun readViolation(path: String, json: JsonObject): Violation? {
        val message = json.string("message") ?: return null
        val severity = if (json.string("type") == "warning") Severity.WARNING else Severity.ERROR
        val line = (json.get("line") as? JsonPrimitive)?.asString?.toIntOrNull()?.takeIf { it > 0 }
        val parts = MessageText.split(message)

        return Violation(
            file = path,
            line = line,
            severity = severity,
            message = message,
            depender = parts?.depender,
            dependent = parts?.dependent,
            dependerLayer = parts?.dependerLayer,
            dependentLayer = parts?.dependentLayer,
        )
    }

    private fun JsonObject.count(name: String): Int? = (get(name) as? JsonPrimitive)?.asString?.toIntOrNull()

    private fun JsonObject.string(name: String): String? =
        (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.asString
}
