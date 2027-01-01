package com.zhousl.aether.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CodexQuotaTest {
    @Test fun windowsFollowDurationAndExpireIndependently() {
        val body = """{"rate_limit":{
            "primary_window":{"limit_window_seconds":604800,"used_percent":100,"reset_at":1500},
            "secondary_window":{"limit_window_seconds":18000,"used_percent":18,"reset_at":1000}}}"""
        assertEquals(listOf(82, 0), parseCodexWindows(body, 500_000).map { it.remaining })
        assertEquals(10080, parseCodexWindows(body, 1_000_000).single().minutes)
        assertTrue(parseCodexWindows(body, 1_500_000).isEmpty())
        assertTrue(parseCodexWindows(body.replace(":100,", ":101,"), 1_000_000).isEmpty())
        assertTrue(parseCodexWindows("{}", 0).isEmpty())
    }

    @Test fun cachedSnapshotFollowsCredentialAndExpiry() {
        clearCodexQuotaCache()
        val config = LlmProviderConfig(
            providerId = "codex", piProviderId = "openai-codex", name = "test",
            apiKey = "", baseUrl = "https://chatgpt.com/backend-api", modelId = "test",
            authMethod = ProviderAuthMethod.OAuth, oauthCredentialJson = """{"access":"a","accountId":"b"}""",
        )
        val windows = parseCodexWindows(
            """{"rate_limit":{"primary_window":{"limit_window_seconds":18000,"used_percent":20,"reset_at":1000}}}""",
            500_000,
        )
        cacheCodexWindows(config, windows, 500_000)
        assertEquals(windows, cachedCodexWindows(config, 600_000)?.first)
        assertNull(cachedCodexWindows(config, 800_001))
        assertNull(cachedCodexWindows(config.copy(oauthCredentialJson = """{"access":"c"}"""), 600_000))
        clearCodexQuotaCache()
    }

    @Test fun onlyEnabledOfficialOAuthAccountsQualify() {
        val config = LlmProviderConfig(providerId = "codex", piProviderId = "openai-codex", name = "test",
            apiKey = "", baseUrl = "https://chatgpt.com/backend-api", modelId = "test", authMethod = ProviderAuthMethod.OAuth)
        assertTrue(config.supportsCodexUsage())
        assertFalse(config.copy(baseUrl = "https://example.com/backend-api").supportsCodexUsage())
        assertFalse(config.copy(authMethod = ProviderAuthMethod.ApiKey).supportsCodexUsage())
        assertFalse(config.copy(isEnabled = false).supportsCodexUsage())
    }
}
