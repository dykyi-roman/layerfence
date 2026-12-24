package io.github.dykyiroman.layerfence.runner

import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * Finds a program as the terminal of Windows does. Without this help Windows starts only `.exe` files from PATH,
 * so not a `php.bat`, and looks for `vendor/bin/deptrac.bat` in the folder of the IDE.
 */
internal object WindowsProgram {
    private val extensions = listOf(".com", ".exe", ".bat", ".cmd")

    /**
     * A name given with a folder is meant from the [workingDirectory], any other one is looked for in the folders of
     * the [searchPath] and never in the project. Returns [program] itself when there is nothing better.
     */
    fun locate(program: String, workingDirectory: Path, searchPath: List<String>): String {
        val names = (listOf(program) + extensions.map { program + it })
            .filter { name -> extensions.any { name.endsWith(it, ignoreCase = true) } }
        val folders = if (program.any { it == '/' || it == '\\' }) listOf(workingDirectory.toString()) else searchPath
        return folders.firstNotNullOfOrNull { folder -> names.firstNotNullOfOrNull { file(folder, it) } } ?: program
    }

    private fun file(folder: String, name: String): String? = try {
        Path.of(folder).resolve(name).takeIf { Files.isRegularFile(it) }?.toString()
    } catch (_: InvalidPathException) {
        null
    }
}
