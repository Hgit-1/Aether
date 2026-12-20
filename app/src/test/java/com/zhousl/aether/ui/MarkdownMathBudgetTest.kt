package com.zhousl.aether.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownMathBudgetTest {
    @Test fun readableSmallMathStillUsesRichRendering() {
        assertTrue(shouldRenderMarkdownMathInWebView("A short formula: \\(a^2 + b^2 = c^2\\)."))
    }

    @Test fun denseOrLongMessagesFallBackBeforeAllocatingWebViews() {
        assertFalse(shouldRenderMarkdownMathInWebView("\\(x^2\\)\n".repeat(33)))
        assertFalse(shouldRenderMarkdownMathInWebView("x".repeat(40_001)))
    }
}
