package com.zhousl.aether.ui

import com.zhousl.aether.data.LlmProviderConfig
import com.zhousl.aether.data.ProviderAuthMethod
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class StartupQuotaRefreshTest {
    private val account = LlmProviderConfig(
        id = "go", providerId = "opencode-go", name = "OpenCode test", modelId = "test-model",
        apiKey = "fake-test-key", piProviderId = "opencode-go",
        authMethod = ProviderAuthMethod.ApiKey, baseUrl = "https://opencode.ai/inference/go/v1",
    )
    private val now = Instant.parse("2026-12-20T00:00:00Z")
    private val meters = mapOf(QuotaWindow.FiveHours to ProviderQuotaMeter(83, now.plusSeconds(1800)))

    @Test fun onlyOfficialEnabledAccountsRefreshOnceAndSaveTheirOwnResults() = runBlocking {
        val saved = mutableListOf<Pair<String, OpenCodeQuotaSnapshot>>()
        val requests = mutableListOf<String>()
        val refresh = StartupQuotaRefresh(
            save = { config, snapshot -> saved.add(config.id to snapshot) },
            fetch = { key -> requests.add(key); meters },
            now = { now },
        )
        refresh.setAccounts(listOf(account, account.copy(id = "disabled", isEnabled = false),
            account.copy(id = "unknown", piProviderId = "other"),
            account.copy(id = "proxy", baseUrl = "https://example.test"),
            account.copy(id = "second", apiKey = "fake-second")))
        List(3) { async { refresh.refresh() } }.awaitAll()
        assertEquals(listOf("fake-test-key", "fake-second"), requests)
        val snapshot = OpenCodeQuotaSnapshot(meters, now)
        assertEquals(listOf("go" to snapshot, "second" to snapshot), saved)
    }

    @Test fun offlineErrorPreservesCacheAndDoesNotRetryAutomatically() = runBlocking {
        var attempts = 0
        val refresh = StartupQuotaRefresh(
            save = { _, _ -> error("Failed fetch must not replace the cached value") },
            fetch = { attempts++; throw IOException("offline") },
        )
        refresh.setAccounts(listOf(account))
        refresh.refresh()
        refresh.refresh()
        assertEquals(1, attempts)
    }

    @Test fun responseFromRemovedAccountIsNeverWritten() = runBlocking {
        var writes = 0
        lateinit var refresh: StartupQuotaRefresh
        refresh = StartupQuotaRefresh(
            save = { _, _ -> writes++; true },
            fetch = { refresh.setAccounts(emptyList()); meters },
        )
        refresh.setAccounts(listOf(account))
        refresh.refresh()
        assertEquals(0, writes)
    }
}
