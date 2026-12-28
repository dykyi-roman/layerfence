package io.github.dykyiroman.layerfence.setup

import com.intellij.openapi.project.Project
import com.jetbrains.php.config.PhpProjectConfigurationFacade
import org.jdom.Element

/** Asks PhpStorm for the PHP interpreter of the project. The only place that uses classes of the PHP plugin. */
internal object ProjectInterpreter {
    fun read(project: Project): InterpreterSetup? = try {
        PhpProjectConfigurationFacade.getInstance(project).interpreter?.let { interpreter ->
            val data = Element("data")
            interpreter.phpSdkAdditionalData.save(data)
            InterpreterSetup.of(data, interpreter.isRemote, interpreter.pathToPhpExecutable)
        }
    } catch (_: LinkageError) {
        // Another version of the PHP plugin: the page does without the offer.
        null
    }
}
