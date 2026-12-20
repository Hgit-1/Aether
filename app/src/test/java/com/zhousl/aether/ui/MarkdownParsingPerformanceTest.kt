package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParsingPerformanceTest {
    @Test fun proseSkipsEveryFullTableHeaderProbeButGfmTableStillReachesParser() {
        val prose = List(800) { "This is paragraph line ${it + 1}." }
        assertEquals(0, prose.zipWithNext().count { (head, separator) -> markdownCanStartPipeTable(head, separator) })
        assertTrue(markdownCanStartPipeTable("a | b", "--- | :---:"))
        assertTrue(markdownCanStartPipeTable("| a | b |", "| --- | :---: |"))
        assertFalse(markdownCanStartPipeTable("a | b", "not a separator"))
    }

    @Test fun imagePrefilterPreservesWhitespaceAndLinkedImages() {
        assertNull(parseMarkdownImageSequence("ordinary paragraph"))
        assertNull(parseMarkdownImageSequence("   "))
        assertEquals("logo.png", parseMarkdownImageSequence("   ![Logo](logo.png)")?.single()?.url)
        assertEquals("logo.png", parseMarkdownImageSequence(" [![Logo](logo.png)](https://example.org)")?.single()?.url)
    }
}
