package com.zhousl.aether.ui

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectDirectoryTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun listsAndReadsOnlyWithinTheChosenProject() {
        val a = temp.newFolder("project-a").canonicalFile
        val b = temp.newFolder("project-b").canonicalFile
        File(a, "src").mkdir()
        File(a, "src/index.html").writeText("<h1>project A</h1>")
        File(b, "private.txt").writeText("project B")
        File(a, ".git").mkdir()
        Files.createSymbolicLink(File(a, "other").toPath(), b.toPath())
        val project = ProjectDirectory(a)
        assertEquals(listOf(ProjectViewerEntry("src", true)), project.entries(""))
        assertEquals("<h1>project A</h1>", project.read("src/index.html"))
        assertTrue(runCatching { project.read("../project-b/private.txt") }.isFailure)
        assertTrue(runCatching { project.read("other/private.txt") }.isFailure)
        assertTrue(runCatching { project.entries(".git") }.isFailure)
    }

    @Test fun largeTextIsCappedAndLargeHtmlIsNotRendered() {
        val root = temp.newFolder("project").canonicalFile
        val content = "A".repeat(120_000)
        File(root, "text.txt").writeText(content)
        File(root, "index.html").writeText(content)
        val project = ProjectDirectory(root)
        assertTrue(project.read("text.txt").startsWith("A".repeat(64 * 1024)))
        assertTrue(project.read("text.txt").endsWith("[Preview limited to 64 KiB.]"))
        assertTrue(runCatching { project.read("index.html") }.isFailure)
    }
}
