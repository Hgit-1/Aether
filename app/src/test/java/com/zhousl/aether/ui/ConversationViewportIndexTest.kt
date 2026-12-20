package com.zhousl.aether.ui

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

class ConversationViewportIndexTest {
    private data class Row(val index: Int, val offset: Int)

    @Test
    fun viewportMatchesReferenceForSparseTargetsAndClippedRows() {
        val random = Random(147)
        repeat(5_000) {
            var target = 0
            val targets = List(random.nextInt(120)) { target += random.nextInt(1, 6); target }
            var row = random.nextInt(400)
            val visible = List(random.nextInt(24)) {
                row += random.nextInt(1, 6)
                Row(row, random.nextInt(-100, 500))
            }
            val probe = random.nextInt(400).toFloat()
            val firstVisibleIndex = visible.firstOrNull()?.index ?: 0
            val reference = targets.indexOfLast { index ->
                index < firstVisibleIndex ||
                    visible.firstOrNull { it.index == index }?.let { it.offset <= probe } == true
            }.coerceAtLeast(0)
            assertEquals(reference, ConversationViewportIndex(targets).currentIndex(visible, probe, Row::index, Row::offset))
        }
    }

    @Test
    fun displayToolsKeepFirstBlockAndLastInvocationWithoutCopyingAllTools() {
        val blocks = listOf(
            listOf("read"),
            listOf("phone-1", "browser-1"),
            listOf("phone-2", "phone-3"),
            listOf("browser-2", "write"),
        )
        fun index(phone: Boolean, browser: Boolean): DisplayToolIndex<String> =
            indexDisplayTools(blocks, phone, browser, { it }, { it.startsWith("phone") }, { it.startsWith("browser") })

        assertEquals(DisplayToolIndex(1, 1, "phone-3", "browser-2"), index(true, true))
        assertEquals(DisplayToolIndex(firstPhoneBlock = 1, lastPhoneTool = "phone-3"), index(true, false))
        assertEquals(DisplayToolIndex<String>(), index(false, false))
    }
}
