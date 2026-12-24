package io.github.dykyiroman.layerfence.setup

import io.github.dykyiroman.layerfence.runner.CommandArguments

/** What is likely wrong with a command, judged from its text alone. */
internal object CommandCheck {
    /** One argument and where it stands in the typed text. */
    private data class Token(val value: String, val range: IntRange)

    /** Options of `docker exec` and `docker run` whose value is the next argument. */
    private val valueOptions = setOf(
        "-e", "-u", "-w", "-v", "-p", "-h", "-l", "-m",
        "--env", "--env-file", "--user", "--workdir", "--detach-keys", "--index", "--name", "--volume",
        "--publish", "--hostname", "--label", "--memory", "--network", "--entrypoint", "--platform", "--mount",
    )

    private val deptracPrograms = setOf("deptrac", "deptrac.phar", "deptrac.bat")
    private val dockerPrograms = setOf("docker", "docker.exe", "docker-compose", "docker-compose.exe")

    fun asksForTerminal(command: String): Boolean = terminalOptions(command).isNotEmpty()

    /** [command] without the options that ask Docker for a terminal; the rest stays as typed. */
    fun withoutTerminal(command: String): String {
        var result = command
        for ((token, replacement) in terminalOptions(command).asReversed()) {
            var start = token.range.first
            if (replacement.isEmpty()) while (start > 0 && result[start - 1].isWhitespace()) start--
            result = result.replaceRange(start, token.range.last + 1, replacement)
        }
        return result
    }

    /** True when the command names a config itself, so that configs listed in the settings clash with it. */
    fun namesConfigFile(command: String): Boolean {
        val arguments = CommandArguments.split(command)
        // Before Deptrac, `-c` belongs to Docker or to PHP.
        // Exact names only: a config such as `deptrac.yaml` must not be taken for the program.
        val deptrac = arguments.indexOfLast {
            it == "analyse" || it == "analyze" || fileName(it) in deptracPrograms
        }
        return arguments.withIndex().any { (index, argument) ->
            argument == "--config-file" || argument.startsWith("--config-file=") ||
                deptrac >= 0 && index > deptrac && argument.startsWith("-c")
        }
    }

    /** The terminal options of `docker … exec` and `docker … run`, each with what should stand in its place. */
    private fun terminalOptions(command: String): List<Pair<Token, String>> {
        val tokens = tokens(command)
        val docker = tokens.indexOfFirst { fileName(it.value) in dockerPrograms }
        if (docker < 0) return emptyList()
        var index = docker + 1
        while (index < tokens.size && tokens[index].value != "exec" && tokens[index].value != "run") index++

        val found = mutableListOf<Pair<Token, String>>()
        index++
        // Options end at the name of the container: what follows belongs to the program inside it.
        while (index < tokens.size && tokens[index].value.startsWith("-")) {
            val value = tokens[index].value
            if (value == "--tty" || value == "--tty=true") {
                found += tokens[index] to ""
            } else if (!value.startsWith("--")) {
                val flags = value.drop(1).takeWhile { it in "dit" }
                if ('t' in flags) {
                    val kept = flags.filter { it == 'd' } + value.drop(1 + flags.length)
                    found += tokens[index] to if (kept.isEmpty()) "" else "-$kept"
                }
            }
            if (value in valueOptions || value.length > 2 && !value.startsWith("--") && takesNext(value)) index++
            index++
        }
        return found
    }

    private fun fileName(path: String): String = path.substringAfterLast('/').substringAfterLast('\\')

    /** A cluster such as `-itu`, whose last letter takes the next argument. */
    private fun takesNext(cluster: String): Boolean {
        val rest = cluster.drop(1).dropWhile { it in "dit" }
        return rest.length == 1 && "-$rest" in valueOptions
    }

    private fun tokens(command: String): List<Token> {
        val result = mutableListOf<Token>()
        var index = 0
        while (index < command.length) {
            if (command[index].isWhitespace()) {
                index++
                continue
            }
            val start = index
            val value = StringBuilder()
            var quote: Char? = null
            while (index < command.length && (quote != null || !command[index].isWhitespace())) {
                val char = command[index]
                when {
                    char == quote -> quote = null
                    quote == null && (char == '"' || char == '\'') -> quote = char
                    else -> value.append(char)
                }
                index++
            }
            result += Token(value.toString(), start until index)
        }
        return result
    }
}
