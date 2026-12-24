package io.github.dykyiroman.layerfence.runner

import io.github.dykyiroman.layerfence.LayerFenceBundle
import org.jetbrains.annotations.Nls

/** Why there is no result, with a text for the user: what happened and what to do. */
enum class FailureKind(private val key: String) {
    NOT_CONFIGURED("notConfigured"),
    NOT_TRUSTED("notTrusted"),
    COMMAND_NOT_FOUND("commandNotFound"),
    WORKING_DIRECTORY_MISSING("workingDirectoryMissing"),
    DOCKER_UNAVAILABLE("dockerUnavailable"),
    CONTAINER_NOT_RUNNING("containerNotRunning"),
    TERMINAL_REQUIRED("terminalRequired"),
    DEPTRAC_NOT_FOUND("deptracNotFound"),
    CONFIG_NOT_FOUND("configNotFound"),
    CONFIG_BROKEN("configBroken"),
    TIMEOUT("timeout"),
    NO_REPORT("noReport"),
    ;

    val title: @Nls String get() = LayerFenceBundle.message("failure.$key.title")

    val hint: @Nls String get() = LayerFenceBundle.message("failure.$key.hint")
}
