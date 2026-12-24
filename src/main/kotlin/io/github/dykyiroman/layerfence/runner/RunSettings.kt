package io.github.dykyiroman.layerfence.runner

import io.github.dykyiroman.layerfence.settings.LayerFenceSettings
import io.github.dykyiroman.layerfence.settings.PathMapping

/** What one run needs to know, fixed at the moment it is asked for. See [LayerFenceSettings] for the fields. */
data class RunSettings(
    val command: String,
    val workingDirectory: String = "",
    val configFiles: List<String> = emptyList(),
    val pathMappings: List<PathMapping> = emptyList(),
    val timeoutSeconds: Int = LayerFenceSettings.DEFAULT_TIMEOUT_SECONDS,
    val reportSkipped: Boolean = false,
)

/** A copy that later changes of the settings do not reach. */
fun LayerFenceSettings.toRunSettings(): RunSettings =
    RunSettings(command, workingDirectory, configFiles, pathMappings, timeoutSeconds, reportSkipped)
