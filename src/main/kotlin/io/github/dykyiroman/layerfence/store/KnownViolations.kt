package io.github.dykyiroman.layerfence.store

import io.github.dykyiroman.layerfence.report.Severity

/**
 * What new violations are measured against. A violation is told by the message of Deptrac, which names both
 * classes and both layers. So its line may move, but under another class name or namespace it is new. Nothing
 * is ever forgotten, so a violation that goes and comes back is not new. Only errors count.
 *
 * Not safe for several threads: the store uses it under its own lock.
 */
internal class KnownViolations(violations: List<LocatedViolation>, unreadPaths: Collection<String>) {
    /** For every message the lines it was on, one entry for each time it was there. */
    private val known = HashMap<String, MutableList<String?>>()

    /** Files that could not be read, so what is in them was there before without anybody knowing. */
    private val awaited = HashSet<String>()

    init {
        add(violations, unreadPaths)
    }

    /** Makes these known too. A message is then known as many times as the larger of the two lists has it. */
    fun add(violations: List<LocatedViolation>, unreadPaths: Collection<String>) {
        for ((message, located) in errors(violations).groupBy { it.violation.message }) {
            val lines = located.mapTo(mutableListOf()) { it.lineText }
            val before = known[message].orEmpty()
            val others = before.toMutableList()
            lines.forEach { others.remove(it) }
            lines += others.take((before.size - lines.size).coerceAtLeast(0))
            known[message] = lines
        }
        awaited += unreadPaths
    }

    /**
     * The same list with [LocatedViolation.isNew] set. A [complete] check, one in which no config failed, also
     * takes in what it has found in a file that could not be read before.
     */
    fun mark(violations: List<LocatedViolation>, unreadPaths: Set<String>, complete: Boolean): List<LocatedViolation> {
        val readNow = awaited - unreadPaths
        val new = HashSet<Int>()
        violations.indices
            .filter { violations[it].violation.severity == Severity.ERROR }
            .groupBy { violations[it].violation.message }
            .forEach { (message, rows) ->
                val (before, compared) = rows.partition { violations[it].localPath in readNow }
                val lines = known[message].orEmpty()
                val surplus = compared.size - lines.size
                if (surplus > 0) {
                    // The rows on a line that was known are the old ones. There are at least `surplus` others.
                    val left = lines.toMutableList()
                    new += compared
                        .filter { row -> violations[row].lineText.let { it == null || !left.remove(it) } }
                        .take(surplus)
                }
                if (complete && before.isNotEmpty()) {
                    val all = lines.toMutableList()
                    val missing = minOf(compared.size, lines.size) + before.size - lines.size
                    all += before.take(missing.coerceAtLeast(0)).map { violations[it].lineText }
                    known[message] = all
                }
            }
        if (complete) awaited.removeAll(readNow)
        return violations.mapIndexed { index, located -> located.copy(isNew = index in new) }
    }

    private fun errors(violations: List<LocatedViolation>) = violations.filter { it.violation.severity == Severity.ERROR }
}
