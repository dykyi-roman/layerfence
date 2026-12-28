package io.github.dykyiroman.layerfence.setup

import com.intellij.openapi.util.io.FileUtil
import io.github.dykyiroman.layerfence.runner.CommandArguments
import io.github.dykyiroman.layerfence.settings.PathMapping
import org.jdom.Element
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** Where the PHP interpreter of a project runs, as far as a Deptrac command can be made from it. */
internal sealed interface InterpreterSetup {
    /** The PHP program: a name or path inside the container, or a path on this computer. */
    val php: String

    data class Compose(
        val service: String,
        override val php: String,
        /** `exec` in a running service, otherwise `run` in a new container. */
        val exec: Boolean,
        /** Full paths of the Compose files. */
        val files: List<String>,
    ) : InterpreterSetup

    data class Image(val image: String, override val php: String, val remoteFolder: String) : InterpreterSetup

    data class Local(override val php: String) : InterpreterSetup

    companion object {
        /**
         * [data] is what the interpreter saves about itself. Null for an interpreter no command can be made for,
         * such as one over SSH.
         */
        fun of(data: Element, isRemote: Boolean, phpPath: String?): InterpreterSetup? {
            if (!isRemote) return Local(phpPath?.takeIf { it.isNotBlank() } ?: "php")
            val remote = data.getChild("remote_data") ?: return null
            val php = remote.getAttributeValue("INTERPRETER_PATH")?.takeIf { it.isNotBlank() } ?: "php"

            val service = remote.getAttributeValue("DOCKER_COMPOSE_SERVICE_NAME")
            if (!service.isNullOrEmpty()) {
                val exec = remote.getChild("type_data")?.getAttributeValue("command") == "EXEC"
                val files = remote.getChild("dockerComposeConfigurationPaths")?.getChildren("item").orEmpty()
                    .mapNotNull { it.getAttributeValue("value")?.takeIf(String::isNotBlank) }
                return Compose(service, php, exec, files)
            }

            val image = remote.getAttributeValue("DOCKER_IMAGE_NAME")
            val folder = remote.getAttributeValue("DOCKER_REMOTE_PROJECT_PATH")
            if (image.isNullOrEmpty() || folder == null || !folder.startsWith("/")) return null
            return Image(image, php, folder)
        }
    }
}

/**
 * A command the settings page offers, with what has to be filled in along with it.
 *
 * @property workingDirectory relative to the project root, empty for the root itself.
 */
internal data class CommandOffer(
    val source: Source,
    val command: String,
    val workingDirectory: String,
    val mapping: PathMapping? = null,
) {
    /**
     * The command in at most [length] characters. Whole names are left out of the middle: half a name would look like a
     * mistake. More is kept of the end, where the image, the PHP and Deptrac tell the commands apart.
     */
    fun shortCommand(length: Int): String {
        if (command.length <= length) return command
        val end = command.takeLast(length * 3 / 4).dropWhile { it !in SEPARATORS }
        val start = command.take(length - 1 - end.length).dropLastWhile { it !in SEPARATORS }
        return "$start…$end"
    }

    /** What the offer comes from. */
    sealed interface Source {
        data class Compose(val service: String) : Source

        data class Image(val image: String) : Source

        /** Deptrac installed in [folder], relative to the project root. */
        data class Installed(val folder: String) : Source
    }

    private companion object {
        const val SEPARATORS = " /\\"
    }
}

/** Makes commands from the PHP interpreter of the project. Reads file names, so it does disk work. */
internal object InterpreterCommand {
    private const val DEPTRAC = "vendor/bin/deptrac"

    // The names come from a file of the project: none of them may turn into an option of Docker.
    private val serviceName = Regex("""[A-Za-z0-9][A-Za-z0-9._-]*""")
    private val imageName = Regex("""[A-Za-z0-9][A-Za-z0-9._/:@-]*""")

    /** In the order in which Docker Compose looks for them. */
    private val composeNames = listOf("compose.yaml", "compose.yml", "docker-compose.yml", "docker-compose.yaml")

