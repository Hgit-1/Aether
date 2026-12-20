package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceFileActionsTest {
    @Test
    fun renameAcceptsOnePortableLeafWithoutPathOrOversizedName() {
        listOf("说明.md", "has spaces.md", ".env", "á".repeat(127)).forEach {
            assertTrue(it, validWorkspaceLeafName(it))
        }
        listOf("", "  ", "..", ".", "../out", "C:\\tmp", "nested/path", "control\u0000", ".GiT", "á".repeat(128))
            .forEach { assertFalse(it, validWorkspaceLeafName(it)) }
    }

    @Test
    fun successfulRenameKeepsTheFocusedTabAndDropsStaleDestinationTabs() {
        val files = ViewerTabs().open(ViewerTab.File, "docs/README.md")
        val originalId = files.active
        val others = files.open(ViewerTab.Terminal).open(ViewerTab.File, "docs/Guide.md")
        val renamed = others.renameFile("docs/README.md", "docs/Guide.md")

        assertEquals(originalId, renamed.active)
        assertEquals("docs/Guide.md", renamed.selected.location)
        assertEquals(1, renamed.pages.count { it.kind == ViewerTab.File })
        assertEquals(1, renamed.pages.count { it.kind == ViewerTab.Terminal })
        assertEquals(renamed, renamed.renameFile("missing.md", "new.md"))
    }
}
