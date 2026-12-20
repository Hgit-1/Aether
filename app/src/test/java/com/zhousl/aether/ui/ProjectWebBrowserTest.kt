package com.zhousl.aether.ui

import com.zhousl.aether.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProjectWebBrowserTest {
    @Test
    fun httpStatusDistinguishesAuthenticationAndServerFailure() {
        assertEquals(R.string.workspace_web_sign_in, projectWebHttpFailureReason(401))
        assertEquals(R.string.workspace_web_access_denied, projectWebHttpFailureReason(403))
        assertEquals(R.string.workspace_web_not_found, projectWebHttpFailureReason(404))
        assertEquals(R.string.workspace_web_rate_limit, projectWebHttpFailureReason(429))
        assertEquals(R.string.workspace_web_server_error, projectWebHttpFailureReason(503))
        assertEquals(R.string.project_web_http_failed, projectWebHttpFailureReason(418))
    }

    @Test
    fun addressBarSupportsSafeLocalAndRemoteUrls() {
        assertEquals("https://example.org/guide", projectWebBrowserUrl(" example.org/guide "))
        assertEquals("http://localhost:42861/", projectWebBrowserUrl("localhost:42861/"))
        assertEquals("http://192.168.3.114:5000/", projectWebBrowserUrl("192.168.3.114:5000/"))
        assertEquals("http://nas:5000/files", projectWebBrowserUrl("nas:5000/files"))
        assertEquals("http://nas.local:5000/", projectWebBrowserUrl("nas.local:5000/"))
        assertEquals("http://router.home.arpa", projectWebBrowserUrl("router.home.arpa"))
        assertEquals("http://172.31.255.255/", projectWebBrowserUrl("172.31.255.255/"))
        assertEquals("https://172.32.0.1/", projectWebBrowserUrl("172.32.0.1/"))
        assertEquals("https://1.1.1.1/", projectWebBrowserUrl("1.1.1.1/"))
        assertEquals("https://example.org:8443/", projectWebBrowserUrl("example.org:8443/"))
        assertEquals("http://[fd00::1]:5000/", projectWebBrowserUrl("[fd00::1]:5000/"))
        assertEquals("https://192.168.3.114:5000/", projectWebBrowserUrl("https://192.168.3.114:5000/"))
        assertEquals("http://example.org/", projectWebBrowserUrl("http://example.org/"))
        assertEquals("http://192.168.0.5:42861/guide", projectWebBrowserUrl("http://192.168.0.5:42861/guide"))
        assertEquals("http://[::1]:42861/", projectWebBrowserUrl("http://[::1]:42861/"))
    }

    @Test
    fun httpAlternativeIsNeverProvidedForPublicOrAlreadyHttpAddresses() {
        assertEquals("http://nas.local:5000/view", projectWebHttpAlternative("https://nas.local:5000/view"))
        assertNull(projectWebHttpAlternative("https://example.org/"))
        assertNull(projectWebHttpAlternative("http://192.168.0.5/"))
        assertNull(projectWebHttpAlternative("https://user:token@nas.local/"))
    }

    @Test
    fun browserCheckerDoesNotResolveRelativeUrlsOrUnsupportedSchemes() {
        assertNull(verifiedProjectWebUrl("example.org"))
        assertNull(verifiedProjectWebUrl("//example.org"))
        assertNull(verifiedProjectWebUrl("about:blank"))
        for (invalid in listOf("javascript:alert(1)", "javascript:123", "data:123", "file:///sdcard/test", "content://test", "intent://test",
            "https://user:pass@example.org", "https://example.org:0/", "https://example.org:99999/",
            "https://example.org\\@example.net", "https://example.org/" + "a".repeat(2_050))) {
            assertNull(invalid, projectWebBrowserUrl(invalid))
            assertNull(invalid, verifiedProjectWebUrl(invalid))
        }
    }
}
