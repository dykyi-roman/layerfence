package io.github.dykyiroman.layerfence.setup

import com.intellij.ide.util.PropertiesComponent
import com.intellij.notification.Notification
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.EDT
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.util.text.StringUtil.escapeXmlEntities
import io.github.dykyiroman.layerfence.LayerFenceBundle.message
import io.github.dykyiroman.layerfence.analysis.RunFailureListener
import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.settings.LayerFenceSettings
import io.github.dykyiroman.layerfence.store.ReportListener
import io.github.dykyiroman.layerfence.store.ReportStatus
import io.github.dykyiroman.layerfence.store.ReportStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicReference

/** A place for one message, which is taken back when it is outdated. */
internal class MessageSlot(private val project: Project, private val groupId: String) : Disposable {
    private val shown = AtomicReference<Notification?>()

    /** A balloon with one button. Its [content] is HTML. */
    fun show(title: String, content: String, type: NotificationType, button: String, action: () -> Unit) {
        val notification = NotificationGroupManager.getInstance()
            .getNotificationGroup(groupId)
            .createNotification(title, content, type)
            .setRemoveWhenExpired(true)
            .addAction(NotificationAction.createSimpleExpiring(button) { action() })
        shown.getAndSet(notification)?.expire()
        notification.notify(project)
    }

    fun takeBack() {
        shown.getAndSet(null)?.expire()
    }

    /** A message left in the list of notifications keeps a plugin that was turned off in memory. */
    override fun dispose() = takeBack()
}

/** The message about setting up and about runs; its button opens the settings. */
@Service(Service.Level.PROJECT)
internal class Messages(private val project: Project) : Disposable {
    private val slot = MessageSlot(project, "LayerFence")

    fun show(title: String, content: String, type: NotificationType) {
        slot.show(title, content, type, message("notification.configure")) {
            ShowSettingsUtil.getInstance().showSettingsDialog(project, LayerFenceConfigurable::class.java)
        }
    }

    fun takeBack() = slot.takeBack()

    override fun dispose() = slot.dispose()
}

/** Everything was checked, so whatever a message says about an earlier run is no longer true. */
internal class SuccessListener(private val project: Project) : ReportListener {
    override fun reportChanged() {
        val snapshot = project.service<ReportStore>().snapshot
        if (snapshot.status == ReportStatus.SUCCEEDED && snapshot.failedConfigs.isEmpty()) {
            project.service<Messages>().takeBack()
        }
    }
}

internal class FailureNotifier(private val project: Project) : RunFailureListener {
    override fun runFailed(kind: FailureKind, failedConfigs: List<String>) {
        val content =
            if (failedConfigs.isEmpty()) kind.hint
            else message("notification.failedConfigs", escapeXmlEntities(failedConfigs.joinToString()), kind.hint)
        project.service<Messages>().show(kind.title, content, NotificationType.ERROR)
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
        // On the UI thread like every other message, so that two of them cannot cross.
        withContext(Dispatchers.EDT) {
            project.service<Messages>().show(
                message("notification.found.title"),
                message("notification.found.content"),
                NotificationType.INFORMATION,
            )
        }
    }

    companion object {
        const val SHOWN = "io.github.dykyi-roman.layerfence.setupOffered"
    }
}
