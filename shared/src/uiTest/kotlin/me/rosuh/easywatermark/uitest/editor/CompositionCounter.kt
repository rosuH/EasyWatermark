@file:OptIn(InternalComposeTracingApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi

/**
 * Counts how often each composable of the product's UI runs, from the trace markers the Compose
 * compiler puts into every composable that is not skipped. Nothing in the product counts for it.
 *
 * A name is the function without its package, a lambda inside it `Name.<anonymous>`. The tracer is
 * one per process and cannot be taken away again, so it is installed once and only counts inside
 * [record].
 */
internal object CompositionCounter : CompositionTracer {
    private const val ProductUi = "me.rosuh.easywatermark.ui."
    private val Packages = Regex("^([a-z]+\\.)+")
    private val runs = LinkedHashMap<String, Int>()
    private var recording = false

    override fun isTraceInProgress(): Boolean = recording

    override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
        if (!info.startsWith(ProductUi)) return
        val name = info.substringBefore(" (").removePrefix(ProductUi).replace(Packages, "")
        runs[name] = (runs[name] ?: 0) + 1
    }

    override fun traceEventEnd() = Unit

    fun record(block: () -> Unit): CompositionCounts {
        Composer.setTracer(this)
        runs.clear()
        recording = true
        try {
            block()
        } finally {
            recording = false
        }
        return CompositionCounts(runs.toMap())
    }
}

/** What ran while [CompositionCounter.record] recorded. */
internal class CompositionCounts(private val runs: Map<String, Int>) {
    /** Runs of the composable [name] itself, without its lambdas. */
    operator fun get(name: String): Int = runs[name] ?: 0

    /**
     * The composables that ran or whose lambdas ran and that draw something: without the functions that
     * only return a value (lower case, as `remember…`) and the theme's getters.
     */
    val drawn: Set<String> = runs.keys.map { it.substringBefore(".<anonymous>") }
        .filterTo(mutableSetOf()) { it.first().isUpperCase() && !it.startsWith("EwmTheme.") }

    override fun toString(): String =
        "total ${runs.values.sum()}\n" + runs.entries.sortedByDescending { it.value }.joinToString("\n") { "  ${it.value}  ${it.key}" }
}
