package io.github.dykyiroman.layerfence.setup

import io.github.dykyiroman.layerfence.runner.RunSettings
import io.github.dykyiroman.layerfence.settings.LayerFenceSettings
import io.github.dykyiroman.layerfence.settings.PathMapping

/** The content of the settings page, apart from its components. */
internal data class SettingsValues(
    val command: String = "",
    val workingDirectory: String = "",
    val configFiles: List<String> = emptyList(),
    val pathMappings: List<PathMapping> = emptyList(),
    val timeoutSeconds: Int = LayerFenceSettings.DEFAULT_TIMEOUT_SECONDS,
    val runOnChange: Boolean = true,
    val reportSkipped: Boolean = false,
) {
    /** Without surrounding spaces and empty rows, and with a time limit the page can show. */
    fun normalized(): SettingsValues = copy(
        command = command.trim(),
        workingDirectory = workingDirectory.trim(),
        configFiles = configFiles.map { it.trim() }.filter { it.isNotEmpty() },
        pathMappings = pathMappings
            .map { PathMapping(it.localPath.trim(), it.remotePath.trim()) }
            .filter { it.localPath.isNotEmpty() || it.remotePath.isNotEmpty() },
        timeoutSeconds = timeoutSeconds.coerceIn(MIN_TIMEOUT, MAX_TIMEOUT),
    )

    fun applyTo(settings: LayerFenceSettings) {
        settings.command = command
        settings.workingDirectory = workingDirectory
        settings.configFiles = configFiles
        settings.pathMappings = pathMappings
        settings.timeoutSeconds = timeoutSeconds
        settings.runOnChange = runOnChange
        settings.reportSkipped = reportSkipped
    }

    fun toRunSettings(): RunSettings =
        RunSettings(command, workingDirectory, configFiles, pathMappings, timeoutSeconds, reportSkipped)

    /** Whether saving these values over [previous] is a reason to run Deptrac. */
    fun needsRunAfter(previous: SettingsValues): Boolean =
        command.isNotEmpty() && (
            command != previous.command ||
                workingDirectory != previous.workingDirectory ||
                configFiles != previous.configFiles ||
                pathMappings != previous.pathMappings ||
                reportSkipped != previous.reportSkipped
            )

    companion object {
        const val MIN_TIMEOUT = 1
        const val MAX_TIMEOUT = 86_400

        fun of(settings: LayerFenceSettings): SettingsValues = SettingsValues(
            settings.command,
            settings.workingDirectory,
            settings.configFiles,
            settings.pathMappings,
            settings.timeoutSeconds,
            settings.runOnChange,
            settings.reportSkipped,
        ).normalized()
    }
}
