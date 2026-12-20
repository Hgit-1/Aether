package com.zhousl.aether.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatViewerSwipeTest {
    @Test fun opensForDeliberatePhysicalLeftSwipe() {
        assertTrue(isViewerOpeningSwipe(-72f, 22f, 48f))
        assertTrue(isViewerOpeningSwipe(-48f, -5f, 48f))
    }

    @Test fun doesNotOpenForRightVerticalOrShortDrags() {
        assertFalse(isViewerOpeningSwipe(72f, 0f, 48f))
        assertFalse(isViewerOpeningSwipe(-74f, 83f, 48f))
        assertFalse(isViewerOpeningSwipe(-31f, 0f, 48f))
    }
    @Test fun workspaceClosesOnlyForDeliberatePhysicalRightSwipe() {
        assertTrue(isWorkspaceReturnSwipe(90f, -25f, 52f))
        assertTrue(isWorkspaceReturnSwipe(52f, 0f, 52f))
        assertFalse(isWorkspaceReturnSwipe(-90f, 2f, 52f))
        assertFalse(isWorkspaceReturnSwipe(70f, 65f, 52f))
        assertFalse(isWorkspaceReturnSwipe(33f, 1f, 52f))
    }
}
