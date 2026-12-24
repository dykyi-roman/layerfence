package io.github.dykyiroman.layerfence.settings

import com.intellij.openapi.components.BaseState
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.SimplePersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.StoragePathMacros
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project

/**
 * Per-project settings. The command is executed on this computer, so everything is kept in the personal
 * `workspace.xml` and never in files that travel with the project.
 */
@Service(Service.Level.PROJECT)
@State(name = "LayerFenceSettings", storages = [Storage(StoragePathMacros.WORKSPACE_FILE)])
class LayerFenceSettings : SimplePersistentStateComponent<LayerFenceSettings.Options>(Options()) {
    class Options : BaseState() {
        var command by string()
        var workingDirectory by string()
        var configFiles by list<String>()
        var pathMappings by list<PathMapping>()
        var timeoutSeconds by property(DEFAULT_TIMEOUT_SECONDS)
        var runOnChange by property(true)
        var reportSkipped by property(false)
    }

    /** How to start Deptrac, without `analyse` and its options. Empty means not configured. */
    var command: String
        get() = state.command.orEmpty()
        set(value) {
            state.command = value
        }

    /** Empty means the project root. */
    var workingDirectory: String
        get() = state.workingDirectory.orEmpty()
        set(value) {
            state.workingDirectory = value
        }

    /** Empty means one run without `--config-file`. */
    var configFiles: List<String>
        get() = state.configFiles.toList()
        set(value) {
            state.configFiles = value.toMutableList()
        }

    var pathMappings: List<PathMapping>
        get() = state.pathMappings.map { it.copy() }
        set(value) {
            state.pathMappings = value.map { it.copy() }.toMutableList()
        }

    /** The limit for each Deptrac process. */
    var timeoutSeconds: Int
        get() = state.timeoutSeconds
        set(value) {
            state.timeoutSeconds = value
        }

    var runOnChange: Boolean
        get() = state.runOnChange
        set(value) {
            state.runOnChange = value
        }

    var reportSkipped: Boolean
        get() = state.reportSkipped
        set(value) {
            state.reportSkipped = value
        }

    companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 300

        fun getInstance(project: Project): LayerFenceSettings = project.service()
    }
}
