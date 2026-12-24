package io.github.dykyiroman.layerfence.setup

import com.intellij.openapi.components.service
import com.intellij.openapi.options.SearchableConfigurable
import com.intellij.openapi.project.Project
import io.github.dykyiroman.layerfence.analysis.DeptracRunService
import io.github.dykyiroman.layerfence.analysis.RunReason
import io.github.dykyiroman.layerfence.settings.LayerFenceSettings
import javax.swing.JComponent

/** `PHP | Quality Tools | LayerFence`. */
internal class LayerFenceConfigurable(private val project: Project) : SearchableConfigurable {
    var page: SettingsPage? = null
        private set

    private val settings get() = LayerFenceSettings.getInstance(project)

    override fun getId(): String = "io.github.dykyi-roman.layerfence.settings"

    override fun getDisplayName(): String = "LayerFence"

    override fun createComponent(): JComponent {
        val created = SettingsPage(project)
        page = created
        created.setValues(SettingsValues.of(settings))
        created.scan()
        return created.component
    }

    override fun isModified(): Boolean {
        val shown = page?.values()?.normalized() ?: return false
        return shown != SettingsValues.of(settings)
    }

    override fun apply() {
        val current = page ?: return
        current.stopEditing()
        val saved = SettingsValues.of(settings)
        val values = current.values().normalized()
        if (values == saved) return
        values.applyTo(settings)
        // The user has just set it up and waits for the result.
        if (values.needsRunAfter(saved)) project.service<DeptracRunService>().requestRun(RunReason.MANUAL)
    }

    override fun reset() {
        page?.setValues(SettingsValues.of(settings))
    }

    override fun disposeUIResources() {
        page?.dispose()
        page = null
    }
}
