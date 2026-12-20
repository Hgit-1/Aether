package com.zhousl.aether.ui

import org.junit.Assert.*
import org.junit.Test

class ProjectWorkspaceMediaPolicyTest {
    @Test fun supportedExtensionsAreExplicit() {
        assertEquals(ProjectWorkspaceMediaKind.JPEG, projectWorkspaceMediaKind("assets/截图.JPEG"))
        assertEquals(ProjectWorkspaceMediaKind.MP4, projectWorkspaceMediaKind("record.M4V"))
        assertNull(projectWorkspaceMediaKind("vector.svg"))
        assertNull(projectWorkspaceMediaKind("clip.webm.backup"))
        assertNull(projectWorkspaceMediaKind("img.jpg/README"))
        assertTrue(ProjectWorkspaceMediaKind.WEBM.isVideo)
        assertFalse(ProjectWorkspaceMediaKind.GIF.isVideo)
    }

    @Test fun headersRejectDisguisedAndTruncatedFiles() {
        ProjectWorkspaceMediaKind.entries.forEach { assertFalse(it.matchesHeader("<html>".encodeToByteArray())) }
        assertTrue(ProjectWorkspaceMediaKind.JPEG.matchesHeader(byteArrayOf(-1, -40, -1)))
        assertTrue(ProjectWorkspaceMediaKind.MP4.matchesHeader(byteArrayOf(0, 0, 0, 24) + "ftyp".encodeToByteArray()))
        assertTrue(ProjectWorkspaceMediaKind.GIF.matchesHeader("GIF89a".encodeToByteArray()))
        assertTrue(ProjectWorkspaceMediaKind.WEBP.matchesHeader("RIFF0000WEBP".encodeToByteArray()))
        val ebml = byteArrayOf(26, 69, -33, -93)
        assertFalse(ProjectWorkspaceMediaKind.WEBM.matchesHeader(ebml))
        assertTrue(ProjectWorkspaceMediaKind.WEBM.matchesHeader(ebml + byteArrayOf(66, -126, -124) + "webm".encodeToByteArray()))
        assertFalse(ProjectWorkspaceMediaKind.PNG.matchesHeader(byteArrayOf(-119, 80, 78, 71)))
    }
}
