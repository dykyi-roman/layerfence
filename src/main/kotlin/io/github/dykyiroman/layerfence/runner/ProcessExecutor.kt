package io.github.dykyiroman.layerfence.runner

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.GeneralCommandLine.ParentEnvironmentType
import com.intellij.execution.configurations.PathEnvironmentVariableUtil
import com.intellij.execution.process.OSProcessHandler
import com.intellij.execution.process.OSProcessUtil
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessListener
import com.intellij.execution.process.ProcessOutputType
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.SystemInfo
import com.intellij.util.io.BaseOutputReader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.file.Path
import kotlin.time.Duration

/** Runs one process without a shell. On timeout or cancellation the process is killed with all its children. */
internal object ProcessExecutor {
    sealed interface Outcome {
        data class Finished(val exitCode: Int, val stdout: String, val stderr: String) : Outcome
        data class NotStarted(val message: String) : Outcome
        data object TimedOut : Outcome
    }

    suspend fun run(arguments: List<String>, directory: Path, timeout: Duration): Outcome = withContext(Dispatchers.IO) {
        // The console environment makes programs from the shell PATH visible to an IDE started from Finder.
        val commandLine = GeneralCommandLine(listOf(locate(arguments.first(), directory)) + arguments.drop(1))
            .withWorkingDirectory(directory)
            .withCharset(Charsets.UTF_8)
            .withParentEnvironmentType(ParentEnvironmentType.CONSOLE)
        val handler = try {
            QuietProcessHandler(commandLine)
        } catch (e: ExecutionException) {
            return@withContext Outcome.NotStarted(e.message.orEmpty())
        }

        val stdout = StringBuffer()
        val stderr = StringBuffer()
        val exitCode = CompletableDeferred<Int>()
        handler.addProcessListener(object : ProcessListener {
            override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
                if (ProcessOutputType.isStdout(outputType)) stdout.append(event.text)
                if (ProcessOutputType.isStderr(outputType)) stderr.append(event.text)
            }

            override fun processTerminated(event: ProcessEvent) {
                exitCode.complete(event.exitCode)
            }
        })

        try {
            handler.startNotify()
            // Nothing will ever be typed: a program that asks a question must not wait for the answer.
            runCatching { handler.processInput.close() }
            withTimeoutOrNull(timeout) { exitCode.await() }
                ?.let { Outcome.Finished(it, stdout.toString(), stderr.toString()) }
                ?: Outcome.TimedOut
        } finally {
            if (!exitCode.isCompleted) stop(handler.process)
        }
    }

    /**
     * Stops a program and everything it started. A program in another system, such as WSL, does not tell its process
     * number, so `killProcessTree` would leave it running. Such a program is asked to stop itself.
     */
    internal fun stop(process: Process) {
        if (OSProcessHandler.processCanBeKilledByOS(process)) OSProcessUtil.killProcessTree(process) else process.destroy()
    }

    private fun locate(program: String, directory: Path): String {
        if (!SystemInfo.isWindows) return program
        val searchPath = PathEnvironmentVariableUtil.getPathVariableValue()?.let(PathEnvironmentVariableUtil::getPathDirs)
        return WindowsProgram.locate(program, directory, searchPath.orEmpty())
    }

    /** Deptrac says nothing until it is done, so the output is polled rarely. */
    private class QuietProcessHandler(commandLine: GeneralCommandLine) : OSProcessHandler(commandLine) {
        override fun readerOptions(): BaseOutputReader.Options = BaseOutputReader.Options.forMostlySilentProcess()
    }
}
