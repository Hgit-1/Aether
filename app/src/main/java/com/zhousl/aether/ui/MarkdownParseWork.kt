package com.zhousl.aether.ui

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

internal const val BackgroundMarkdownThreshold = 4096
internal const val MarkdownParseIntervalMillis = 40L

/**
 * Parse at most one document per interval. While work is in flight, the channel
 * retains only the newest full snapshot, so there is always a final parse.
 */
internal suspend fun <T> collectMarkdownParses(
    inputs: Flow<String>,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    intervalMillis: Long = MarkdownParseIntervalMillis,
    parse: (String) -> T,
    publish: (String, T) -> Unit,
) {
    inputs.conflate().collect { source ->
        val parsed = withContext(dispatcher) { parse(source) }
        publish(source, parsed)
        delay(intervalMillis)
    }
}

internal fun mayReuseMarkdownParse(source: String, parsedSource: String): Boolean =
    parsedSource.isNotEmpty() && source.startsWith(parsedSource)
