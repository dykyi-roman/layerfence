package io.github.dykyiroman.layerfence.runner

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path

/** Only names of files matter here, so it runs on every system. */
class WindowsProgramTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val project: Path get() = folder.root.toPath().resolve("project")

    private fun file(name: String): String {
        val file = folder.root.toPath().resolve(name)
        Files.createDirectories(file.parent)
        return Files.writeString(file, "").toString()
    }

    private fun locate(program: String, vararg searchPath: String) =
        WindowsProgram.locate(program, project, searchPath.map { folder.root.resolve(it).path })

    @Test
    fun `a script is started through the file Composer puts next to it`() {
        file("project/vendor/bin/deptrac")
        val bat = file("project/vendor/bin/deptrac.bat")

        assertEquals(bat, locate("vendor/bin/deptrac"))
        assertEquals(bat, locate("vendor/bin/deptrac.bat"))
        assertEquals(bat, locate(project.resolve("vendor/bin/deptrac").toString()))
    }

    @Test
    fun `a name alone is looked for in the search path, in its order`() {
        file("tools/php")
        val first = file("herd/php.bat")
        file("php/php.exe")

        assertEquals(first, locate("php", "missing", "tools", "herd", "php"))
        assertEquals(file("php/php.exe"), locate("php.exe", "herd", "php"))
    }

    @Test
    fun `a name alone is never taken from the project`() {
        file("project/php.bat")

        assertEquals("php", locate("php", "missing"))
    }

    @Test
    fun `what is not found stays as typed`() {
        file("project/vendor/bin/deptrac")

        assertEquals("vendor/bin/deptrac", locate("vendor/bin/deptrac"))
        assertEquals("deptrac", WindowsProgram.locate("deptrac", project, listOf("", "\u0000")))
    }
}
