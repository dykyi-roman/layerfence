package io.github.dykyiroman.layerfence.analysis

import com.intellij.util.messages.Topic
import io.github.dykyiroman.layerfence.runner.FailureKind

/** Told on the UI thread that a run the user asked for failed. Runs after a file change fail silently. */
internal fun interface RunFailureListener {
    /** [failedConfigs] names what was not checked when other configs did give a result, else it is empty. */
    fun runFailed(kind: FailureKind, failedConfigs: List<String>)

    companion object {
        @JvmField
        @Topic.ProjectLevel
        val TOPIC: Topic<RunFailureListener> = Topic.create("LayerFence run failure", RunFailureListener::class.java)
    }
}
