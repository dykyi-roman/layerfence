package io.github.dykyiroman.layerfence.setup

import com.intellij.openapi.util.JDOMUtil
import com.intellij.openapi.util.SystemInfo
import io.github.dykyiroman.layerfence.runner.CommandArguments
import io.github.dykyiroman.layerfence.settings.PathMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.invariantSeparatorsPathString

class InterpreterCommandTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val root: Path get() = folder.root.toPath().resolve("shop")

    private fun file(path: Path): Path {
        Files.createDirectories(path.parent)
        return Files.writeString(path, "")
    }

    private fun parse(xml: String, isRemote: Boolean = true, php: String? = null): InterpreterSetup? =
        InterpreterSetup.of(JDOMUtil.load("<data>$xml</data>"), isRemote, php)

    private fun compose(vararg files: Path, exec: Boolean = true, service: String = "php", php: String = "php") =
        InterpreterSetup.Compose(service, php, exec, files.map { it.toString() })

    private fun image(image: String = "php:8.5-cli-alpine", php: String = "php") =
        InterpreterSetup.Image(image, php, "/opt/project")

    private fun commands(interpreter: InterpreterSetup?, vararg deptrac: Path) =
        InterpreterCommand.offers(interpreter, root, deptrac.toList()).map { it.command }

    @Test
    fun `what a compose interpreter saves`() {
        fun xml(type: String) = """
            <remote_data INTERPRETER_PATH="php" DOCKER_COMPOSE_SERVICE_NAME="php" DOCKER_REMOTE_PROJECT_PATH="/opt/project">
              $type
              <dockerComposeConfigurationPaths><item value="/p/docker-compose.yml" /></dockerComposeConfigurationPaths>
            </remote_data>"""

        val expected = InterpreterSetup.Compose("php", "php", true, listOf("/p/docker-compose.yml"))
        assertEquals(expected, parse(xml("""<type_data command="EXEC" />""")))
        assertEquals(expected.copy(exec = false), parse(xml("""<type_data command="RUN" />""")))
        assertEquals(expected.copy(exec = false), parse(xml("")))
    }

    @Test
    fun `what other interpreters save`() {
        assertEquals(
            image(),
            parse("""<remote_data INTERPRETER_PATH="php" DOCKER_IMAGE_NAME="php:8.5-cli-alpine" DOCKER_REMOTE_PROJECT_PATH="/opt/project" />"""),
        )
        assertNull("SSH", parse("""<remote_data INTERPRETER_PATH="/usr/bin/php" />"""))
        assertNull("nothing saved", parse(""))
        assertEquals(InterpreterSetup.Local("/usr/bin/php8.4"), parse("", isRemote = false, php = "/usr/bin/php8.4"))
        assertEquals(InterpreterSetup.Local("php"), parse("", isRemote = false, php = ""))
    }

    @Test
    fun `exec and run`() {
        val yml = file(root.resolve("docker-compose.yml"))

        assertEquals(listOf("docker compose exec php php vendor/bin/deptrac"), commands(compose(yml)))
        assertEquals(
            listOf("docker compose run --rm --no-deps php php vendor/bin/deptrac"),
            commands(compose(yml, exec = false)),
        )
        assertEquals(
            listOf("docker compose exec app php8.4 vendor/bin/deptrac"),
            commands(compose(yml, service = "app", php = "php8.4")),
        )
        assertNull(InterpreterCommand.offers(compose(yml), root, emptyList()).single().mapping)
    }

    @Test
    fun `a file is named only when Docker would take another one`() {
        val yml = file(root.resolve("docker-compose.yml"))
        assertEquals(listOf("docker compose exec php php vendor/bin/deptrac"), commands(compose(yml)))

        file(root.resolve("compose.yaml"))
        assertEquals(listOf("docker compose -f docker-compose.yml exec php php vendor/bin/deptrac"), commands(compose(yml)))
    }

    @Test
    fun `two files are both named`() {
        val first = file(root.resolve("docker-compose.yml"))
        val second = file(root.resolve("docker/extra.yml"))

        assertEquals(
            listOf("docker compose -f docker-compose.yml -f docker/extra.yml exec php php vendor/bin/deptrac"),
            commands(compose(first, second)),
        )
    }

    @Test
    fun `a file above the project is found by Docker, one elsewhere is named`() {
        Files.createDirectories(root)
        val above = file(root.parent.resolve("docker-compose.yml"))
        assertEquals(listOf("docker compose exec php php vendor/bin/deptrac"), commands(compose(above)))

        val elsewhere = file(root.parent.resolve("infra/docker-compose.yml"))
        assertEquals(
            listOf("docker compose -f ../infra/docker-compose.yml exec php php vendor/bin/deptrac"),
            commands(compose(elsewhere)),
        )
    }

    @Test
    fun `paths start from the folder of Deptrac`() {
        val yml = file(root.resolve("docker/dev.yml"))
        val code = root.resolve("code")

        val offers = InterpreterCommand.offers(compose(yml), root, listOf(code))

        assertEquals("docker compose -f ../docker/dev.yml exec php php vendor/bin/deptrac", offers[0].command)
        assertEquals("code", offers[0].workingDirectory)
        assertEquals(CommandOffer.Source.Installed("code"), offers[1].source)
    }

    @Test
    fun `an image comes with the folder to mount and the path mapping`() {
        val project = root.invariantSeparatorsPathString

        val offer = InterpreterCommand.offers(image(php = "php8.4"), root, listOf(root)).first()

        assertEquals(
            "docker run --rm -v $project:/opt/project -w /opt/project php:8.5-cli-alpine php8.4 vendor/bin/deptrac",
            offer.command,
        )
        assertEquals("", offer.workingDirectory)
        assertEquals(PathMapping(project, "/opt/project"), offer.mapping)
        val inCode = InterpreterCommand.offers(image(), root, listOf(root.resolve("code"))).first()
        assertEquals("code", inCode.workingDirectory)
        assertEquals(
            "docker run --rm -v $project:/opt/project -w /opt/project/code php:8.5-cli-alpine php vendor/bin/deptrac",
            inCode.command,
        )
    }

    @Test
    fun `an image is offered only for a Deptrac on this disk`() {
        assertEquals(emptyList<String>(), commands(image()))
    }

    @Test
    fun `a path with a space or a quote reads back or is not offered`() {
        // No file on Windows can have a double quote in its name.
        val quoted = if (SystemInfo.isWindows) emptyList() else listOf("say \"hi\"")
        for (name in listOf("my shop", "it's", "it's here") + quoted) {
            val project = folder.root.toPath().resolve(name)
            val yml = project.resolve("$name/dev.yml")
            val expected = mapOf(
                compose(yml) to listOf("docker", "compose", "-f", "$name/dev.yml", "exec", "php", "php", "vendor/bin/deptrac"),
                image() to listOf(
                    "docker", "run", "--rm", "-v", "${project.invariantSeparatorsPathString}:/opt/project",
                    "-w", "/opt/project", "php:8.5-cli-alpine", "php", "vendor/bin/deptrac",
                ),
                InterpreterSetup.Local("/opt/$name/php") to listOf("/opt/$name/php", "vendor/bin/deptrac"),
            )
            for ((interpreter, arguments) in expected) {
                val offered = InterpreterCommand.offers(interpreter, project, listOf(project)).firstOrNull {
                    interpreter is InterpreterSetup.Local || it.source !is CommandOffer.Source.Installed
                }
                assertTrue("nothing for $interpreter", offered != null || name != "my shop")
                if (offered != null) assertEquals("$name: ${offered.command}", arguments, CommandArguments.split(offered.command))
            }
        }
        assertEquals(listOf("\"/my php/php\" vendor/bin/deptrac"), commands(InterpreterSetup.Local("/my php/php"), root))
        assertEquals(
            listOf("\"C:\\Program Files\\PHP\\php.exe\" vendor/bin/deptrac"),
            commands(InterpreterSetup.Local("C:\\Program Files\\PHP\\php.exe"), root),
        )
        assertEquals(emptyList<String>(), commands(InterpreterSetup.Local("/opt/it's/php"), root))
    }

    @Test
    fun `the short form leaves out whole names`() {
        fun short(command: String) = CommandOffer(CommandOffer.Source.Installed(""), command, "").shortCommand(60)

        assertEquals("php vendor/bin/deptrac", short("php vendor/bin/deptrac"))
        assertEquals(
            "docker run --rm … php:8.5-cli-alpine php vendor/bin/deptrac",
            short("docker run --rm -v /home/me/shop:/opt/project -w /opt/project php:8.5-cli-alpine php vendor/bin/deptrac"),
        )
        assertEquals(
            "/usr/local/Cellar/…/8.4.1/bin/php vendor/bin/deptrac",
            short("/usr/local/Cellar/warehouse-and-delivery-backend-application/8.4.1/bin/php vendor/bin/deptrac"),
        )
    }

    @Test
    fun `a name that would be an option of Docker gives nothing`() {
        val yml = file(root.resolve("docker-compose.yml"))

        assertEquals(emptyList<String>(), commands(compose(yml, service = "--privileged")))
        assertEquals(emptyList<String>(), commands(compose(yml, service = "a b")))
        assertEquals(emptyList<String>(), commands(compose(yml, php = "-v")))
        for (interpreter in listOf(image("--privileged"), image("a b"), image(php = "--init"))) {
            assertEquals(
                interpreter.toString(),
                listOf("php vendor/bin/deptrac"),
                commands(interpreter, root),
            )
        }
    }

    @Test
    fun `PHP of this computer stands in place of php`() {
        val code = root.resolve("code")

        val offers = InterpreterCommand.offers(InterpreterSetup.Local("/usr/bin/php8.4"), root, listOf(root, code))

        assertEquals(List(2) { "/usr/bin/php8.4 vendor/bin/deptrac" }, offers.map { it.command })
        assertEquals(listOf("", "code"), offers.map { it.workingDirectory })
        assertEquals(listOf("php vendor/bin/deptrac"), commands(null, root))
    }

    @Test
    fun `a project inside WSL keeps php and gets no command for an image`() {
        val wsl = Path.of("\\\\wsl$\\Ubuntu\\home\\me\\shop")

        val local = InterpreterCommand.offers(InterpreterSetup.Local("C:/php/php.exe"), wsl, listOf(wsl))
        val image = InterpreterCommand.offers(image(), wsl, listOf(wsl))

        assertEquals(listOf("php vendor/bin/deptrac"), local.map { it.command })
        assertEquals(listOf("php vendor/bin/deptrac"), image.map { it.command })
    }
}
