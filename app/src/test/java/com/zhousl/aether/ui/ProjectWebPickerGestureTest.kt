package com.zhousl.aether.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectWebPickerGestureTest {
    @Test
    fun shortStationaryTapWithSmallFingerMotionPicksExactlyOnce() {
        val tap = ProjectWebTapTracker(touchSlop = 9f, timeoutMs = 500)
        tap.down(50f, 60f, 100)
        tap.move(53f, 64f)
        assertTrue(tap.up(54f, 66f, 180))
        assertFalse(tap.up(54f, 66f, 190))
    }

    @Test
    fun scrollEvenBackToStartNeverPicks() {
        val tap = ProjectWebTapTracker(touchSlop = 9f, timeoutMs = 500)
        tap.down(40f, 50f, 100)
        tap.move(40f, 70f)
        assertFalse(tap.up(40f, 50f, 200))
    }

    @Test
    fun longPressAndCancelledMultitouchNeverPick() {
        val tap = ProjectWebTapTracker(touchSlop = 9f, timeoutMs = 500)
        tap.down(40f, 50f, 100)
        assertFalse(tap.up(40f, 50f, 601))
        tap.down(40f, 50f, 700)
        tap.cancel()
        assertFalse(tap.up(40f, 50f, 800))
    }
}
