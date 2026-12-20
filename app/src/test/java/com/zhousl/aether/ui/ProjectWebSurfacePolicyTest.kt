package com.zhousl.aether.ui

import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectWebSurfacePolicyTest {
    @Test fun boundsEachDimensionAndTotalSurfaceArea() {
        assertTrue(validProjectWebSurfaceSize(1080, 2400))
        assertTrue(validProjectWebSurfaceSize(4096, 2048))
        assertFalse(validProjectWebSurfaceSize(4096, 2049))
        assertFalse(validProjectWebSurfaceSize(0, 1080))
        assertFalse(validProjectWebSurfaceSize(1080, -1))
        assertFalse(validProjectWebSurfaceSize(Int.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test fun acceptsOnlyStartsInsideTheViewport() {
        assertTrue(validProjectWebTouchPoint(0f, 0f, 100, 200, down = true))
        assertFalse(validProjectWebTouchPoint(-1f, 1f, 100, 200, down = true))
        assertFalse(validProjectWebTouchPoint(100f, 0f, 100, 200, down = true))
        assertTrue(validProjectWebTouchPoint(-12f, 201f, 100, 200, down = false))
        assertFalse(validProjectWebTouchPoint(Float.NaN, 1f, 100, 200, down = false))
        assertFalse(validProjectWebTouchPoint(1_000f, 1f, 100, 200, down = false))
    }

    @Test fun reattachmentNeverContinuesAStaleGesture() {
        val gesture = ProjectWebTouchSequence()
        assertFalse(gesture.accept(MotionEvent.ACTION_MOVE, 1L))
        assertTrue(gesture.accept(MotionEvent.ACTION_DOWN, 1L))
        assertTrue(gesture.accept(MotionEvent.ACTION_MOVE, 1L))
        assertEquals(1L, gesture.clear())
        assertFalse(gesture.accept(MotionEvent.ACTION_UP, 1L))
        assertTrue(gesture.accept(MotionEvent.ACTION_DOWN, 3L))
        assertFalse(gesture.accept(MotionEvent.ACTION_MOVE, 1L))
        assertTrue(gesture.accept(MotionEvent.ACTION_UP, 3L))
        assertFalse(gesture.accept(MotionEvent.ACTION_UP, 3L))
    }
}
