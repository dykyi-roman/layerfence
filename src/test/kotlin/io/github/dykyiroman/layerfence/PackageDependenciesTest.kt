package io.github.dykyiroman.layerfence

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText

/** A plugin about layer rules keeps its own: a package uses only the packages listed before it. */
class PackageDependenciesTest {
    private val sources = Path.of("src/main/kotlin/io/github/dykyiroman/layerfence")
    private val packages = listOf("report", "settings", "runner", "store", "analysis", "setup", "highlight", "toolwindow")

    @Test
    fun `packages do not depend on those after them`() {
        assertEquals(packages.sorted(), sources.listDirectoryEntries().filter { it.isDirectory() }.map { it.name }.sorted())

        for ((index, name) in packages.withIndex()) {
            val used = sources.resolve(name).listDirectoryEntries("*.kt")
                .flatMap { file -> IMPORT.findAll(file.readText()).map { it.groupValues[1] } }
                .toSet()
            assertEquals(name, emptySet<String>(), used - packages.take(index + 1).toSet())
        }
    }

    private companion object {
        val IMPORT = Regex("""(?m)^import io\.github\.dykyiroman\.layerfence\.([a-z]+)\.""")
    }
}
