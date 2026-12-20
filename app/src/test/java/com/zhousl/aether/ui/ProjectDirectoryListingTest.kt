package com.zhousl.aether.ui

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectDirectoryListingTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun ordersTopEntriesWithOneMetadataVisitPerCandidate() {
        val root = temp.newFolder("large")
        val expected = (1..2300).map { index ->
            ProjectViewerEntry("Items-" + index.toString().padStart(4, '0'), index % 5 == 0)
        }
        expected.shuffled(kotlin.random.Random(18)).forEach {
            val file = File(root, it.name)
            assertTrue(if (it.isDirectory) file.mkdir() else file.createNewFile())
        }
        var calls = 0
        val actual = listProjectDirectoryChildren(root, false, inspect = { file ->
            calls++
            inspectProjectDirectoryChild(file)
        })
        assertEquals(2300, calls)
        assertEquals(ProjectDirectoryReturnedEntries, actual.size)
        assertEquals(expected.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }, { it.name }))
            .take(ProjectDirectoryReturnedEntries), actual)
    }

    @Test fun excludesGitLinksAndShowsCurrentListingAfterChanges() {
        val root = temp.newFolder("project")
        val outside = temp.newFolder("outside")
        assertTrue(File(root, ".git").mkdir())
        assertTrue(File(root, "a").mkdir())
        assertTrue(File(root, "B.txt").createNewFile())
        assertTrue(File(root, "b.txt").createNewFile())
        Files.createSymbolicLink(File(root, "linked").toPath(), outside.toPath())
        Files.createSymbolicLink(File(root, "internal").toPath(), File(root, "B.txt").toPath())
        assertEquals(listOf("a", "B.txt", "b.txt"), listProjectDirectoryChildren(root, false).map { it.name })
        assertEquals(listOf("a"), listProjectDirectoryChildren(root, true).map { it.name })
        assertTrue(File(root, "B.txt").delete())
        assertTrue(File(root, "c").mkdir())
        assertEquals(listOf("a", "c", "b.txt"), listProjectDirectoryChildren(root, false).map { it.name })
    }
}
