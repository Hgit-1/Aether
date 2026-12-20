package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceMarkdownImagesTest {
    @Test fun readsLocalReadmeBadgeWithoutLeavingHtmlTags() {
        val markdown = """
            <p align="center">
              <img src="astrbot-plugin/logo.png" width="88" alt="MineAstr">
            </p>

            # MineAstr
        """.trimIndent()
        val transformed = normalizeWorkspaceMarkdownImageHtml(markdown)
        assertEquals("![MineAstr](astrbot-plugin/logo.png){width=88dp}\n\n# MineAstr", transformed)
        val image = parseMarkdownImageSequence(transformed.lineSequence().first())!!.single()
        assertEquals(MarkdownMediaWidth.DpValue(88), image.layout.width)
        assertEquals("astrbot-plugin/logo.png", projectMarkdownRelativeLink("README.md", image.url))
    }

    @Test fun refusesRemoteActiveAndNonImageHtml() {
        val inputs = listOf(
            """<img src="https://example.test/logo.png">""",
            """<img src="//example.test/logo.png">""",
            """<img src="logo.svg">""",
            """<img src="logo.png" onload="alert(1)">""",
            """<p><img src="logo.png"><script></script></p>""",
            """<img src="logo.png?tag=1">""",
        )
        inputs.forEach { assertEquals(it, normalizeWorkspaceMarkdownImageHtml(it)) }
        assertNull(projectMarkdownRelativeLink("README.md", "../outside.png"))
    }

    @Test fun preservesFencedAndIndentedExamplesAndSupportsSpaces() {
        val inline = """<img src="assets/site logo.png" alt="Logo">"""
        val code = "```html\n$inline\n```\n~~~html\n$inline\n~~~\n    $inline"
        assertEquals(code, normalizeWorkspaceMarkdownImageHtml(code))
        val token = normalizeWorkspaceMarkdownImageHtml(inline)
        assertTrue(token.contains("site%20logo.png"))
        assertFalse(token.contains("<img"))
        assertEquals("docs/assets/site logo.png", projectMarkdownRelativeLink("docs/README.md",
            parseMarkdownImageSequence(token)!!.single().url))
    }
}
