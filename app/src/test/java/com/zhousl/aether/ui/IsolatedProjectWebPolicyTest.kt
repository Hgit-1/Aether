package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IsolatedProjectWebPolicyTest {
    @Test fun sharedAddressKeepsPathButNotQueryFragmentOrCredentials() {
        assertEquals("http://192.0.2.118:5244/download", shareableProjectWebActivityUrl("http://192.0.2.118:5244/download?key=secret#private"))
        assertNull(shareableProjectWebActivityUrl("https://user:secret@example.org/file"))
        assertNull(shareableProjectWebActivityUrl("file:///tmp/example.html"))
    }

    @Test fun returnedDraftRetainsUserCommentWhileRemovingUrlSecretsAndControls() {
        val result = scrubProjectWebDraft("Question\u0000 about https://example.org/doc?credential=private#link\nShorten the heading?").orEmpty()
        assertTrue(result.contains("Question about https://example.org/doc"))
        assertTrue(result.contains("Shorten the heading?"))
        assertFalse(result.contains("credential"))
        assertFalse(result.contains("#link"))
        assertFalse(result.contains('\u0000'))
        assertTrue(scrubProjectWebDraft("x".repeat(12_000)).orEmpty().length <= 10_000)
    }
}
