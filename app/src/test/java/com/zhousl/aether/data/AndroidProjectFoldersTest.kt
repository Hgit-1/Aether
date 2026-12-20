package com.zhousl.aether.data

import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AndroidProjectFoldersTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun createsFirstFolderAndAllowsChineseAndSpaces() {
        val base = File(temp.newFolder().canonicalFile, "uninitialized/workspace")
        assertEquals("/workspace/第一个 项目", createAetherProjectFolder(base, "/workspace", "", "  第一个 项目  "))
        assertTrue(File(base, "第一个 项目").isDirectory)
        assertEquals("/workspace/第一个 项目/docs", createAetherProjectFolder(base, "/workspace", "第一个 项目", "docs"))
        assertTrue(File(base, "第一个 项目/docs").isDirectory)
    }

    @Test fun duplicateDoesNotOverwriteExistingProjectOrFile() {
        val base = temp.newFolder().canonicalFile
        val folder = File(base, "demo").apply { mkdir() }
        val marker = File(folder, "marker.txt").apply { writeText("keep") }
        assertTrue(runCatching { createAetherProjectFolder(base, "/workspace", "", "demo") }.exceptionOrNull() is FileAlreadyExistsException)
        assertEquals("keep", marker.readText())
        File(base, "file").writeText("also keep")
        assertTrue(runCatching { createAetherProjectFolder(base, "/workspace", "", "file") }.exceptionOrNull() is FileAlreadyExistsException)
        assertEquals("also keep", File(base, "file").readText())
    }

    @Test fun rejectsPathComponentsAndSymlinkedParent() {
        val base = temp.newFolder().canonicalFile
        val outside = temp.newFolder().canonicalFile
        Files.createSymbolicLink(File(base, "alias").toPath(), outside.toPath())
        listOf("", ".", "..", "../escape", "/absolute", "multi/path", "bad\\name", ".git", "a\u0000b").forEach { bad ->
            assertTrue("expected failure for $bad", runCatching { createAetherProjectFolder(base, "/workspace", "", bad) }.isFailure)
        }
        assertTrue(runCatching { createAetherProjectFolder(base, "/workspace", "alias", "escape") }.isFailure)
        assertTrue(runCatching { createAetherProjectFolder(base, "/workspace", "../" + outside.name, "escape") }.isFailure)
        assertEquals(emptyList<String>(), outside.list().orEmpty().toList())
    }
}
