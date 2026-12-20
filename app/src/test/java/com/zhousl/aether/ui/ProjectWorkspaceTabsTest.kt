package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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

    @Test fun webAddressUpdatesOnlyItsTabAndTabCountIsBounded() {
        val state = ViewerTabs().open(ViewerTab.Web, "https://example.org", replace = true)
            .open(ViewerTab.Web, "https://example.com")
        val changed = state.locate(state.pages.first().id, "https://example.net")
        assertEquals("https://example.com", changed.selected.location)
        assertEquals("https://example.net", changed.pages.first().location)
        assertEquals(12, (1..20).fold(changed) { tabs, _ -> tabs.open(ViewerTab.Start) }.pages.size)
    }
}
