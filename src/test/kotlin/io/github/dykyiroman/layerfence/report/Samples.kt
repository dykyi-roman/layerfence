package io.github.dykyiroman.layerfence.report

import com.google.gson.JsonParser
import org.junit.Assert.assertTrue
import java.io.File

/** A recorded run of a real Deptrac, described by its `*.meta.json`. */
internal data class Sample(val name: String, val exitCode: Int, val stdout: String) {
    override fun toString() = name
}

internal object Samples {
    val all: List<Sample> by lazy {
        val root = File(checkNotNull(javaClass.getResource("/reports")) { "no samples on the classpath" }.toURI())
        root.walk().filter { it.name.endsWith(".meta.json") }.sorted().map(::load).toList()
            .also { assertTrue("no samples found", it.isNotEmpty()) }
    }

    fun load(version: String, case: String): Sample = all.single { it.name == "$version/$case" }

    private fun load(meta: File): Sample {
        val json = JsonParser.parseString(meta.readText()).asJsonObject
        return Sample(
            name = "${meta.parentFile.name}/${meta.name.removeSuffix(".meta.json")}",
            exitCode = json.get("exitCode").asInt,
            stdout = meta.resolveSibling(json.get("stdoutFile").asString).readText(),
        )
    }
}

internal fun parsed(output: String): DeptracReport =
    checkNotNull(ReportParser.parse(output)) { "expected a report in: ${output.take(500)}" }
