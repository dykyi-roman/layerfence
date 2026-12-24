package io.github.dykyiroman.layerfence.setup

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.io.FileUtil
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * What a project offers for the settings. All lists are sorted, the folders closest to the root first.
 *
 * @property deptracFolders folders with a `composer.json` and an installed `vendor/bin/deptrac`.
 */
internal data class ProjectFiles(
    val configs: List<Path> = emptyList(),
    val deptracFolders: List<Path> = emptyList(),
    val composerFolders: List<Path> = emptyList(),
)

/** Looks for Deptrac configs and installations. Reads file names only and starts nothing. Does disk work. */
internal object ProjectScan {
    /** How many folders below the root are searched. */
    private const val DEPTH = 4

    private val config = Regex("""((deptrac|depfile).*\.ya?ml)|deptrac\.php""")
    private val skippedFolders = setOf("vendor", "node_modules")

    fun scan(root: Path): ProjectFiles {
        val visitor = Visitor(root)
        if (Files.isDirectory(root)) Files.walkFileTree(root, emptySet(), DEPTH + 1, visitor)
        val order = compareBy<Path>({ it.nameCount }, { it.toString() })
        return ProjectFiles(
            visitor.configs.sortedWith(order),
            visitor.deptracFolders.sortedWith(order),
            visitor.composerFolders.sortedWith(order),
        )
    }

    /** Collects what [scan] returns. */
    class Visitor(private val root: Path) : SimpleFileVisitor<Path>() {
        val configs = mutableListOf<Path>()
        val deptracFolders = mutableListOf<Path>()
        val composerFolders = mutableListOf<Path>()

        override fun preVisitDirectory(folder: Path, attributes: BasicFileAttributes): FileVisitResult {
            ProgressManager.checkCanceled()
            val name = folder.fileName?.toString().orEmpty()
            val skipped = folder != root && (name in skippedFolders || name.startsWith("."))
            return if (skipped) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE
        }

        override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
            // A folder at the depth limit is handed over as a file.
            if (attributes.isDirectory) return FileVisitResult.CONTINUE
            val name = file.fileName.toString()
            // Deptrac writes the baseline itself; it is never a config of its own.
            if (config.matches(name) && !name.contains("baseline", ignoreCase = true)) configs.add(file)
            if (name == "composer.json") {
                val folder = file.parent
                composerFolders.add(folder)
                if (Files.isRegularFile(folder.resolve("vendor/bin/deptrac"))) deptracFolders.add(folder)
            }
            return FileVisitResult.CONTINUE
        }

        override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult = FileVisitResult.CONTINUE

        /** The inherited method throws when a folder could not be read to the end. */
        override fun postVisitDirectory(folder: Path, exception: IOException?): FileVisitResult =
            FileVisitResult.CONTINUE
    }

    /**
     * [path] as seen from [folder], with forward slashes: such a path is right on this computer and in a
     * container alike. Empty when both are the same; absolute when there is no relative way.
     */
    fun relative(folder: Path, path: Path): String {
        val result = try {
            folder.toAbsolutePath().normalize().relativize(path.toAbsolutePath().normalize())
        } catch (_: IllegalArgumentException) {
            path
        }
        return FileUtil.toSystemIndependentName(result.toString())
    }
}
