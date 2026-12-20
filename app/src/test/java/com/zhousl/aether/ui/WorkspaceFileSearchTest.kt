package com.zhousl.aether.ui

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceFileSearchTest {
    private fun source(entries: suspend (String) -> List<ProjectViewerEntry>) = object : ProjectViewerSource {
        override suspend fun list(relativeDirectory: String) = entries(relativeDirectory)
        override suspend fun read(relativePath: String) = error("Search cannot read file contents")
        override suspend fun diff() = error("Search cannot invoke Git")
    }

    @Test
    fun cleanSearchTraversesProjectFoldersAndSkipsExcludedFolders() = runBlocking {
        val visited = mutableListOf<String>()
        val result = searchWorkspaceFileNames(source { folder ->
            visited += folder
            when (folder) {
                "" -> listOf(ProjectViewerEntry("src", true), ProjectViewerEntry("build", true))
                "src" -> listOf(ProjectViewerEntry("Guide.md", false))
                else -> error("Unexpected recursion")
            }
        }, "guide")
        assertEquals(listOf("src/Guide.md"), result.files)
        assertEquals(listOf("", "src"), visited)
        assertEquals(2, result.searchedFolders)
        assertFalse(result.limited)
    }

    @Test
    fun directoryAndResultCapsAndReadFailuresAreNotReportedAsAnExhaustiveSearch() = runBlocking {
        val result = searchWorkspaceFileNames(source { folder ->
            if (folder == "0") throw java.io.IOException("private error details")
            if (folder.isEmpty()) List(14) { ProjectViewerEntry(it.toString(), true) } +
                List(12) { ProjectViewerEntry("guide-$it", false) }
            else emptyList()
        }, "guide")
        assertTrue(result.limited)
        assertEquals(8, result.files.size)
        assertEquals(9, result.searchedFolders)
        assertEquals(1, result.unreadableFolders)
        assertFalse(result.timedOut)
    }

    @Test
    fun timeLimitKeepsFastMatchesAndReportsTheUnscannedRemainder() = runBlocking {
        val result = searchWorkspaceFileNames(source { folder ->
            if (folder.isEmpty()) listOf(ProjectViewerEntry("guide.md", false), ProjectViewerEntry("slow", true))
            else { delay(10_000); emptyList() }
        }, "guide", timeLimitMillis = 100)
        assertTrue(result.timedOut)
        assertEquals(listOf("guide.md"), result.files)
        assertEquals(1, result.searchedFolders)
    }
}
