package io.github.dykyiroman.layerfence.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.measureTimedValue

class ReportParserTest {
    private val summary = """"Report": {"Violations": 1, "Skipped violations": 0, "Uncovered": 0,
        "Allowed": 0, "Warnings": 0, "Errors": 0}"""

    private fun report(files: String) = "{\n$summary,\n\"files\": $files\n}"

    private fun oneMessage(message: String = "A must not depend on B (X on Y)", rest: String = """"line": 3, "type": "error"""") =
        report("""{"/a.php": {"messages": [{"message": "$message", $rest}], "violations": 1}}""")

    private fun only(output: String) = parsed(output).violations.single()

    private fun assertNoReport(output: String) = assertNull(output.take(500), ReportParser.parse(output))

    @Test
    fun `unknown message text keeps the message without names`() {
        val violation = only(oneMessage("Something new about A and B (X on Y)"))

        assertEquals("Something new about A and B (X on Y)", violation.message)
        assertNull(violation.depender)
        assertNull(violation.dependent)
        assertNull(violation.dependerLayer)
        assertNull(violation.dependentLayer)
    }

    @Test
    fun `a layer name containing on leaves both layers empty`() {
        val violation = only(oneMessage("A must not depend on B (Add on Services on Domain)"))

        assertEquals("A", violation.depender)
        assertEquals("B", violation.dependent)
        assertNull(violation.dependerLayer)
        assertNull(violation.dependentLayer)
    }

    @Test
    fun `an uncovered dependency has one layer, whatever its name`() {
        val violation = only(oneMessage("A has uncovered dependency on B (Read on demand (v2))"))

        assertEquals("Read on demand (v2)", violation.dependerLayer)
        assertNull(violation.dependentLayer)
    }

    @Test
    fun `a missing or odd line keeps the violation`() {
        for (rest in listOf(""""type": "error"""", """"line": null""", """"line": "x"""", """"line": 1.5""", """"line": 0""", """"line": {}""")) {
            assertNull(rest, only(oneMessage(rest = rest)).line)
        }
    }

    @Test
    fun `an unknown type counts as an error`() {
        assertEquals(Severity.ERROR, only(oneMessage(rest = """"line": 3, "type": "fatal"""")).severity)
    }

    @Test
    fun `fields added by newer versions are ignored`() {
        val output = """{"Version": {"a": 1}, ${summary.replace("\"Errors\": 0", "\"Errors\": 0, \"New\": \"x\"")},
            "files": {"/a.php": {"extra": [], "messages": [{"message": "m", "line": 1, "type": "error", "code": 7}]}}}"""

        assertEquals(1, parsed(output).violations.size)
    }

    @Test
    fun `braces in text around the report do not hide it`() {
        val before = "Warning: Undefined key {name} in /app/{x}.php on line 3\n{ not json\n{\"other\": 1}\n{unclosed\n"
        val result = parsed(before + oneMessage() + "\nDeprecated: {closure} is old\n")

        assertEquals(1, result.violations.size)
        assertEquals(
            listOf(
                "Warning: Undefined key {name} in /app/{x}.php on line 3",
                "{ not json",
                "{\"other\": 1}",
                "{unclosed",
                "Deprecated: {closure} is old",
            ),
            result.notices.map { it.message },
        )
    }

    @Test
    fun `a syntax error without a readable reason still names the file`() {
        val output = "Syntax Error on File /a.php\nWarning: something in /b.php on line 4\n${report("[]")}"

        assertEquals(
            listOf(Notice("Syntax Error on File /a.php", "/a.php"), Notice("Warning: something in /b.php on line 4")),
            parsed(output).notices,
        )
    }

    @Test
    fun `CRLF line ends read the same as LF`() {
        for (sample in Samples.all.filter { it.stdout.isNotBlank() }) {
            assertEquals(sample.name, parsed(sample.stdout), parsed(sample.stdout.replace("\n", "\r\n")))
        }
    }

    @Test
    fun `terminal colours around the report are ignored`() {
        val escape = "\u001B"
        val plain = Samples.load("4.7.3", "syntax-error-only").stdout
        val coloured = plain.lines().joinToString("\r\n") {
            if (it.startsWith("Syntax error,")) "$escape[37;41m$it$escape[39;49m" else it
        }

        assertTrue(escape in coloured)
        assertEquals(parsed(plain), parsed(coloured))
    }

    @Test
    fun `empty output`() {
        assertNoReport("")
        assertNoReport(" \r\n\n")
    }

    @Test
    fun `text without a report`() {
        for (output in listOf("Fatal error: out of memory", "Command 'x {y}' not found\n{oops}", "{\"a\": 1}", "[]")) {
            assertNoReport(output)
        }
    }

    @Test
    fun `a report cut anywhere is no report`() {
        val full = Samples.load("4.7.3", "violations").stdout.trimEnd()
        val start = full.indexOf('{')

        for (length in (start + 1 until full.length step 7) + (full.length - 1)) {
            assertNull("cut at $length", ReportParser.parse(full.take(length)))
        }
    }

    @Test
    fun `broken JSON and JSON of another shape`() {
        val outputs = listOf(
            "{\"Report\": }",
            "{\"Report\": 1}",
            "{\"Report\": {}, \"files\": []}",
            "{$summary}",
            report("[1]"),
            report("\"none\""),
            report("{\"/a.php\": {}}"),
            report("{\"/a.php\": {\"messages\": [1]}}"),
            report("{\"/a.php\": {\"messages\": [{\"line\": 1}]}}"),
        )
        outputs.forEach(::assertNoReport)
    }

    @Test
    fun `5000 violations`() {
        val messages = (1..5000).joinToString(",\n") {
            """{"message": "App\\Domain\\C$it must not depend on App\\Infra\\G (Domain on Infra)", "line": $it, "type": "error"}"""
        }
        val output = report("{\"/a.php\": {\"messages\": [\n$messages\n], \"violations\": 5000}}")

        val (result, time) = measureTimedValue { parsed(output) }

        println("5000 violations, ${output.length} characters, parsed in $time")
        assertEquals(5000, result.violations.size)
    }
}
