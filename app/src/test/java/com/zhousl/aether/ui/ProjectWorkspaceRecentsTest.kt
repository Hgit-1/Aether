package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectWorkspaceRecentsTest {
    @Test fun mostRecentPathMovesToFrontWithoutDuplicatesAndRespectsLimit() {
        val first = updateProjectRecents(listOf("a.kt", "b.kt", "c.kt"), "b.kt", limit = 3)
        assertEquals(listOf("b.kt", "a.kt", "c.kt"), first)
        val limited = updateProjectRecents(listOf("a", "b", "c"), "d", limit = 3)
        assertEquals(listOf("d", "a", "b"), limited)
        assertEquals(listOf("a"), updateProjectRecents(listOf("a"), " ", limit = 3))
        assertEquals(emptyList<String>(), updateProjectRecents(listOf("a"), "b", limit = 0))
    }
}
