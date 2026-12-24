package io.github.dykyiroman.layerfence.setup

import com.intellij.openapi.components.Service
import kotlinx.coroutines.CoroutineScope

/** The scope of the background work of the settings page: it ends with the project and with the plugin. */
@Service(Service.Level.PROJECT)
internal class SettingsScope(val scope: CoroutineScope)
