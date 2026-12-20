package com.zhousl.aether.ui

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerQuotaPaceTest {
    private val now = Instant.parse("2026-12-20T00:00:00Z")
    private val halfway = now.plus(Duration.ofMinutes(150))

    @Test fun usesElapsedWindowProgressAndIndependentThresholds() {
        assertEquals(ComposerQuotaPace.Normal, composerQuotaPace(QuotaWindow.FiveHours, ProviderQuotaMeter(36, halfway), now))
        assertEquals(ComposerQuotaPace.Fast, composerQuotaPace(QuotaWindow.FiveHours, ProviderQuotaMeter(35, halfway), now))
        assertEquals(ComposerQuotaPace.TooFast, composerQuotaPace(QuotaWindow.FiveHours, ProviderQuotaMeter(15, halfway), now))
        assertEquals(ComposerQuotaPace.Normal, composerQuotaPace(QuotaWindow.Week, ProviderQuotaMeter(15, halfway), now))
        assertEquals(ComposerQuotaPace.TooFast, composerQuotaPace(QuotaWindow.Month, ProviderQuotaMeter(10, now.plus(Duration.ofDays(30))), now))
    }

    @Test fun uncertaintyAndExhaustionAreNotReportedAsPace() {
        assertEquals(ComposerQuotaPace.Unknown, composerQuotaPace(QuotaWindow.FiveHours, null, now))
        assertEquals(ComposerQuotaPace.Unknown, composerQuotaPace(QuotaWindow.FiveHours, ProviderQuotaMeter(30, null), now))
        assertEquals(ComposerQuotaPace.Unknown, composerQuotaPace(QuotaWindow.FiveHours, ProviderQuotaMeter(0, now), now))
        assertEquals(ComposerQuotaPace.Exhausted, composerQuotaPace(QuotaWindow.FiveHours, ProviderQuotaMeter(0, halfway), now))
        assertEquals(
            ComposerQuotaPace.Exhausted,
            overallComposerQuotaPace(listOf(ComposerQuotaPace.Normal, ComposerQuotaPace.TooFast, ComposerQuotaPace.Exhausted)),
        )
        assertEquals(ComposerQuotaPace.Unknown, overallComposerQuotaPace(listOf(ComposerQuotaPace.Normal, ComposerQuotaPace.Unknown)))
    }
}
