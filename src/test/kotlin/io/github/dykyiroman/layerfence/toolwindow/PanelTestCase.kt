package io.github.dykyiroman.layerfence.toolwindow

import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.ui.InlineBanner
import com.intellij.ui.components.labels.LinkLabel
import com.intellij.util.ui.UIUtil
import io.github.dykyiroman.layerfence.analysis.RunnerTestCase
import javax.swing.tree.DefaultMutableTreeNode

/** A panel over a project whose Deptrac is a shell script. */
abstract class PanelTestCase : RunnerTestCase() {
    private var created: ViolationsPanel? = null

    internal val panel: ViolationsPanel
        get() = created ?: ViolationsPanel(project).also {
            created = it
            Disposer.register(testRootDisposable, it)
        }

    internal val shown: PanelState get() = panel.shown!!

    /** The rows that are visible now, indented by their depth. */
    protected fun rows(): List<String> = (0 until panel.tree.rowCount).map { index ->
        val path = panel.tree.getPathForRow(index)
        "  ".repeat(path.pathCount - 2) + row(index).text
    }

    internal fun row(index: Int): ViolationNode =
        (panel.tree.getPathForRow(index).lastPathComponent as DefaultMutableTreeNode).userObject as ViolationNode

    internal fun waitForState(what: String, condition: (PanelState) -> Boolean) {
        waitFor(what) { panel.shown?.let(condition) == true }
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
    }

    protected fun banners(): List<InlineBanner> = UIUtil.findComponentsOfType(panel.banners, InlineBanner::class.java)

    protected fun bannerLinks(): List<LinkLabel<*>> = UIUtil.findComponentsOfType(panel.banners, LinkLabel::class.java)

    /** A Deptrac that reports the given `path to line` violations, each in a file that exists. */
    protected fun layered(vararg violations: Pair<String, Int>, errors: Int = 0): String {
        val files = violations.groupBy({ it.first }, { it.second }).entries.joinToString(",") { (path, lines) ->
            if (!exists(path)) write(path, "<?php\n" + "// line\n".repeat(60))
            val messages = lines.joinToString(",") { line ->
                """{"message":"App\\Order must not depend on App\\Db$line (Domain on Infrastructure)","line":$line,"type":"error"}"""
            }
            """"${escaped(root.resolve(path).toString())}":{"messages":[$messages]}"""
        }
        val summary = """"Violations":${violations.size},"Skipped violations":0,"Uncovered":0,"Allowed":0,""" +
            """"Warnings":0,"Errors":$errors"""
        return """{"Report":{$summary},"files":${if (violations.isEmpty()) "[]" else "{$files}"}}"""
    }

    /** Writes the report to a file and makes Deptrac print it; a long one does not fit on a command line. */
    protected fun deptracPrints(json: String) {
        write("report.json", json)
        fakeDeptrac("cat report.json")
    }
}
