package com.zhousl.aether.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProjectWorkspaceMutationBackendTest {
    private fun withDirectories(block: (File, File) -> Unit) {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val tmp = Files.createTempDirectory(app.cacheDir.toPath(), "workspace-mutation-test-").toFile()
        try {
            block(File(tmp, "repo").also { assertTrue(it.mkdir()) }.canonicalFile, tmp.canonicalFile)
        } finally { tmp.deleteRecursively() }
    }

    @Test fun editsAtomicTextAndRefusesStaleWrites() = withDirectories { repo, _ ->
        val file = File(repo, "研究.txt").apply { writeText("\uFEFF第一行\r\n") }
        val source = ProjectWorkspaceMutationBackend(repo)
        val original = source.readEditable("研究.txt")
        assertEquals("\uFEFF第一行\r\n", original.contents)
        val changed = "\uFEFF第二行\r\n"
        val result = source.write("研究.txt", original.revision, changed)
        assertArrayEquals(changed.toByteArray(), file.readBytes())
        assertEquals(result, source.readEditable("研究.txt"))
        file.writeText("external")
        assertThrows(WorkspaceRevisionConflict::class.java) { source.write("研究.txt", result.revision, "stale") }
        assertEquals("external", file.readText())
        assertEquals(listOf("研究.txt"), repo.list()?.toList())
    }

    @Test fun renamesNoClobberAndSharesOnlySelectedRegularFile() = withDirectories { repo, tmp ->
        val folder = File(repo, "src").apply { assertTrue(mkdir()) }
        val file = File(folder, "old.bin").apply { writeBytes(byteArrayOf(0, -1, 42)) }
        val existing = File(folder, "existing.bin").apply { writeText("keep") }
        val outside = File(tmp, "outside").apply { writeText("private") }
        val destination = File(tmp, "share.bin")
        val source = ProjectWorkspaceMutationBackend(repo)
        assertThrows(WorkspaceTargetExists::class.java) { source.rename("src/old.bin", existing.name) }
        assertEquals("keep", existing.readText())
        assertEquals("src/新文件.bin", source.rename("src/old.bin", "新文件.bin"))
        assertFalse(file.exists())
        source.exportShare("src/新文件.bin", destination) {}
        assertArrayEquals(byteArrayOf(0, -1, 42), destination.readBytes())
        assertThrows(WorkspaceTextUnavailable::class.java) { source.readEditable("src/新文件.bin") }
        assertThrows(IllegalArgumentException::class.java) { source.rename("src/新文件.bin", "../bad") }
        assertThrows(IllegalArgumentException::class.java) { source.exportShare("../outside", destination) {} }
        Files.createSymbolicLink(File(folder, "linked").toPath(), outside.toPath())
        assertThrows(Exception::class.java) { source.exportShare("src/linked", destination) {} }
        assertThrows(Exception::class.java) { source.rename("src/linked", "bad") }
        assertEquals("private", outside.readText())
        assertArrayEquals(byteArrayOf(0, -1, 42), destination.readBytes())
    }
}
