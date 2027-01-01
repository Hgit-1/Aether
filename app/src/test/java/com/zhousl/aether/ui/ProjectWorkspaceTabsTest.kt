package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectWorkspaceTabsTest {
    @Test fun filesOpenIndependentlyAndOpeningAnExistingFileSelectsIt() {
        val state = ViewerTabs().open(ViewerTab.Files, replace = true)
            .open(ViewerTab.File, "README.md")
            .open(ViewerTab.File, "docs/index.html")
        assertEquals(3, state.pages.size)
        assertEquals("docs/index.html", state.selected.location)
        val switched = state.open(ViewerTab.File, "README.md")
        assertEquals(state.pages, switched.pages)
        assertEquals("README.md", switched.selected.location)
    }

    @Test fun closingActivePicksNeighborAndLastCloseOpensNewTab() {
        val state = ViewerTabs().open(ViewerTab.Git, replace = true).open(ViewerTab.Web, "https://example.org")
        val remaining = state.close(state.active)
        assertEquals(ViewerTab.Git, remaining.selected.kind)
        val start = remaining.close(remaining.active)
        assertEquals(ViewerTab.Start, start.selected.kind)
        assertNotEquals(state.selected.id, start.selected.id)
    }

    @Test fun pinnedTabsSurviveCloseOthersAndCanMoveOrRename() {
        val state = ViewerTabs().open(ViewerTab.Git, replace = true)
            .open(ViewerTab.Terminal, "终端 1")
            .open(ViewerTab.Web, "https://example.org")
        val pinned = state.togglePinned(state.pages.first().id)
        val closed = pinned.closeOthers(closedActiveId(pinned))
        assertEquals(2, closed.pages.size)
        assertTrue(closed.pages.any { it.kind == ViewerTab.Git && it.pinned })
        val moved = pinned.move(pinned.pages.last().id, -1)
        assertNotEquals(pinned.pages.last().id, moved.pages.last().id)
        val renamed = pinned.rename(pinned.pages[1].id, "  构建终端  ")
        assertEquals("构建终端", renamed.pages[1].location)
        assertEquals(pinned.pages[1].id, renamed.pages[1].id)
    }

    private fun closedActiveId(state: ViewerTabs): Int = state.pages.first { it.kind == ViewerTab.Terminal }.id

    @Test fun webAddressUpdatesOnlyItsTabAndTabCountIsBounded() {
        val state = ViewerTabs().open(ViewerTab.Web, "https://example.org", replace = true)
            .open(ViewerTab.Web, "https://example.com")
        val changed = state.locate(state.pages.first().id, "https://example.net")
        assertEquals("https://example.com", changed.selected.location)
        assertEquals("https://example.net", changed.pages.first().location)
        assertEquals(12, (1..20).fold(changed) { tabs, _ -> tabs.open(ViewerTab.Start) }.pages.size)
    }
}
