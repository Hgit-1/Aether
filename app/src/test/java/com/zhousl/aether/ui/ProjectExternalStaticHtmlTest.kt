package com.zhousl.aether.ui

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProjectExternalStaticHtmlTest {
    @Test fun singleDocumentRequestNeverForwardsAmbientCredentialsAndLabelOmitsSecrets() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setHeader("Content-Type", "text/html; charset=UTF-8")
                    .setHeader("Set-Cookie", "sid=should-not-be-stored")
                    .setBody("<h1>你好</h1><img src='/never-fetched'>"),
            )
            server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<p>next</p>"))
            val result = runBlocking { loadProjectExternalStaticHtml(server.url("/page?search=private#fragment").toString()) }
            assertEquals("<h1>你好</h1><img src='/never-fetched'>", result.source)
            assertEquals("${server.hostName}/page", result.label)
            assertEquals(1, server.requestCount)
            val first = server.takeRequest(1, TimeUnit.SECONDS)!!
            assertEquals("/page?search=private", first.path)
            assertEquals("GET", first.method)
            assertEquals("identity", first.getHeader("Accept-Encoding"))
            assertNull(first.getHeader("Cookie"))
            assertNull(first.getHeader("Authorization"))
            assertNull(first.getHeader("Referer"))
            runBlocking { loadProjectExternalStaticHtml(server.url("/next").toString()) }
            assertNull(server.takeRequest(1, TimeUnit.SECONDS)!!.getHeader("Cookie"))
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun blocksRedirectAndAuthChallengeWithoutFollowup() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/destination"))
            server.enqueue(MockResponse().setResponseCode(401).setHeader("WWW-Authenticate", "Basic realm=\"test\""))
            assertEquals(ProjectExternalStaticHtmlRejection.Redirect, rejection(server.url("/redirect").toString()))
            assertEquals(ProjectExternalStaticHtmlRejection.LoginRequired, rejection(server.url("/challenge").toString()))
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun contentTypeAndUncompressedByteCapAreMandatory() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "text/plain").setBody("<h1>not declared HTML</h1>"))
            server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setHeader("Content-Encoding", "gzip").setBody("invalid"))
            server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setChunkedBody("x".repeat(256_001), 2048))
            server.enqueue(MockResponse().setHeader("Content-Type", "application/xhtml+xml").setChunkedBody("x".repeat(256_000), 2048))
            assertEquals(ProjectExternalStaticHtmlRejection.NotHtml, rejection(server.url("/plain").toString()))
            assertEquals(ProjectExternalStaticHtmlRejection.Compressed, rejection(server.url("/compressed").toString()))
            assertEquals(ProjectExternalStaticHtmlRejection.TooLarge, rejection(server.url("/large").toString()))
            val accepted = runBlocking { loadProjectExternalStaticHtml(server.url("/at-limit").toString()) }
            assertEquals(256_000, accepted.source.length)
        }
    }

    @Test fun rejectsFileSchemeAndEmbeddedCredentials() {
        assertEquals(ProjectExternalStaticHtmlRejection.InvalidAddress, rejection("file:///storage/local.html"))
        assertEquals(ProjectExternalStaticHtmlRejection.InvalidAddress, rejection("https://secret@example.invalid/"))
    }

    private fun rejection(url: String): ProjectExternalStaticHtmlRejection =
        runCatching { runBlocking { loadProjectExternalStaticHtml(url) } }.exceptionOrNull()
            .let { (it as ProjectExternalStaticHtmlException).reason }
}
