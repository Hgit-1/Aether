package com.zhousl.aether.ui

import java.io.File
import java.nio.file.Files
import com.zhousl.aether.data.requireAndroidProjectRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkspaceTerminalSessionsTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun sameTabRetainsItsHolderAcrossPresentationsAndDoesNotShareOtherTabs() {
        val registry = WorkspaceTerminalSessions()
        val original = registry.forTab("project-one", 2)
        val elsewhere = registry.forTab("project-one", 3)
        assertSame(original, registry.forTab("project-one", 2))
        assertNotSame(original, elsewhere)
        assertNotSame(original, registry.forTab("project-two", 2))
        registry.closeTab("project-one", 2)
        assertNotSame(original, registry.forTab("project-one", 2))
        assertSame(elsewhere, registry.forTab("project-one", 3))
        registry.closeScope("project-one")
        assertNotSame(elsewhere, registry.forTab("project-one", 3))
    }

    @Test fun hittingCapacityDoesNotEvictAnyOtherConversationsTerminal() {
        val registry = WorkspaceTerminalSessions(maxTabs = 2)
        val first = registry.forTab("chat-A", 2)
        val second = registry.forTab("chat-B", 2)
        assertNotNull(first)
        assertNotNull(second)
        assertNull(registry.forTab("chat-C", 2))
        assertSame(first, registry.forTab("chat-A", 2))
        assertSame(second, registry.forTab("chat-B", 2))
        registry.closeTab("chat-A", 2)
        assertNotNull(registry.forTab("chat-C", 2))
        assertSame(second, registry.forTab("chat-B", 2))
    }

    @Test fun boundProjectCannotUseTheOrdinaryRootOrADifferentFolder() {
        assertEquals("/workspace/A", workspaceTerminalRoot("/workspace/A", null, "/workspace"))
        assertEquals("/workspace/A", workspaceTerminalRoot("/workspace/A", "/workspace/A", "/workspace"))
        assertEquals("/workspace/B", workspaceTerminalRoot(null, "/workspace/B", "/workspace"))
        assertEquals("/workspace", workspaceTerminalRoot(null, null, "/workspace"))
        assertThrows(IllegalArgumentException::class.java) {
            workspaceTerminalRoot("/workspace/A", "/workspace/B", "/workspace")
        }
        assertThrows(IllegalArgumentException::class.java) {
            workspaceTerminalRoot("/workspace", null, "/workspace")
        }
    }

    @Test fun selectedProjectDirectoryIsValidOnlyWhenCanonicalAndPresent() {
        val workspace = files.newFolder("workspace")
        val root = "/workspace/with spaces"
        check(File(workspace, "with spaces").mkdir())
        assertEquals(root, requireAndroidProjectRoot(workspaceTerminalRoot(root, root, "/workspace"), "/workspace", workspace))
        assertThrows(IllegalArgumentException::class.java) {
            requireAndroidProjectRoot("/workspace/missing", "/workspace", workspace)
        }
        val outside = files.newFolder("outside")
        Files.createSymbolicLink(File(workspace, "with-link").toPath(), outside.toPath())
        assertThrows(IllegalArgumentException::class.java) {
            requireAndroidProjectRoot("/workspace/with-link", "/workspace", workspace)
        }
    }
}
