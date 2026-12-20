package com.zhousl.aether.data

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AndroidProjectChatBindingsTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun requiresDistinctExistingCanonicalWorkspaceSubdirectories() {
        val root = temporaryFolder.newFolder("workspace")
        check(File(root, "MineAstr").mkdir())
        check(File(root, "Aether local").mkdir())
        assertEquals("/workspace/MineAstr", requireAndroidProjectRoot("/workspace/MineAstr", "/workspace", root))
        assertEquals("/workspace/Aether local", requireAndroidProjectRoot("/workspace/Aether local", "/workspace", root))
        for (unsafe in listOf("/workspace", "/workspace/../outside", "/workspace//MineAstr", "/workspace/absent", "/workspace/MineAstr/../Aether local")) {
            assertThrows(IllegalArgumentException::class.java) { requireAndroidProjectRoot(unsafe, "/workspace", root) }
        }
    }

    @Test fun rejectsWorkspaceSymlinksAndFolderReplacement() {
        val root = temporaryFolder.newFolder("workspace")
        val outside = temporaryFolder.newFolder("outside")
        val first = File(root, "first").apply { check(mkdir()) }
        Files.createSymbolicLink(File(root, "alias").toPath(), first.toPath())
        assertThrows(IllegalArgumentException::class.java) { requireAndroidProjectRoot("/workspace/alias", "/workspace", root) }
        check(first.delete())
        Files.createSymbolicLink(first.toPath(), outside.toPath())
        assertThrows(IllegalArgumentException::class.java) { requireAndroidProjectRoot("/workspace/first", "/workspace", root) }
    }

    @Test fun projectRuntimeDoesNotFollowGlobalOrConflictingStoredRuntime() {
        assertFalse(isAndroidProjectChat("ordinary-session"))
        assertTrue(isAndroidProjectChat("android-project-test"))
        assertNull(projectTurnRuntime(null, LocalRuntimeId.Termux.storageValue))
        assertEquals(LocalRuntimeId.Alpine, projectTurnRuntime("/workspace/a", null))
        assertEquals(LocalRuntimeId.Alpine, projectTurnRuntime("/workspace/b", LocalRuntimeId.Alpine.storageValue))
        assertThrows(IllegalStateException::class.java) {
            projectTurnRuntime("/workspace/a", LocalRuntimeId.Termux.storageValue)
        }
    }
}
