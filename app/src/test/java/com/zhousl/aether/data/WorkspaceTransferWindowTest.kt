package com.zhousl.aether.data

import java.io.ByteArrayOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class WorkspaceTransferWindowTest {
    private fun part(input: ByteArray, offset: Long, count: Int, size: Long = input.size.toLong()) =
        WorkspaceFilePayload("test", input.copyOfRange(offset.toInt(), (offset + count).coerceAtMost(input.size.toLong()).toInt()), size)

    @Test fun fastReadUses22CallsForOneMiBAndPreservesBytes() = runTest {
        val input = ByteArray(1024 * 1024) { (it % 251).toByte() }
        val output = ByteArrayOutputStream()
        var calls = 0
        val size = readWorkspaceChunks(input.size, { off,count -> calls++; part(input, off,count) }, output::write)
        assertArrayEquals(input,output.toByteArray())
        assertEquals(input.size.toLong(), size)
        assertEquals(22,calls)
    }

    @Test fun truncationRetriesSameOffsetAndNeverDuplicatesBytes() = runTest {
        val input = ByteArray(51_500) { (it % 251).toByte() }
        val output = ByteArrayOutputStream()
        val requests = mutableListOf<Pair<Long,Int>>()
        readWorkspaceChunks(input.size, { off,count ->
            requests += off to count
            if (requests.size == 1) throw IncompleteWorkspaceChunk()
            part(input,off,count)
        },output::write)
        assertEquals(0L to FastWorkspaceTransferChunkBytes,requests[0])
        assertEquals(0L to LegacyWorkspaceTransferChunkBytes,requests[1])
        assertTrue(requests.drop(1).all { it.second <= LegacyWorkspaceTransferChunkBytes })
        assertArrayEquals(input,output.toByteArray())
    }

    @Test fun sizeChangeAndUnrelatedErrorsDoNotSilentlyRetry() = runTest {
        val input = ByteArray(64_000)
        var calls = 0
        try {
            readWorkspaceChunks(input.size, { off,count -> calls++; part(input,off,count, input.size.toLong() - calls + 1) }, {})
            fail("Changed size must fail")
        } catch (_: IllegalStateException) {}
        assertEquals(2,calls)
        calls = 0
        try {
            readWorkspaceChunks(input.size, { _,_ -> calls++; error("permission denied") }, {})
            fail("Failure must propagate")
        } catch (e: IllegalStateException) { assertEquals("permission denied",e.message) }
        assertEquals(1,calls)
    }
}
