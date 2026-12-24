package io.github.dykyiroman.layerfence.runner

import org.junit.Assert.assertEquals
import org.junit.Test

class CommandArgumentsTest {
    @Test
    fun `quoted parts stay together`() {
        assertEquals(
            listOf("/Apps/My Tools/php", "a b", "deptrac"),
            CommandArguments.split("""  "/Apps/My Tools/php" 'a b' deptrac  """),
        )
    }

    @Test
    fun `shell syntax is not interpreted`() {
        assertEquals(
            listOf("deptrac;", "touch", "a", "&&", "\$(touch", "b)", "`touch", "c`", "\$HOME", "*"),
            CommandArguments.split("deptrac; touch a && \$(touch b) `touch c` \$HOME *"),
        )
    }

    @Test
    fun `the plugin adds analyse and its options`() {
        assertEquals(
            listOf("deptrac", "analyse", "--formatter=json", "--no-progress"),
            CommandArguments.forRun(listOf("deptrac"), null, false),
        )
        assertEquals(
            listOf("deptrac", "analyse", "--config-file=a b.yaml", "--formatter=json", "--no-progress", "--report-skipped"),
            CommandArguments.forRun(listOf("deptrac"), "a b.yaml", true),
        )
    }

    /** After an option of `analyse` Deptrac 2 ignores it and silently checks against `deptrac.yaml`. */
    @Test
    fun `the config stands before every option of analyse`() {
        val expected = listOf(
            "deptrac", "analyse", "--config-file=a.yaml", "--report-uncovered", "--formatter=json", "--no-progress",
        )

        assertEquals(expected, CommandArguments.forRun(listOf("deptrac", "analyse", "--report-uncovered"), "a.yaml", false))
        assertEquals(expected, CommandArguments.forRun(listOf("deptrac", "--report-uncovered"), "a.yaml", false))
        assertEquals(
            listOf("docker", "exec", "-i", "php", "deptrac", "analyse", "--config-file=a.yaml", "--formatter=json", "--no-progress"),
            CommandArguments.forRun(listOf("docker", "exec", "-i", "php", "deptrac"), "a.yaml", false),
        )
    }

    @Test
    fun `analyse is not added twice`() {
        assertEquals(
            listOf("deptrac", "analyse", "--no-cache", "--formatter=json", "--no-progress"),
            CommandArguments.forRun(listOf("deptrac", "analyse", "--no-cache"), null, false),
        )
    }

    @Test
    fun `one run per config, and one without when there is none`() {
        assertEquals(listOf("a.yaml", "b.yaml"), CommandArguments.configRuns(listOf("a.yaml", " ", "b.yaml", "a.yaml")))
        assertEquals(listOf(null), CommandArguments.configRuns(listOf(" ")))
    }
}
