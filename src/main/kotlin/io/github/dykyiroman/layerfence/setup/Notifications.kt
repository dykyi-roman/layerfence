package io.github.dykyiroman.layerfence.setup

import com.intellij.ide.util.PropertiesComponent
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.util.text.StringUtil.escapeXmlEntities
import io.github.dykyiroman.layerfence.LayerFenceBundle.message
import io.github.dykyiroman.layerfence.analysis.RunFailureListener
import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.settings.LayerFenceSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path

/** A balloon whose button opens the settings. Its [content] is HTML. */
private fun notify(project: Project, title: String, content: String, type: NotificationType) {
    NotificationGroupManager.getInstance()
        .getNotificationGroup("LayerFence")
        .createNotification(title, content, type)
        .addAction(
            NotificationAction.createSimpleExpiring(message("notification.configure")) {
                ShowSettingsUtil.getInstance().showSettingsDialog(project, LayerFenceConfigurable::class.java)
            },
        )
        .notify(project)
}

internal class FailureNotifier(private val project: Project) : RunFailureListener {
    override fun runFailed(kind: FailureKind, failedConfigs: List<String>) {
        val content =
            if (failedConfigs.isEmpty()) kind.hint
            else message("notification.failedConfigs", escapeXmlEntities(failedConfigs.joinToString()), kind.hint)
        notify(project, kind.title, content, NotificationType.ERROR)
    }
}

/**
 * Tells once per project that there is a Deptrac config and no command to check it with. Reads file names
 * only and starts nothing.
 */
internal class FirstRunOffer : ProjectActivity {
    override suspend fun execute(project: Project) {
        val root = project.basePath ?: return
        val properties = PropertiesComponent.getInstance(project)
        if (properties.getBoolean(SHOWN) || LayerFenceSettings.getInstance(project).command.isNotBlank()) return
        val found = withContext(Dispatchers.IO) { ProjectScan.scan(Path.of(root)) }
        if (found.configs.isEmpty()) return

        properties.setValue(SHOWN, true)
        notify(
            project,
            message("notification.found.title"),
            message("notification.found.content"),
            NotificationType.INFORMATION,
        )
    }

    companion object {
        const val SHOWN = "io.github.dykyi-roman.layerfence.setupOffered"
    }
}
