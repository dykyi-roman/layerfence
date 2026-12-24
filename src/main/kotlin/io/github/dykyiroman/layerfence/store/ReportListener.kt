package io.github.dykyiroman.layerfence.store

import com.intellij.util.messages.Topic

/** Told on the UI thread that [ReportStore.snapshot] changed: a run started, ended, failed or was cancelled. */
fun interface ReportListener {
    fun reportChanged()

    companion object {
        @JvmField
        @Topic.ProjectLevel
        val TOPIC: Topic<ReportListener> = Topic.create("LayerFence report", ReportListener::class.java)
    }
}
