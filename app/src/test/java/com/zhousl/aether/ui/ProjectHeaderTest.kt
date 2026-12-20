package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectHeaderTest {
    @Test
    fun rendersCurrentBranchWithoutInventingOneForDetachedHead() {
        val branch = parseProjectCurrentBranch("ref: refs/heads/feature/android\n")
        assertEquals("feature/android", branch)
        assertEquals("Aether · feature/android", projectWorkspaceHeaderLabel("Aether", branch))
        val detached = parseProjectCurrentBranch("34f67818b34a8a1afcdbf00b0b59d407c9992c43\n")
        assertNull(detached)
        assertEquals("Aether", projectWorkspaceHeaderLabel("Aether", detached))
        listOf("ref: refs/tags/stable", "ref: refs/heads/../../outside", "ref: refs/heads/o\u202Ene", "ref: refs/heads/o\nforged")
            .forEach { assertNull(parseProjectCurrentBranch(it)) }
    }

    @Test
    fun draftRestoresOnlyForTheOriginalChat() {
        val store = ProjectHeaderDrafts()
        val attachment = ChatAttachment("photo", "content://private/photo", "photo.jpg", "image/jpeg", 12, AttachmentKind.Image)
        val draft = AetherUiState(
            currentSessionId = "project-a", draftInput = "unfinished", draftAttachments = listOf(attachment),
            editingSessionId = "project-a", editingMessageId = "message-1",
        )
        assertTrue(store.stash("project-a", draft))
        assertNull(store.claim("project-b"))
        val restore = checkNotNull(store.claim("project-a"))
        assertEquals("unfinished", restore(AetherUiState(currentSessionId = "project-a")).draftInput)
        assertEquals(listOf(attachment), restore(AetherUiState(currentSessionId = "project-a")).draftAttachments)
        assertEquals("message-1", restore(AetherUiState(currentSessionId = "project-a")).editingMessageId)
        assertEquals("", restore(AetherUiState(currentSessionId = "project-b")).draftInput)
        assertNull(store.claim("project-a"))
    }

    @Test
    fun preventsSwitchWhenAnAttachmentIsPendingOrCapacityWouldEvictDraft() {
        val store = ProjectHeaderDrafts(capacity = 1)
        val pending = ChatAttachment("p", "content://private/p", "p.jpg", "image/jpeg", null, AttachmentKind.Image,
            workspaceState = AttachmentWorkspaceState.Pending)
        assertFalse(store.stash("project-a", AetherUiState(currentSessionId = "project-a", draftAttachments = listOf(pending))))
        assertTrue(store.stash("project-a", AetherUiState(currentSessionId = "project-a", draftInput = "A")))
        assertFalse(store.stash("project-b", AetherUiState(currentSessionId = "project-b", draftInput = "B")))
        assertEquals("A", store.claim("project-a")?.invoke(AetherUiState(currentSessionId = "project-a"))?.draftInput)
    }
}
