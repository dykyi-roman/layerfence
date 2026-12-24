package io.github.dykyiroman.layerfence.highlight

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import io.github.dykyiroman.layerfence.report.DeptracReport
import io.github.dykyiroman.layerfence.store.ReportListener
import io.github.dykyiroman.layerfence.store.ReportStore

/** Re-checks the open files when a new report arrives. A run that starts, fails or is cancelled brings none. */
internal class HighlightRefresher(private val project: Project) : ReportListener {
    private var shown: DeptracReport? = null

    override fun reportChanged() {
        val report = project.service<ReportStore>().snapshot.report
        if (report === shown) return
        shown = report
        DaemonCodeAnalyzer.getInstance(project).restart("new Deptrac report")
    }
}
