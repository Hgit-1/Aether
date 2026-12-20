package com.zhousl.aether.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerCameraCaptureTest {
    @Test
    fun cameraOnlyAcceptsAnAppGeneratedCaptureLeaf() {
        assertTrue(isComposerCameraFilename("camera-237d82ad-8392-4221-82bb-091162ec2f37.jpg"))
        assertFalse(isComposerCameraFilename("../camera-237d82ad-8392-4221-82bb-091162ec2f37.jpg"))
        assertFalse(isComposerCameraFilename("avatar.jpg"))
    }

    @Test
    fun rejectsEmptyWrongTypeOrUnreasonableCaptures() {
        assertTrue(validComposerCaptureMetadata(12_000_000, 8_000, 6_000, "image/jpeg"))
        assertFalse(validComposerCaptureMetadata(0, 200, 300, "image/jpeg"))
        assertFalse(validComposerCaptureMetadata(1000, -1, 300, "image/jpeg"))
        assertFalse(validComposerCaptureMetadata(1000, 30_000, 30_000, "image/jpeg"))
        assertFalse(validComposerCaptureMetadata(55L * 1024 * 1024, 6000, 4000, "image/jpeg"))
        assertFalse(validComposerCaptureMetadata(1000, 200, 300, "text/html"))
    }

    @Test
    fun photoReturnsToTheOriginalDraftAndExactMessageBeingEditedOnly() {
        val capture = ComposerCameraTarget("project-a", null)
        assertTrue(composerCameraTargetMatches(capture, ComposerCameraTarget("project-a", null)))
        assertFalse(composerCameraTargetMatches(capture, ComposerCameraTarget("project-b", null)))
        assertFalse(composerCameraTargetMatches(capture, ComposerCameraTarget("project-a", "message-3")))
        assertFalse(composerCameraTargetMatches(capture, null))
    }
}
