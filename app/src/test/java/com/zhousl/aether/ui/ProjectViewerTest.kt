package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectViewerTest {
    @Test
    fun htmlPreviewOnlyForHtmlFilenameSuffix() {
        assertTrue(projectViewerIsHtml("docs/INDEX.HTML"))
        assertTrue(projectViewerIsHtml("p.htm"))
        assertFalse(projectViewerIsHtml("docs/INDEX.HTML.txt"))
        assertFalse(projectViewerIsHtml("docs/html"))
    }

    @Test
    fun folderAndChildStayRelative() {
        assertEquals("README.md", projectViewerChildPath("", "README.md"))
        assertEquals("src/pages/主页.html", projectViewerChildPath("src/pages", "主页.html"))
        for (name in listOf("", ".", "..", "/tmp", "../file", "a/b", "a\\b", "a\u0000b")) {
            assertNull(name, projectViewerChildPath("src", name))
        }
    }

    @Test
    fun webInputDefaultsToHttpsAndAcceptsHttp() {
        assertEquals("https://example.org/docs", projectViewerWebUrl(" example.org/docs "))
        assertEquals("http://192.0.2.118:5244", projectViewerWebUrl("192.0.2.118:5244"))
        assertEquals("https://192.0.2.118:5244/", projectViewerWebUrl("https://192.0.2.118:5244/"))
        assertEquals("http://localhost:8080/dev", projectViewerWebUrl("http://localhost:8080/dev"))
        assertEquals("https://example.org/%E4%B8%AD", projectViewerWebUrl("https://example.org/中"))
    }

    @Test
    fun webInputRejectsPrivilegedSchemesAndUserInfo() {
        for (url in listOf(
            "", "//example.org", "file:///etc/passwd", "content://com.example/item", "about:blank",
            "intent://example.org", "javascript:alert(1)", "data:text/html,hi", "mailto:user@example.org",
            "https://user:token@example.org", "https://example.org\\@host.test", "https://", "https://example.org:99999",
        )) assertNull(url, projectViewerWebUrl(url))
    }
    @Test
    fun markdownFilesAndRepositoryRelativeLinksAreRecognized() {
        assertTrue(projectViewerIsMarkdown("AUTHORS.md"))
        assertTrue(projectViewerIsMarkdown("docs/README.MARKDOWN"))
        assertFalse(projectViewerIsMarkdown("AUTHORS.md.txt"))
        assertFalse(projectViewerIsMarkdown("src/example.kt"))
        assertEquals("LICENSE", projectMarkdownRelativeLink("AUTHORS.md", "LICENSE"))
        assertEquals("LICENSE", projectMarkdownRelativeLink("docs/README.md", "../LICENSE"))
        assertEquals("docs/a b.md", projectMarkdownRelativeLink("docs/README.md", "a%20b.md#title"))
        assertNull(projectMarkdownRelativeLink("docs/README.md", "../../outside.txt"))
        assertNull(projectMarkdownRelativeLink("AUTHORS.md", ".git/config"))
        assertNull(projectMarkdownRelativeLink("AUTHORS.md", "https://example.org/README.md"))
        assertNull(projectMarkdownRelativeLink("AUTHORS.md", "file:///etc/passwd"))
        assertNull(projectMarkdownRelativeLink("AUTHORS.md", "#top"))
    }
    @Test
    fun browserUsesInlineIsolatedSurfaceWhenSupportedAndSeparateWindowOnFailure() {
        assertEquals(WorkspaceWebPresentation.ExternalOnly, workspaceWebPresentation(27, supportsProfile = false))
        assertEquals(WorkspaceWebPresentation.SeparateWindow, workspaceWebPresentation(28, supportsProfile = false))
        assertEquals(WorkspaceWebPresentation.InlineIsolatedSurface, workspaceWebPresentation(30, supportsProfile = false))
        assertEquals(WorkspaceWebPresentation.InlineIsolatedSurface, workspaceWebPresentation(36, supportsProfile = false))
        assertEquals(WorkspaceWebPresentation.SeparateWindow, workspaceWebPresentation(36, supportsProfile = false, surfaceFailed = true))
        assertEquals(WorkspaceWebPresentation.InlineProfile, workspaceWebPresentation(36, supportsProfile = true))
    }
}
