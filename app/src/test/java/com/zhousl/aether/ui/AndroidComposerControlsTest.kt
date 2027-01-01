package com.zhousl.aether.ui

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidComposerControlsTest {
    private val position = ComposerPopupAboveAnchor(gapPx = 8)

    @Test fun modelPopupIsAboveComposerAndAnchoredToItsStart() {
        val y = 700 - 8 - 300
        val anchor = IntRect(62, 700, 202, 742)
        assertEquals(
            IntOffset(62, y),
            position.calculatePosition(anchor, IntSize(390, 800), LayoutDirection.Ltr, IntSize(242, 300)),
        )
    }

    @Test fun quotaPopupTracksTheEndOfItsButtonAboveTheComposer() {
        val quota = ComposerPopupAboveAnchor(gapPx = 6, alignEnd = true)
        val screen = IntSize(360, 800)
        val popup = IntSize(216, 160)
        assertEquals(
            IntOffset(83, 534),
            quota.calculatePosition(IntRect(256, 700, 299, 744), screen, LayoutDirection.Ltr, popup),
        )
        assertEquals(
            IntOffset(61, 534),
            quota.calculatePosition(IntRect(61, 700, 104, 744), screen, LayoutDirection.Rtl, popup),
        )
        assertEquals(
            IntOffset(0, 0),
            quota.calculatePosition(IntRect(80, 130, 123, 174), screen, LayoutDirection.Ltr, popup),
        )
    }

    @Test fun popupStaysInSmallVisibleWindowAndRespectsRtl() {
        val anchor = IntRect(115, 240, 295, 282)
        assertEquals(
            IntOffset(78, 0),
            position.calculatePosition(anchor, IntSize(320, 350), LayoutDirection.Ltr, IntSize(242, 300)),
        )
        assertEquals(
            IntOffset(53, 0),
            position.calculatePosition(anchor, IntSize(320, 350), LayoutDirection.Rtl, IntSize(242, 300)),
        )
    }
}