    /**
     * The command for a container first, then one for each folder with an installed Deptrac, run by the PHP of
     * this computer.
     */
    fun offers(interpreter: InterpreterSetup?, root: Path, deptracFolders: List<Path>): List<CommandOffer> {
        // A project inside WSL has a network path, and its commands run in Linux.
        val inWsl = root.toString().startsWith("\\\\")
        val container = when (interpreter) {
            is InterpreterSetup.Compose -> compose(interpreter, root, deptracFolders.firstOrNull() ?: root)
            is InterpreterSetup.Image ->
                deptracFolders.firstOrNull()?.takeUnless { inWsl }?.let { image(interpreter, root, it) }
            is InterpreterSetup.Local, null -> null
        }
        val php = (interpreter as? InterpreterSetup.Local)?.php?.takeUnless { inWsl } ?: "php"
        val installed = deptracFolders.mapNotNull { folder ->
            val relative = ProjectScan.relative(root, folder)
            command(php, listOf(DEPTRAC))?.let { CommandOffer(CommandOffer.Source.Installed(relative), it, relative) }
        }
        return listOfNotNull(container) + installed
    }

    private fun compose(interpreter: InterpreterSetup.Compose, root: Path, folder: Path): CommandOffer? {
        if (!serviceName.matches(interpreter.service)) return null
        val files = try {
            interpreter.files.map { root.resolve(it).normalize() }
        } catch (_: InvalidPathException) {
            return null
        }
        val found = files.size == 1 && foundByDocker(folder.toAbsolutePath().normalize()) == files.single()
        val named = if (found) emptyList() else files.flatMap { listOf("-f", ProjectScan.relative(folder, it)) }
        val action = if (interpreter.exec) listOf("exec") else listOf("run", "--rm", "--no-deps")
        val arguments = listOf("compose") + named + action + interpreter.service
        val command = command("docker", arguments, interpreter.php) ?: return null
        // No mapping: the folder the interpreter names is the same wherever the project lies in the container.
        return CommandOffer(
            CommandOffer.Source.Compose(interpreter.service),
            command,
            ProjectScan.relative(root, folder),
        )
    }

    private fun image(interpreter: InterpreterSetup.Image, root: Path, folder: Path): CommandOffer? {
        if (!imageName.matches(interpreter.image)) return null
        val project = FileUtil.toSystemIndependentName(root.toString())
        val remote = interpreter.remoteFolder
        val relative = ProjectScan.relative(root, folder)
        val inside = if (relative.isEmpty()) remote else remote.trimEnd('/') + "/" + relative
        val arguments = listOf("run", "--rm", "-v", "$project:$remote", "-w", inside, interpreter.image)
        val command = command("docker", arguments, interpreter.php) ?: return null
        return CommandOffer(
            CommandOffer.Source.Image(interpreter.image),
            command,
            relative,
            PathMapping(localPath = project, remotePath = remote),
        )
    }

    private fun command(docker: String, arguments: List<String>, php: String): String? =
        if (php.startsWith("-")) null else command(docker, arguments + php + DEPTRAC)

    /** The typed form of a program with its arguments, null when it cannot be written so that it reads back. */
    private fun command(program: String, arguments: List<String>): String? {
        val parts = listOf(program) + arguments
        // A text field turns a line break into a space.
        if (program.startsWith("-") || parts.any { part -> part.isEmpty() || part.any(Char::isISOControl) }) return null
        val text = parts.joinToString(" ") { if (it.any(Char::isWhitespace)) "\"$it\"" else it }
        return text.takeIf { CommandArguments.split(it) == parts }
    }

    /**
     * The file Docker Compose takes when none is named: it looks in [folder] and then above it. The root of the disk is
     * left out: PhpStorm takes `/docker-…` for the files of a container and throws instead of answering.
     */
    private fun foundByDocker(folder: Path): Path? = generateSequence(folder) { it.parent }
        .takeWhile { it.parent != null }
        .firstNotNullOfOrNull { above -> composeNames.map(above::resolve).firstOrNull(Files::isRegularFile) }
}
