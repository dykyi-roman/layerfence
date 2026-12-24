package io.github.dykyiroman.layerfence

import com.intellij.DynamicBundle
import org.jetbrains.annotations.Nls
import org.jetbrains.annotations.PropertyKey

private const val BUNDLE = "messages.LayerFenceBundle"

/** User-facing texts of the plugin. */
object LayerFenceBundle {
    private val bundle = DynamicBundle(LayerFenceBundle::class.java, BUNDLE)

    fun message(@PropertyKey(resourceBundle = BUNDLE) key: String, vararg params: Any): @Nls String =
        bundle.getMessage(key, *params)
}
