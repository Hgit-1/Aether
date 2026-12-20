package com.zhousl.aether.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectWebElementBridgeTest {
    @Test
    fun comparesCommittedNavigationAcrossSafeCanonicalVariantsWithoutIgnoringQuery() {
        assertTrue(projectWebSameDocument(
            "https://EXAMPLE.org:443?view=main#header",
            "https://example.org/?view=main#new",
        ))
        assertFalse(projectWebSameDocument("https://example.org/a", "https://example.org/b"))
        assertFalse(projectWebSameDocument("https://example.org?a=1", "https://example.org?a=2"))
        assertFalse(projectWebSameDocument("file:///a", "file:///a"))
    }

    @Test
    fun checksStrictNetworkOriginsWithoutRetainingPathsOrQuery() {
        assertEquals("https://example.org:443", projectWebElementOrigin("https://EXAMPLE.ORG/a?token=hidden"))
        assertEquals("http://192.168.3.2:42861", projectWebElementOrigin("http://192.168.3.2:42861/"))
        assertNull(projectWebElementOrigin("https://user:pass@example.org/"))
        assertNull(projectWebElementOrigin("file:///private/index.html"))
        assertNull(projectWebElementOrigin("https://example.org\\@example.net"))
    }

    @Test
    fun acceptsOnlyStructuralMetadata() {
        val selection = parseProjectWebExternalElement(
            """["button","html:nth-child(1) > body:nth-child(2) > button:nth-child(3)",0.1,0.2,0.3,0.4]""",
        )
        assertEquals("button", selection?.tag)
        assertEquals(0.4f, selection!!.height)
        assertNull(parseProjectWebExternalElement(
            """["button","html:nth-child(1) > button#secret",0.1,0.2,0.3,0.4]""",
        ))
        assertNull(parseProjectWebExternalElement(
            """["iframe","html:nth-child(1) > iframe:nth-child(3)",0.1,0.2,0.3,0.4]""",
        ))
        assertNull(parseProjectWebExternalElement(
            """["button","html:nth-child(1) > button:nth-child(3)",0.1,0.2,0.3,0.4,"private"]""",
        ))
        assertNull(parseProjectWebExternalElement(
            """["button","html:nth-child(1) > button:nth-child(3)",0.8,0.2,0.3,0.4]""",
        ))
    }

    @Test
    fun olderProviderCanSelectOnlyOnCommittedPageWithSiteScriptsOn() {
        val isolated = ProjectWebElementPickerMode.Isolated
        val compatible = ProjectWebElementPickerMode.Compatible
        val unavailable = ProjectWebElementPickerMode.Unavailable
        assertEquals(compatible, projectWebElementPickerMode(true, false, true))
        assertEquals(unavailable, projectWebElementPickerMode(true, false, false))
        assertEquals(unavailable, projectWebElementPickerMode(false, false, true))
        assertEquals(isolated, projectWebElementPickerMode(true, true, false))
        assertEquals(isolated, projectWebElementPickerMode(true, true, true))
        assertEquals(unavailable, projectWebElementPickerMode(false, true, true))
    }

    @Test
    fun acceptsTypicalNestedSpaTargetButRejectsExcessiveDepth() {
        fun target(pathLength: Int): String {
            val selector = (listOf("html:nth-child(1)", "body:nth-child(2)") +
                List(pathLength - 3) { "div:nth-child(1)" } + "button:nth-child(1)").joinToString(" > ")
            return """["button","$selector",0.1,0.2,0.3,0.4]"""
        }
        assertEquals("button", parseProjectWebExternalElement(target(22))?.tag)
        assertNull(parseProjectWebExternalElement(target(25)))
    }

    @Test
    fun rejectsNonfiniteCoordinatesAndDoesNotReadContent() {
        assertNull(projectWebElementSelectScript(Float.NaN, 0.1f))
        assertNull(projectWebElementSelectScript(1.01f, 0.1f))
        val code = projectWebElementSelectScript(0.25f, 0.5f)!!
        assertTrue("document.elementFromPoint" in code)
        assertTrue(listOf("innerHTML", "textContent", "getAttribute", "location.href", "canvas", "fetch").none { it in code })
    }
}
