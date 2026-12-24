package io.github.dykyiroman.layerfence.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SamplesTest {
    private val withOutput = Samples.all.filter { it.stdout.isNotBlank() }
    private val versions = Samples.all.map { it.name.substringBefore('/') }.distinct()

    @Test
    fun `both major versions are recorded`() {
        assertTrue(versions.any { it.startsWith("2.") } && versions.any { it.startsWith("4.") })
    }

    @Test
    fun `every sample with output is a report whose numbers are kept`() {
        for (sample in withOutput) {
            val report = parsed(sample.stdout)
            val summary = report.summary
            val expected = listOf("Violations", "Skipped violations", "Uncovered", "Allowed", "Warnings", "Errors")
                .map { Regex("\"$it\": (\\d+)").find(sample.stdout)!!.groupValues[1].toInt() }

            assertEquals(
                sample.name,
                expected,
                with(summary) { listOf(violations, skippedViolations, uncovered, allowed, warnings, errors) },
            )
            assertEquals(sample.name, summary.violations, report.violations.count { it.severity == Severity.ERROR })
            assertEquals(sample.name, sample.stdout.split("\"message\":").size - 1, report.violations.size)
        }
    }

    @Test
    fun `every recorded message text is understood`() {
        for (sample in withOutput) {
            for (violation in parsed(sample.stdout).violations) {
                assertNotNull(sample.name, violation.line)
                assertNotNull(sample.name, violation.depender)
                assertNotNull(sample.name, violation.dependent)
                assertNotNull(sample.name, violation.dependerLayer)
                if ("uncovered" in violation.message) {
                    assertNull(sample.name, violation.dependentLayer)
                } else {
                    assertNotNull(sample.name, violation.dependentLayer)
                }
            }
        }
    }

    @Test
    fun `no output is no report`() {
        for (sample in Samples.all - withOutput.toSet()) {
            assertNull(sample.name, ReportParser.parse(sample.stdout))
        }
    }

    @Test
    fun `no failed run reads as clean`() {
        for (sample in Samples.all.filter { it.exitCode != 0 }) {
            val report = ReportParser.parse(sample.stdout) ?: continue
            assertFalse(sample.name, report.violations.isEmpty() && report.isComplete)
        }
    }

    @Test
    fun `a file Deptrac cannot read becomes a notice even with exit code 0`() {
        for (version in versions) {
            val report = parsed(Samples.load(version, "syntax-error-only").stdout)

            assertFalse(report.isComplete)
            assertEquals(emptyList<Violation>(), report.violations)
            assertEquals(
                listOf(
                    Notice(
                        "Syntax error, unexpected '}', expecting ';'",
                        "/app/cases/syntax-error-only/Domain/Invoice.php",
                        12,
                    ),
                ),
                report.notices,
            )
        }
    }

    @Test
    fun `a PHP warning before the report is a notice without a file`() {
        for (version in versions) {
            val report = parsed(Samples.load(version, "php-startup-warning").stdout)
            val notice = report.notices.single()

            assertTrue(notice.message.startsWith("Warning: PHP Startup:"))
            assertNull(notice.file)
            assertNull(notice.line)
            assertTrue("a message of PHP itself hides nothing", report.isComplete)
        }
    }

    @Test
    fun `violation fields`() {
        val violation = parsed(Samples.load(versions.first(), "odd-layer-names").stdout).violations.single()

        assertEquals("/app/cases/odd-names/Domain/Order.php", violation.file)
        assertEquals(11, violation.line)
        assertEquals(Severity.ERROR, violation.severity)
        assertEquals("App\\Domain\\Order", violation.depender)
        assertEquals("App\\Infrastructure\\StockGateway", violation.dependent)
        assertEquals("Domain Model", violation.dependerLayer)
        assertEquals("Infra (adapters) [v2]", violation.dependentLayer)
    }

    @Test
    fun `repeated messages are kept`() {
        val violations = parsed(Samples.load(versions.first(), "inherited").stdout).violations

        assertEquals(3, violations.size)
        assertEquals(2, violations.distinct().size)
    }
}
