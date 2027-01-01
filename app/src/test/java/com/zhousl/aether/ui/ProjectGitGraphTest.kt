package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ProjectGitGraphTest {
    private val first = "1".repeat(40)
    private val second = "2".repeat(40)
    private val base = "3".repeat(40)

    @Test
    fun parsesCommitParentsAndHead() {
        val output = listOf(
            "branch:main",
            "$first\u001f$second $base\u001fHEAD -> refs/heads/main\u001fMain change\u001fAda\u001f2026-12-29",
            "$second\u001f$base\u001frefs/heads/topic\u001fTopic change",
            "$base\u001f\u001f\u001fShared base",
        ).joinToString("\n")
        val data = parseProjectGitGraph(output)
        assertEquals("main", data.branch)
        assertEquals(listOf(first, second, base), data.rows.map { it.commitId })
        assertEquals(listOf("HEAD -> main"), data.rows[0].refs)
        assertEquals(listOf("topic"), data.rows[1].refs)
        assertEquals(listOf(second, base), data.rows[0].parents)
        assertEquals("Ada", data.rows[0].author)
        assertEquals("2026-12-29", data.rows[0].committedAt)
        assertEquals("", data.rows[1].author)
        assertTrue(projectGitGraphCommand().contains("%P"))
        assertTrue(projectGitGraphCommand().contains("%an%x1f%as"))
        assertTrue(projectGitBranchCommand().contains("symbolic-ref"))
    }

    @Test
    fun straightHistoryConnectsAcrossEveryCommitAndEndsAtRoot() {
        val rows = layoutProjectGitLanes(listOf(
            ProjectGitGraphRow(first, listOf(second)),
            ProjectGitGraphRow(second, listOf(base)),
            ProjectGitGraphRow(base, emptyList()),
        ))
        assertEquals(listOf(0, 0, 0), rows.map { it.lane })
        assertEquals(listOf(false, true, true), rows.map { it.entersFromAbove })
        assertEquals(listOf(listOf(0), listOf(0), emptyList<Int>()), rows.map { it.parentLanes })
    }

    @Test
    fun mergeDrawsSeparateLanesUntilTheSharedAncestor() {
        val merger = "4".repeat(40)
        val layout = layoutProjectGitLanes(listOf(
            ProjectGitGraphRow(merger, listOf(first, second)),
            ProjectGitGraphRow(second, listOf(base)),
            ProjectGitGraphRow(first, listOf(base)),
            ProjectGitGraphRow(base, emptyList()),
        ))
        assertEquals(listOf(0, 1), layout[0].parentLanes)
        assertEquals(listOf(0), layout[1].through)
        assertEquals(listOf(1), layout[2].through)
        assertEquals(listOf(1), layout[2].parentLanes)
        assertEquals(1, layout[3].lane)
        assertTrue(layout[3].entersFromAbove)
        assertEquals(emptyList<Int>(), layout[3].parentLanes)
    }

    @Test
    fun diffCommandAcceptsOnlyCompleteCommitIds() {
        assertTrue(isProjectGitCommitId(first))
        assertTrue(isProjectGitCommitId("a".repeat(64)))
        for (bad in listOf("--all", "HEAD", "1234", first + "^", first + "; false", "x".repeat(40))) {
            assertFalse(isProjectGitCommitId(bad))
            try {
                projectGitCommitDiffCommand(bad)
                fail("accepted invalid commit ID: $bad")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        }
        assertTrue(projectGitCommitDiffCommand(first).contains("--no-ext-diff --no-textconv"))
    }
}
