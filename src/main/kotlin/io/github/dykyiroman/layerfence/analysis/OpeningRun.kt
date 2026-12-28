package io.github.dykyiroman.layerfence.analysis

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

/**
 * Asks for a run once the project is open, as if files had changed: they may have while it was closed. New
 * violations are those the first run did not find, so it has to come before the first edit.
 */
internal class OpeningRun : ProjectActivity {
    override suspend fun execute(project: Project) {
        project.service<DeptracRunService>().requestRun(RunReason.FILE_CHANGE)
    }
}
