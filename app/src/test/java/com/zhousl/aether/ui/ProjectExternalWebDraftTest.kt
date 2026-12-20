package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectExternalWebDraftTest {
    @Test fun draftContainsOnlyCurrentPageStructuralTargetsAndUserComments() {
        val url = "https://example.org/help?session=secret#internal"
        val notes = listOf(
            ExternalWebNote(url, "h1", "html > body > h1", false, "Can this be shorter?"),
            ExternalWebNote("https://example.org/other", "button", "button", true, "Not this page"),
        )
        val draft = buildExternalWebDraft(url, notes, "Ask", "Change", "Notes")
        assertTrue(draft.startsWith("Notes · https://example.org/help\n"))
        assertTrue(draft.contains("<h1> · html > body > h1"))
        assertTrue(draft.contains("Can this be shorter?"))
        assertFalse(draft.contains("secret"))
        assertFalse(draft.contains("internal"))
        assertFalse(draft.contains("Not this page"))
    }

    @Test fun noDraftFromInvalidUrlAndAtMostEightNotes() {
        assertEquals("", buildExternalWebDraft("file:///tmp/test.html", emptyList(), "Ask", "Change", "Notes"))
        val url = "https://example.org/"
        val notes = (1..12).map { ExternalWebNote(url, "p", "p:nth-of-type($it)", true, "Edit $it") }
        assertEquals(8, buildExternalWebDraft(url, notes, "Ask", "Change", "Notes").lines().count { it.contains("Change ·") })
    }
}
