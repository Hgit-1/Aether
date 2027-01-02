package com.zhousl.aether.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownMathBudgetTest {
    @Test fun readableSmallMathStillUsesRichRendering() {
        assertTrue(shouldRenderMarkdownMathInWebView("A short formula: \\(a^2 + b^2 = c^2\\)."))
    }

    @Test fun longWorkedMathSolutionsStillUseRichRendering() {
        assertTrue(shouldRenderMarkdownMathInWebView("\\(x^2\\)\n".repeat(40)))
        assertTrue(shouldRenderMarkdownMathInWebView("\\[\\frac{a}{b}\\]\n".repeat(120)))
    }

    @Test fun onlyExtremeMessagesFallBackBeforeAllocatingWebViews() {
        assertFalse(shouldRenderMarkdownMathInWebView("\\(x^2\\)\n".repeat(257)))
        assertFalse(shouldRenderMarkdownMathInWebView("x".repeat(160_001)))
    }
}
