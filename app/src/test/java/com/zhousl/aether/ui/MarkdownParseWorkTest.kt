package com.zhousl.aether.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MarkdownParseWorkTest {
    @Test fun burstPublishesFirstAndFinalSnapshotWithoutPreparingEveryUpdate() = runTest {
        val first = "## 启动\n" + "a".repeat(4096)
        val last = first + "字".repeat(300)
        val published = mutableListOf<String>()
        val inputs = flow {
            emit(first)
            repeat(300) {
                delay(1)
                emit(first + "字".repeat(it + 1))
            }
        }
        val worker = StandardTestDispatcher(testScheduler,"parse-worker")
        var calls = 0
        collectMarkdownParses(inputs, worker, parse = {
            calls++
            it
        }, publish = { input, result ->
            assertEquals(input,result)
            published += result
        })
        assertEquals(first,published.first())
        assertEquals(last,published.last())
        assertTrue(published.zipWithNext().all { (a,b) -> mayReuseMarkdownParse(b,a) })
        assertTrue("301 incoming snapshots resulted in $calls parses", calls in 2..10)
        println("301 leading/text snapshots → $calls parse calls, final content exact")
    }

    @Test fun unrelatedRevisionsCannotReuseAPreviousParse() {
        assertFalse(mayReuseMarkdownParse("new message","previous message"))
        assertFalse(mayReuseMarkdownParse("first","first and longer"))
        assertTrue(mayReuseMarkdownParse("first and longer","first"))
    }
}
