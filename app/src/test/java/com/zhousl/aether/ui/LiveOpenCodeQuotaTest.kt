package com.zhousl.aether.ui

import com.zhousl.aether.data.LlmProviderConfig
import com.zhousl.aether.data.ProviderAuthMethod
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LiveOpenCodeQuotaTest {
    private val first = LlmProviderConfig(
        id = "a", providerId = "opencode-go", piProviderId = "opencode-go", name = "A",
        modelId = "fixture", apiKey = "test-a", authMethod = ProviderAuthMethod.ApiKey,
        baseUrl = "https://opencode.ai/inference/go/v1",
    )
    private val second = first.copy(id = "b", apiKey = "test-b")
    private val base = Instant.parse("2026-12-20T00:00:00Z")
    private val meters = mapOf(QuotaWindow.Week to ProviderQuotaMeter(65, base.plusSeconds(7_200)))

    @Test fun overlappingVisibleRefreshesUseOneRequestAndUsageRefreshesTheActualAccount() = runBlocking {
        var clock = 1L
        val reads = mutableListOf<String>()
        val writes = mutableListOf<String>()
        val live = LiveOpenCodeQuota(save = { a, _ -> writes.add(a.id) },
            fetch = { key -> reads.add(key); meters }, elapsed = { clock },
            now = { base.plusMillis(clock) }, wait = { clock += it })
        live.setAccounts(listOf(first, second))
        List(3) { async { live.refresh(first, OpenCodeQuotaRefreshTrigger.Visible) } }.awaitAll()
        assertEquals(listOf("test-a"), reads)
        clock += 1
        live.refresh(first, OpenCodeQuotaRefreshTrigger.Used)
        live.refresh(second, OpenCodeQuotaRefreshTrigger.Visible)
        assertEquals(listOf("test-a", "test-a", "test-b"), reads)
        assertEquals(listOf("a", "a", "b"), writes)
        assertEquals(5_001L, clock)
    }

    @Test fun offlineAndRateLimitDoNotOverwriteSavedQuota() = runBlocking {
        var clock = 1L
        var requests = 0
        var writes = 0
        val live = LiveOpenCodeQuota(save = { _, _ -> writes++; true },
            fetch = {
                when (++requests) {
                    1 -> meters
                    2 -> throw IOException("offline")
                    else -> throw QuotaFetchFailure(429)
                }
            }, elapsed = { clock }, now = { base.plusMillis(clock) }, wait = { clock += it })
        live.setAccounts(listOf(first))
        live.refresh(first, OpenCodeQuotaRefreshTrigger.Visible)
        clock += 30_000
        assertEquals(0, live.refresh(first, OpenCodeQuotaRefreshTrigger.Visible).errorCode)
        clock += 30_000
        assertEquals(429, live.refresh(first, OpenCodeQuotaRefreshTrigger.Visible).errorCode)
        clock += 1
        assertEquals(429, live.refresh(first, OpenCodeQuotaRefreshTrigger.Manual).errorCode)
        assertEquals(3, requests)
        assertEquals(1, writes)
    }

    @Test fun changingCredentialDuringOldResponseNeverStoresOrDisplaysOldRead() = runBlocking {
        val new = first.copy(apiKey = "new-test")
        val saved = mutableListOf<String>()
        lateinit var live: LiveOpenCodeQuota
        live = LiveOpenCodeQuota(save = { a, _ -> saved.add(a.apiKey) },
            fetch = { key -> if (key == first.apiKey) live.setAccounts(listOf(new)); meters },
            elapsed = { 1L }, now = { base }, wait = {})
        live.setAccounts(listOf(first))
        live.refresh(first, OpenCodeQuotaRefreshTrigger.Visible)
        assertEquals(emptyList<String>(), saved)
        assertFalse(live.errors.value.containsKey(first.id))
        live.refresh(new, OpenCodeQuotaRefreshTrigger.Manual)
        assertEquals(listOf("new-test"), saved)
    }
}
