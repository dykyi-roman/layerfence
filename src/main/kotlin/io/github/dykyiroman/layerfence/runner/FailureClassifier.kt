package io.github.dykyiroman.layerfence.runner

/**
 * Explains a run that printed no report. Docker writes some errors to standard output, and Deptrac wraps its
 * messages in the middle of words, so both streams are searched with all whitespace removed.
 */
internal object FailureClassifier {
    private const val DETAILS_LENGTH = 4000
    private const val EXIT_NOT_FOUND = 127
    private const val EXIT_KILLED = 137

    private val terminalColour = Regex("\u001B\\[[0-9;]*m")

    /** PHP prints these first, often by dozens, and they would push the reason out of the details. */
    private val deprecation = Regex("""(PHP )?Deprecated: .*""")
    private val missingDefaultConfig = Regex("""file"[^"]*(deptrac|depfile)[^"]*\.(yaml|yml|php)"doesnotexist""")

    private val notRunning = listOf("Nosuchcontainer", "isnotrunning", "ispaused", "isrestarting")
    private val stoppedComposeService = Regex("""service"[^"]*"isnotrunning""")

    /** Ordered: the first matching rule wins. */
    private val rules: List<Pair<FailureKind, (String) -> Boolean>> = listOf(
        rule(FailureKind.TERMINAL_REQUIRED, "cannotattachstdintoaTTY", "theinputdeviceisnotaTTY"),
        // The last one is what older versions of Docker say on Windows.
        rule(
            FailureKind.DOCKER_UNAVAILABLE,
            "failedtoconnecttothedockerAPI",
            "CannotconnecttotheDockerdaemon",
            "errorduringconnect",
        ),
        FailureKind.CONTAINER_NOT_RUNNING to { text ->
            "Errorresponsefromdaemon" in text && notRunning.any { it in text } ||
                stoppedComposeService.containsMatchIn(text)
        },
        FailureKind.WORKING_DIRECTORY_MISSING to { text -> "OCIruntimeexecfailed" in text && "chdirtocwd" in text },
        FailureKind.DEPTRAC_NOT_FOUND to { text ->
            "OCIruntimeexecfailed" in text && "executablefilenotfound" in text
        },
        rule(FailureKind.DEPTRAC_NOT_FOUND, "Couldnotopeninputfile:"),
        FailureKind.CONFIG_NOT_FOUND to { text ->
            "NoDeptracconfigfound" in text ||
                missingDefaultConfig.containsMatchIn(text) ||
                ("Couldnotload" in text && "doesnotexist" in text)
        },
        // The last one is about a folder named in `paths` of the config.
        rule(FailureKind.CONFIG_BROKEN, "Couldnotload", "doesnotcontainvalidYAML", "isnotadirectoryorisnotreadable"),
    )

    fun classify(exitCode: Int, stdout: String, stderr: String): RunResult.Failure {
        val original = listOf(stderr, stdout)
            .map { it.replace(terminalColour, "").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
        val compact = original.filterNot { it.isWhitespace() }

        val kind = rules.firstOrNull { (_, matches) -> matches(compact) }?.first
            ?: FailureKind.COMMAND_NOT_FOUND.takeIf { exitCode == EXIT_NOT_FOUND && "notfound" in compact }
            ?: FailureKind.NO_REPORT
        return RunResult.Failure(kind, details(original, exitCode))
    }

    private fun details(original: String, exitCode: Int): String {
        val text = original.lines().filterNot { deprecation.matches(it.trim()) }.joinToString("\n").trim()
        return when {
            text.length > DETAILS_LENGTH -> text.take(DETAILS_LENGTH) + "…"
            text.isNotEmpty() -> text
            exitCode == EXIT_KILLED ->
                "Exit code $exitCode: the process was killed. The container was stopped, or the memory ran out."
            else -> "Exit code $exitCode, no error message."
        }
    }

    private fun rule(kind: FailureKind, vararg markers: String): Pair<FailureKind, (String) -> Boolean> =
        kind to { text -> markers.any { it in text } }
}
