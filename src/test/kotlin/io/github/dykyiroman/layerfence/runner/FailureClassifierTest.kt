package io.github.dykyiroman.layerfence.runner

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FailureClassifierTest {
    private fun stderr(text: String, exitCode: Int = 1) = FailureClassifier.classify(exitCode, "", text).kind

    private fun stdout(text: String, exitCode: Int = 127) = FailureClassifier.classify(exitCode, text, "").kind

    private fun recorded(sample: String): FailureKind {
        val meta = checkNotNull(javaClass.getResource("/reports/$sample.meta.json")).readText()
        return stderr(JsonParser.parseString(meta).asJsonObject.get("stderr").asString)
    }

    @Test
    fun `docker errors on standard error`() {
        assertEquals(FailureKind.CONTAINER_NOT_RUNNING, stderr("Error response from daemon: No such container: es-php"))
        assertEquals(
            FailureKind.CONTAINER_NOT_RUNNING,
            stderr("Error response from daemon: container 4f1c is not running"),
        )
        assertEquals(
            FailureKind.DOCKER_UNAVAILABLE,
            stderr("failed to connect to the docker API at unix:///var/run/docker.sock"),
        )
        assertEquals(
            FailureKind.DOCKER_UNAVAILABLE,
            stderr("Cannot connect to the Docker daemon at unix:///var/run/docker.sock. Is the docker daemon running?"),
        )
        assertEquals(
            FailureKind.DOCKER_UNAVAILABLE,
            stderr(
                "failed to connect to the docker API at npipe:////./pipe/docker_engine; check if the path is correct " +
                    "and if the daemon is running: open //./pipe/docker_engine: The system cannot find the file specified.",
            ),
        )
        assertEquals(
            FailureKind.DOCKER_UNAVAILABLE,
            stderr(
                "error during connect: this error may indicate that the docker daemon is not running: " +
                    "Get \"http://%2F%2F.%2Fpipe%2Fdocker_engine/v1.24/containers/my-php/json\": " +
                    "open //./pipe/docker_engine: The system cannot find the file specified.",
            ),
        )
        assertEquals(
            FailureKind.TERMINAL_REQUIRED,
            stderr("cannot attach stdin to a TTY-enabled container because stdin is not a terminal"),
        )
        assertEquals(FailureKind.TERMINAL_REQUIRED, stderr("the input device is not a TTY"))
        assertEquals(FailureKind.DEPTRAC_NOT_FOUND, stderr("Could not open input file: vendor/bin/deptrac"))
    }

    @Test
    fun `docker errors on standard output`() {
        assertEquals(
            FailureKind.DEPTRAC_NOT_FOUND,
            stdout(
                "OCI runtime exec failed: exec failed: unable to start container process: " +
                    "exec: \"deptrac\": executable file not found in \$PATH",
            ),
        )
        assertEquals(
            FailureKind.WORKING_DIRECTORY_MISSING,
            stdout(
                "OCI runtime exec failed: exec failed: unable to start container process: " +
                    "chdir to cwd (\"/nope\") set in config.json failed: no such file or directory",
            ),
        )
    }

    @Test
    fun `recorded Deptrac config errors, wrapped in the middle of words`() {
        for (version in listOf("2.0.7", "4.7.3")) {
            assertEquals(version, FailureKind.CONFIG_BROKEN, recorded("$version/broken-config"))
            assertEquals(version, FailureKind.CONFIG_NOT_FOUND, recorded("$version/missing-config"))
        }
    }

    @Test
    fun `missing config without the config option`() {
        assertEquals(FailureKind.CONFIG_NOT_FOUND, stderr("  file \"deptrac.yaml\" does not exi\n  st"))
        assertEquals(
            FailureKind.CONFIG_NOT_FOUND,
            stderr("No Deptrac config found. Expected one of \"deptrac.php\" or \"deptrac.ya\nml\""),
        )
    }

    @Test
    fun `a shell that did not find the program`() {
        assertEquals(FailureKind.COMMAND_NOT_FOUND, stderr("run.sh: line 2: deptrac: command not found", exitCode = 127))
    }

    @Test
    fun `unknown text is no report and is kept`() {
        val failure = FailureClassifier.classify(1, "something on stdout\n", "Something new went wrong\n")

        assertEquals(FailureKind.NO_REPORT, failure.kind)
        assertEquals("Something new went wrong\nsomething on stdout", failure.details)
        assertEquals("Exit code 3, no error message.", FailureClassifier.classify(3, "", "").details)
        assertTrue(FailureClassifier.classify(1, "x".repeat(10_000), "").details.length < 4100)
    }

    @Test
    fun `every kind has its own title and hint`() {
        val titles = FailureKind.entries.map { it.title }
        val hints = FailureKind.entries.map { it.hint }

        assertEquals(titles.size, titles.toSet().size)
        assertEquals(hints.size, hints.toSet().size)
        // A missing key comes back as "!key!".
        assertTrue((titles + hints).none { it.startsWith("!") || it.isBlank() })
    }

    @Test
    fun `a paused or restarting container`() {
        val states = listOf(
            "is paused, unpause the container before exec",
            "is restarting, wait until the container is running",
        )
        for (state in states) {
            assertEquals(FailureKind.CONTAINER_NOT_RUNNING, stderr("Error response from daemon: Container 638f $state"))
        }
    }

    @Test
    fun `a config that names a missing folder`() {
        assertEquals(
            FailureKind.CONFIG_BROKEN,
            stderr("  Path \"/app/code/nope\" is not a directory or is not reada\n  ble."),
        )
    }

    @Test
    fun `deprecation messages of PHP do not push the reason out of the details`() {
        val noise = "\nDeprecated: Using null as an array offset is deprecated in /app/a.php on line 274\n".repeat(100)
        val reason = "Fatal error: Uncaught Error: Undefined constant in /app/b.php:576"

        assertEquals(reason, FailureClassifier.classify(255, "$noise\n$reason\n", "").details)
        assertEquals("Exit code 255, no error message.", FailureClassifier.classify(255, noise, "").details)
    }

    @Test
    fun `a killed process says so`() {
        val failure = FailureClassifier.classify(137, "", "")

        assertEquals(FailureKind.NO_REPORT, failure.kind)
        assertEquals(
            "Exit code 137: the process was killed. The container was stopped, or the memory ran out.",
            failure.details,
        )
    }

    @Test
    fun `a stopped or unknown compose service`() {
        assertEquals(FailureKind.CONTAINER_NOT_RUNNING, stderr("service \"php\" is not running"))
    }
}
