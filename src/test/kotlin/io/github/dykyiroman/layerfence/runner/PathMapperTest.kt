package io.github.dykyiroman.layerfence.runner

import io.github.dykyiroman.layerfence.settings.PathMapping
import org.junit.Assert.assertEquals
import org.junit.Test

class PathMapperTest {
    private val mapper = PathMapper(
        listOf(PathMapping("/work/project/", "/app"), PathMapping("/work/libs", "/app/vendor/acme/")),
    )

    @Test
    fun `translates both ways`() {
        assertEquals("/work/project/src/A.php", mapper.toLocal("/app/src/A.php"))
        assertEquals("/app/src/A.php", mapper.toRemote("/work/project/src/A.php"))
        assertEquals("/work/project", mapper.toLocal("/app"))
        assertEquals("/app", mapper.toRemote("/work/project"))
    }

    @Test
    fun `the longest match wins`() {
        assertEquals("/work/libs/B.php", mapper.toLocal("/app/vendor/acme/B.php"))
        assertEquals("/work/project/vendor/other/B.php", mapper.toLocal("/app/vendor/other/B.php"))
    }

    @Test
    fun `a folder name is not matched by its beginning`() {
        assertEquals("/application/A.php", mapper.toLocal("/application/A.php"))
        assertEquals("/work/projects/A.php", mapper.toRemote("/work/projects/A.php"))
    }

    @Test
    fun `the root can be mapped and incomplete pairs are ignored`() {
        val root = PathMapper(listOf(PathMapping("/mnt/box", "/"), PathMapping("", "/app"), PathMapping("/x", " ")))

        assertEquals("/mnt/box/app/A.php", root.toLocal("/app/A.php"))
        assertEquals("/app/A.php", root.toRemote("/mnt/box/app/A.php"))
        assertEquals("/", root.toRemote("/mnt/box"))
    }

    @Test
    fun `a folder typed with backslashes matches both ways`() {
        val windows = PathMapper(listOf(PathMapping("C:\\work\\project", "/app")))

        assertEquals("/app/src/A.php", windows.toRemote("C:\\work\\project\\src\\A.php"))
        assertEquals("/app/src/A.php", windows.toRemote("C:/work/project/src/A.php"))
        assertEquals("C:/work/project/src/A.php", windows.toLocal("/app/src/A.php"))
        assertEquals("config\\deptrac.yaml", windows.toRemote("config\\deptrac.yaml"))
    }

    @Test
    fun `a backslash in a remote path is an ordinary character`() {
        assertEquals("/app\\src/A.php", mapper.toLocal("/app\\src/A.php"))
    }
}
