package com.zhousl.aether.ui

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class ProviderQuotaDataTest {
    @Test fun mapsUsedToRemainingAndWeekCanBeExhausted() {
        val meters = parseOpenCodeQuota("""{"usage":{"rolling":{"percent":30,"resetsAt":"2026-12-19T12:00:00Z"},"weekly":{"percent":100},"monthly":{"percent":0}}}""")
        assertEquals(ProviderQuotaMeter(70, Instant.parse("2026-12-19T12:00:00Z")), meters[QuotaWindow.FiveHours])
        assertEquals(0, meters[QuotaWindow.Week]?.remaining)
        assertEquals(100, meters[QuotaWindow.Month]?.remaining)
    }

    @Test fun missingOrInvalidProviderNumbersStayUnknown() {
        assertTrue(parseOpenCodeQuota("""{"usage":{"rolling":{"percent":"0"},"weekly":{"percent":101},"monthly":{"percent":null}}}""").isEmpty())
        assertTrue(parseOpenCodeQuota("{}").isEmpty())
    }

    @Test fun customOrLookalikeEndpointCannotReceiveOfficialQuotaCredential() {
        assertTrue(isOfficialOpenCodeGoBase(""))
        assertTrue(isOfficialOpenCodeGoBase("https://opencode.ai/inference/go"))
        assertFalse(isOfficialOpenCodeGoBase("https://opencode.ai.evil.example/inference/go"))
        assertFalse(isOfficialOpenCodeGoBase("https://opencode.ai@other.example/inference/go"))
        assertFalse(isOfficialOpenCodeGoBase("https://opencode.ai/inference/go/../../other"))
        assertFalse(isOfficialOpenCodeGoBase("http://opencode.ai/inference/go"))
    }
}
