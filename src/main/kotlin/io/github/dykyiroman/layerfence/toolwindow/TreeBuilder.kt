package io.github.dykyiroman.layerfence.toolwindow

import io.github.dykyiroman.layerfence.LayerFenceBundle.message
import io.github.dykyiroman.layerfence.report.Severity
import io.github.dykyiroman.layerfence.store.LocatedViolation
import io.github.dykyiroman.layerfence.store.ReportSnapshot
import io.github.dykyiroman.layerfence.store.UnreadFile

/** From a report to the rows of the tree: unread files, then pairs of layers by size, then "Other". */
internal class TreeBuilder(private val projectRoot: String?) {
    private data class LayerPair(val from: String, val to: String) {
        val text get() = "$from → $to"
    }

    fun build(snapshot: ReportSnapshot): List<ViolationNode> {
        val byPair = snapshot.violations.groupBy { pairOf(it) }
        val pairs = byPair.entries
            .mapNotNull { (pair, violations) -> pair?.let { it to violations } }
            .sortedWith(compareByDescending<Pair<LayerPair, List<LocatedViolation>>> { it.second.size }.thenBy { it.first.text })
            .map { (pair, violations) ->
                group(NodeKind.LAYER_GROUP, "pair:${pair.from}\u0000${pair.to}", pair.text, violations, withLayers = true)
            }
        val other = byPair[null]?.let {
            group(NodeKind.OTHER_GROUP, "other", message("toolwindow.group.other"), it, withLayers = false)
        }
        return listOfNotNull(unreadGroup(snapshot.unreadFiles)) + pairs + listOfNotNull(other)
    }

    private fun pairOf(located: LocatedViolation): LayerPair? {
        val from = located.violation.dependerLayer ?: return null
        val to = located.violation.dependentLayer ?: return null
        return LayerPair(from, to)
    }

    private fun group(
        kind: NodeKind,
        id: String,
        text: String,
        violations: List<LocatedViolation>,
        withLayers: Boolean,
    ) = ViolationNode(
        kind,
        id,
        text,
        grey = newCount(violations).orEmpty(),
        count = violations.size,
        children = violations.groupBy { it.localPath }.toSortedMap().map { (path, inFile) -> file(id, path, inFile, withLayers) },
    )

    private fun file(
        groupId: String,
        path: String,
        violations: List<LocatedViolation>,
        withLayers: Boolean,
    ): ViolationNode {
        val id = "$groupId\u0000file:$path"
        val found = violations.first().fileFound
        val seen = HashMap<String, Int>()
        val rows = violations
            .sortedWith(compareBy<LocatedViolation> { it.violation.line ?: 0 }.thenBy { it.violation.message })
            .map { located ->
                // The line is left out of the id: it moves when the file is edited.
                val number = seen.merge(located.violation.message, 1, Int::plus)
                violation("$id\u0000${located.violation.message}\u0000$number", located, withLayers)
            }
        val missing = if (found) null else message("toolwindow.missing")
        return ViolationNode(
            NodeKind.FILE,
            id,
            path.substringAfterLast('/'),
            grey = joined(folderOf(path), newCount(violations), missing),
            copy = fromRoot(path),
            tooltip = if (found) path else message("toolwindow.missing.tooltip"),
            target = if (found) Target(path, null) else null,
            children = rows,
        )
    }

    private fun violation(id: String, located: LocatedViolation, withLayers: Boolean): ViolationNode {
        val violation = located.violation
        val skipped = violation.severity == Severity.WARNING
        val mark = when {
            !skipped -> null
            UNCOVERED in violation.message -> message("toolwindow.uncovered")
            else -> message("toolwindow.skipped")
        }
        return ViolationNode(
            NodeKind.VIOLATION,
            id,
            // Without a pair of layers only the message of Deptrac says what is wrong.
            if (withLayers) violation.dependent ?: violation.message else violation.message,
            grey = joined(
                violation.line?.let { message("toolwindow.line", it.toString()) },
                mark,
                if (located.isNew) message("toolwindow.new") else null,
            ),
            copy = "${place(located.localPath, violation.line)} ${violation.message}",
            tooltip = violation.message,
            dimmed = skipped,
            isNew = located.isNew,
            target = if (located.fileFound) Target(located.localPath, violation.line, located.lineText) else null,
        )
    }

    private fun newCount(violations: List<LocatedViolation>): String? {
        val count = violations.count { it.isNew }
        return if (count == 0) null else message("toolwindow.new.count", count)
    }

    private fun unreadGroup(files: List<UnreadFile>): ViolationNode? {
        if (files.isEmpty()) return null
        val seen = HashMap<String, Int>()
        val rows = files.map { unread ->
            val number = seen.merge(unread.localPath, 1, Int::plus)
            val line = unread.notice.line
            val reason =
                if (unread.notice.message.startsWith(SYNTAX_ERROR)) message("toolwindow.unread.reason")
                else unread.notice.message
            ViolationNode(
                NodeKind.UNREAD_FILE,
                "unread\u0000${unread.localPath}\u0000$number",
                unread.localPath.substringAfterLast('/'),
                grey = joined(
                    line?.let { message("toolwindow.line", it.toString()) },
                    reason,
                    if (unread.fileFound) null else message("toolwindow.missing"),
                ),
                copy = "${place(unread.localPath, line)} ${unread.notice.message}",
                tooltip = if (unread.fileFound) {
                    "${unread.localPath}. ${message("toolwindow.unread.tooltip")}"
                } else {
                    message("toolwindow.missing.tooltip")
                },
                target = if (unread.fileFound) Target(unread.localPath, line) else null,
            )
        }
        return ViolationNode(
            NodeKind.UNREAD_GROUP,
            "unread",
            message("toolwindow.group.unread"),
            tooltip = message("toolwindow.unread.tooltip"),
            count = rows.size,
            children = rows,
        )
    }

    private fun place(path: String, line: Int?) = fromRoot(path) + if (line == null) "" else ":$line"

    /** The path from the project root, or the whole path of a file outside of it. */
    private fun fromRoot(path: String): String {
        val root = projectRoot?.trimEnd('/') ?: return path
        return path.removePrefix("$root/")
    }

    private fun folderOf(path: String): String {
        val folder = path.substringBeforeLast('/', "")
        val root = projectRoot?.trimEnd('/') ?: return folder
        return when {
            folder == root -> ""
            folder.startsWith("$root/") -> folder.removePrefix("$root/")
            else -> folder
        }
    }

    private fun joined(vararg parts: String?) = parts.filterNot { it.isNullOrEmpty() }.joinToString(" · ")

    private companion object {
        const val UNCOVERED = " has uncovered dependency on "
        const val SYNTAX_ERROR = "Syntax Error on File "
    }
}
