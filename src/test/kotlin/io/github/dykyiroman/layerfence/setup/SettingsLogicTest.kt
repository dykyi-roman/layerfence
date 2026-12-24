package io.github.dykyiroman.layerfence.setup

import io.github.dykyiroman.layerfence.report.DeptracReport
import io.github.dykyiroman.layerfence.report.Notice
import io.github.dykyiroman.layerfence.report.Severity
import io.github.dykyiroman.layerfence.report.Summary
import io.github.dykyiroman.layerfence.report.Violation
import io.github.dykyiroman.layerfence.runner.FailedConfig
import io.github.dykyiroman.layerfence.runner.FailureKind
import io.github.dykyiroman.layerfence.runner.RunResult
import io.github.dykyiroman.layerfence.settings.PathMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.invariantSeparatorsPathString

class SettingsLogicTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val root: Path get() = folder.root.toPath()

    private fun files(vararg names: String) = names.forEach {
        val file = root.resolve(it)
        Files.createDirectories(file.parent)
        Files.writeString(file, "")
    }

    private fun relative(paths: List<Path>) = paths.map { root.relativize(it).invariantSeparatorsPathString }

    @Test
    fun `scan finds configs and installations, but not in vendor, node_modules, hidden or too deep folders`() {
        files(
            "deptrac.yaml", "depfile.yml", "deptrac.php", "tools/deptrac/deptrac-domain.yaml", "a/b/c/d/deptrac.yml",
            "a/b/c/d/e/deptrac.yaml", "vendor/pkg/deptrac.yaml", "node_modules/x/deptrac.yaml",
            ".github/deptrac.yaml", "deptrac.txt", "phpstan.yaml",
            "code/composer.json", "code/vendor/bin/deptrac", "other/composer.json",
        )

        val found = ProjectScan.scan(root)

        assertEquals(
            listOf("depfile.yml", "deptrac.php", "deptrac.yaml", "tools/deptrac/deptrac-domain.yaml", "a/b/c/d/deptrac.yml"),
            relative(found.configs),
        )
        assertEquals(listOf("code"), relative(found.deptracFolders))
        assertEquals(listOf("code", "other"), relative(found.composerFolders))
    }

    @Test
    fun `scan of an empty or missing folder finds nothing`() {
        assertEquals(ProjectFiles(), ProjectScan.scan(root))
        assertEquals(ProjectFiles(), ProjectScan.scan(root.resolve("absent")))
    }

    @Test
    fun `a config is named relative to the working directory`() {
        assertEquals(
            "../tools/deptrac/deptrac-domain.yaml",
            ProjectScan.relative(root.resolve("code"), root.resolve("tools/deptrac/deptrac-domain.yaml")),
        )
        assertEquals("deptrac.yaml", ProjectScan.relative(root, root.resolve("deptrac.yaml")))
        assertEquals("", ProjectScan.relative(root, root))
    }

    @Test
    fun `mapping when the container folder is above the project`() {
        files("src/A.php", "src/B.php")

        val suggested = PathMappingSuggestion.suggest(
            listOf("/var/www/html/shop/src/A.php", "/var/www/html/shop/src/B.php"),
            listOf(root),
        )

        assertEquals(PathMapping(root.invariantSeparatorsPathString, "/var/www/html/shop"), suggested)
    }

    @Test
    fun `mapping when the container folder stands for a folder inside the project`() {
        files("code/src/A.php", "code/src/B.php")

        val suggested = PathMappingSuggestion.suggest(
            listOf("/app/src/A.php", "/app/src/B.php"),
            listOf(root, root.resolve("code")),
        )

        assertEquals(PathMapping(root.resolve("code").invariantSeparatorsPathString, "/app"), suggested)
    }

    @Test
    fun `a file name that exists in several folders is judged by all files`() {
        // The project has a module called app, so cutting /var/www alone also hits, but only for one file.
        files("src/Service.php", "src/Invoice.php", "src/Parcel.php", "app/src/Service.php")

        val suggested = PathMappingSuggestion.suggest(
            listOf("/var/www/app/src/Service.php", "/var/www/app/src/Invoice.php", "/var/www/app/src/Parcel.php"),
            listOf(root),
        )

        assertEquals(PathMapping(root.invariantSeparatorsPathString, "/var/www/app"), suggested)
    }

    @Test
    fun `one chance hit among many files suggests nothing`() {
        files("index.php")

        assertNull(
            PathMappingSuggestion.suggest(
                listOf("/app/public/index.php", "/app/src/A.php", "/app/src/B.php"),
                listOf(root),
            ),
        )
    }

    @Test
    fun `nothing is suggested when no file is found`() {
        files("src/Other.php")

        assertNull(PathMappingSuggestion.suggest(listOf("/app/src/A.php"), listOf(root)))
        assertNull(PathMappingSuggestion.suggest(emptyList(), listOf(root)))
    }

    private fun report(vararg paths: String, notices: List<Notice> = emptyList(), errors: Int = 0) = DeptracReport(
        Summary(paths.size, 0, 0, 0, 0, errors),
        paths.map { Violation(it, 1, Severity.ERROR, "m") },
        notices,
    )

    @Test
    fun `path check counts files through the current mappings`() {
        files("src/A.php")
        val report = report("/app/src/A.php", "/app/src/Gone.php")

        val mapped = PathCheck.of(report, listOf(PathMapping(root.toString(), "/app")), root, listOf(root))
        val unmapped = PathCheck.of(report("/app/src/A.php"), emptyList(), root, listOf(root))

        assertEquals(PathCheck(2, 1), mapped)
        assertEquals(PathCheck(1, 0, PathMapping(root.invariantSeparatorsPathString, "/app")), unmapped)
    }

    private fun answer(result: RunResult, paths: PathCheck? = null) = TestAnswer.of(result, paths)

    @Test
    fun `answer when everything works`() {
        val answer = answer(RunResult.Success(report("/a", "/b")), PathCheck(2, 2))

        assertEquals(TestAnswer.Level.OK, answer.level)
        assertEquals("Deptrac works", answer.title)
        assertEquals(listOf("Violations: 2.", "All 2 reported files were found on this computer."), answer.lines)
        assertNull(answer.suggestion)
    }

    @Test
    fun `answer when the report names no file`() {
        val answer = answer(RunResult.Success(report()), PathCheck(0, 0))

        assertEquals(TestAnswer.Level.WARNING, answer.level)
        assertEquals("Deptrac works, but paths could not be checked", answer.title)
        assertEquals(
            "The report names no files, so path mappings could not be checked. " +
                "Make sure the config covers your source folders.",
            answer.lines.last(),
        )
    }

    @Test
    fun `answer when the files are not here`() {
        val mapping = PathMapping("/home/me/shop", "/app")
        val answer = answer(RunResult.Success(report("/a")), PathCheck(1, 0, mapping))

        assertEquals(TestAnswer.Level.WARNING, answer.level)
        assertEquals("Deptrac works, but its files are not on this computer", answer.title)
        assertEquals("The reported file was not found on this computer. Check the path mappings.", answer.lines[1])
        assertEquals("Suggested mapping: /app in Deptrac is /home/me/shop on this computer.", answer.lines[2])
        assertEquals(mapping, answer.suggestion)
        assertEquals(
            "None of the 3 reported files were found on this computer. Check the path mappings.",
            answer(RunResult.Success(report()), PathCheck(3, 0)).lines[1],
        )
        val partly = answer(RunResult.Success(report()), PathCheck(3, 1))
        assertEquals("1 of 3 reported files were found on this computer. Check the path mappings.", partly.lines[1])
        assertEquals("Deptrac works, but some of its files are not on this computer", partly.title)
    }

    @Test
    fun `answer names the configs that failed`() {
        val failed = FailedConfig("layers.yaml", FailureKind.CONFIG_NOT_FOUND, "Could not load layers.yaml")

        val answer = answer(RunResult.Success(report("/a"), listOf(failed)), PathCheck(1, 1))

        assertEquals(TestAnswer.Level.WARNING, answer.level)
        assertEquals("Only some configs work", answer.title)
        assertEquals(
            "layers.yaml was not checked. The Deptrac config was not found. ${FailureKind.CONFIG_NOT_FOUND.hint}",
            answer.lines.first(),
        )
        assertEquals("layers.yaml: Could not load layers.yaml", answer.details)
    }

    @Test
    fun `answer says which files Deptrac could not read`() {
        val notices = listOf(Notice("Syntax Error", "/app/src/OutboxEvent.php", 30))

        val answer = answer(RunResult.Success(report(notices = notices)), PathCheck(1, 1))

        assertEquals(TestAnswer.Level.WARNING, answer.level)
        assertEquals("Deptrac works, but did not check everything", answer.title)
        assertEquals(
            "Deptrac could not read 1 file, so it was not checked: OutboxEvent.php. If the code is valid, upgrade Deptrac.",
            answer.lines.last(),
        )
    }

    @Test
    fun `answer names the usual cause of errors that the report only counts`() {
        val answer = answer(RunResult.Success(report(errors = 2)), PathCheck(1, 1))

        assertEquals(TestAnswer.Level.WARNING, answer.level)
        assertEquals("Deptrac works, but reports errors", answer.title)
        assertEquals(
            "Deptrac counted 2 errors, but its report does not name them. Usually an entry in skip_violations " +
                "or in the baseline no longer matches anything and can be removed. Run Deptrac in a terminal to see which.",
            answer.lines.last(),
        )
    }

    @Test
    fun `answer to a failure uses the texts of its kind`() {
        for (kind in FailureKind.entries) {
            val answer = answer(RunResult.Failure(kind, "output"))

            assertEquals(TestAnswer.Level.ERROR, answer.level)
            assertEquals(kind.title, answer.title)
            assertEquals(listOf(kind.hint), answer.lines)
            assertEquals("output", answer.details)
        }
    }

    @Test
    fun `terminal options of docker are removed and the rest stays as typed`() {
        val cases = mapOf(
            "docker exec -it my-php php vendor/bin/deptrac" to "docker exec my-php php vendor/bin/deptrac",
            "docker  exec  -ti   my-php  php \"vendor/bin/deptrac\"" to "docker  exec   my-php  php \"vendor/bin/deptrac\"",
            "docker exec -i -t my-php deptrac" to "docker exec -i my-php deptrac",
            "docker exec --tty -w /app my-php deptrac" to "docker exec -w /app my-php deptrac",
            "docker exec -w '/my app' -t my-php deptrac" to "docker exec -w '/my app' my-php deptrac",
            "docker exec -itu www my-php deptrac" to "docker exec -u www my-php deptrac",
            "docker exec -e A=1 -it my-php deptrac" to "docker exec -e A=1 my-php deptrac",
            "/usr/local/bin/docker compose -f dev.yml exec -it php deptrac" to
                "/usr/local/bin/docker compose -f dev.yml exec php deptrac",
            "docker-compose run --tty=true php deptrac" to "docker-compose run php deptrac",
            "\"C:\\Program Files\\Docker\\docker.exe\" exec -it my-php deptrac" to
                "\"C:\\Program Files\\Docker\\docker.exe\" exec my-php deptrac",
        )

        for ((typed, expected) in cases) {
            assertTrue(typed, CommandCheck.asksForTerminal(typed))
            assertEquals(expected, CommandCheck.withoutTerminal(typed))
        }
    }

    @Test
    fun `commands without a terminal option are left alone`() {
        val commands = listOf(
            "", "php vendor/bin/deptrac", "docker exec my-php php vendor/bin/deptrac", "docker exec -i my-php deptrac",
            "docker exec my-php deptrac -t", "docker compose exec -T php deptrac", "make -t deptrac",
            "docker -H tcp://host exec -u root my-php sh -t",
        )

        for (command in commands) {
            assertFalse(command, CommandCheck.asksForTerminal(command))
            assertEquals(command, CommandCheck.withoutTerminal(command))
        }
    }

    @Test
    fun `a config named in the command is noticed`() {
        assertTrue(CommandCheck.namesConfigFile("php vendor/bin/deptrac --config-file=a.yaml"))
        assertTrue(CommandCheck.namesConfigFile("deptrac --config-file a.yaml"))
        assertTrue(CommandCheck.namesConfigFile("php vendor/bin/deptrac analyse -c a.yaml"))
        assertTrue(CommandCheck.namesConfigFile("docker exec my-php deptrac.phar -ca.yaml"))
        assertFalse(CommandCheck.namesConfigFile("docker -c remote exec my-php php -c php.ini vendor/bin/deptrac"))
        assertFalse(CommandCheck.namesConfigFile("php vendor/bin/deptrac --no-cache"))
    }

    @Test
    fun `a config whose name starts with deptrac does not hide the program`() {
        assertTrue(CommandCheck.namesConfigFile("php vendor/bin/deptrac -c deptrac.yaml"))
        assertTrue(CommandCheck.namesConfigFile("php vendor/bin/deptrac analyse -c tools/deptrac-domain.yaml"))
        assertTrue(CommandCheck.namesConfigFile("deptrac.bat -c depfile.yaml"))
    }

    @Test
    fun `a baseline is not a config`() {
        files("deptrac.baseline.yaml", "tools/deptrac-Baseline.yml", "deptrac.yaml")

        assertEquals(listOf("deptrac.yaml"), relative(ProjectScan.scan(root).configs))
    }

    @Test
    fun `several unread files are spoken of as several`() {
        val notices = listOf("A.php", "B.php", "C.php").map { Notice("Syntax Error", "/app/$it", 1) }

        assertEquals(
            "Deptrac could not read 3 files, so they were not checked: A.php, B.php, C.php. " +
                "If the code is valid, upgrade Deptrac.",
            answer(RunResult.Success(report(notices = notices)), PathCheck(1, 1)).lines.last(),
        )
    }

    @Test
    fun `a second mapping is found next to one that already works`() {
        val mapped = (1..40).map { "src/A$it.php" }
        val other = (1..60).map { "lib/B$it.php" }
        files(*(mapped + other).toTypedArray())
        val report = report(*(mapped.map { "/app/$it" } + other.map { "/srv/shared/$it" }).toTypedArray())

        val check = PathCheck.of(report, listOf(PathMapping(root.toString(), "/app")), root, listOf(root))

        assertEquals(PathCheck(100, 40, PathMapping(root.invariantSeparatorsPathString, "/srv/shared")), check)
    }

    @Test
    fun `one missing file among many found ones suggests nothing`() {
        val mapped = (1..99).map { "src/A$it.php" }
        files(*(mapped + "index.php").toTypedArray())
        val report = report(*(mapped.map { "/app/$it" } + "/app/generated/index.php").toTypedArray())

        val check = PathCheck.of(report, listOf(PathMapping(root.toString(), "/app")), root, listOf(root))

        assertEquals(PathCheck(100, 99), check)
    }

    @Test
    fun `a folder that cannot be read to the end does not stop the scan`() {
        val visitor = ProjectScan.Visitor(root)

        assertEquals(FileVisitResult.CONTINUE, visitor.postVisitDirectory(root, IOException("gone")))
    }

    @Test
    fun `a run is needed only for a configured command whose way of running changed`() {
        val old = SettingsValues(command = "deptrac")

        assertFalse(old.needsRunAfter(old))
        assertFalse(old.copy(timeoutSeconds = 9, runOnChange = false).needsRunAfter(old))
        assertTrue(old.copy(reportSkipped = true).needsRunAfter(old))
        assertTrue(old.copy(command = "php deptrac").needsRunAfter(old))
        assertTrue(old.copy(workingDirectory = "code").needsRunAfter(old))
        assertTrue(old.copy(configFiles = listOf("a.yaml")).needsRunAfter(old))
        assertTrue(old.copy(pathMappings = listOf(PathMapping("/a", "/b"))).needsRunAfter(old))
        assertFalse(old.copy(command = "").needsRunAfter(old))
    }
}
