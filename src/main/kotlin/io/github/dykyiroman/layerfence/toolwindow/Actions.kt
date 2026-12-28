package io.github.dykyiroman.layerfence.toolwindow

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.components.service
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindowManager
import io.github.dykyiroman.layerfence.analysis.DeptracRunService
import io.github.dykyiroman.layerfence.analysis.RunReason
import io.github.dykyiroman.layerfence.setup.LayerFenceConfigurable
import io.github.dykyiroman.layerfence.store.ReportStatus
import io.github.dykyiroman.layerfence.store.ReportStore

internal const val TOOL_WINDOW_ID = "LayerFence"

internal fun runAnalysis(project: Project) = project.service<DeptracRunService>().requestRun(RunReason.MANUAL)

internal fun openSettings(project: Project) =
    ShowSettingsUtil.getInstance().showSettingsDialog(project, LayerFenceConfigurable::class.java)

/** An action of the plugin: in the panel, the Tools menu and the search for actions. */
internal abstract class LayerFenceAction : DumbAwareAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val project = e.project
        e.presentation.isEnabled = project != null && isAvailable(project)
    }

    protected open fun isAvailable(project: Project) = true
}

internal class RunAnalysisAction : LayerFenceAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        runAnalysis(project)
        // The result has to be somewhere to be seen, and the caret stays where it is: show, not activate.
        ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID)?.show()
    }
}

internal class StopAnalysisAction : LayerFenceAction() {
    override fun isAvailable(project: Project) =
        project.service<ReportStore>().snapshot.status == ReportStatus.RUNNING

    override fun actionPerformed(e: AnActionEvent) {
        e.project?.service<DeptracRunService>()?.cancel()
    }
}

internal class MarkAllAsSeenAction : LayerFenceAction() {
    override fun isAvailable(project: Project) =
        project.service<ReportStore>().snapshot.violations.any { it.isNew }

    override fun actionPerformed(e: AnActionEvent) {
        e.project?.service<ReportStore>()?.markAllAsSeen()
    }
}

internal class ConfigureAction : LayerFenceAction() {
    override fun actionPerformed(e: AnActionEvent) {
        openSettings(e.project ?: return)
    }
}
