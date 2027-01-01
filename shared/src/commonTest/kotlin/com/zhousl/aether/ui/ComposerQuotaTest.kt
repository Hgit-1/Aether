package com.zhousl.aether.ui

import com.zhousl.aether.data.CodexWindow
import kotlin.test.Test
import kotlin.test.assertEquals

class ComposerQuotaTest {
    private val now = 1_000_000L
    private val short = CodexWindow(300, 35, now + 150 * 60_000L)
    private val week = CodexWindow(10080, 15, now + 5040 * 60_000L)

    @Test fun arcsUseWindowDurationAndCenterShowsWorstPace() {
        val segments = codexQuotaSegments(listOf(week, short), now)
        assertEquals(listOf(QuotaWindow.FiveHours, QuotaWindow.Week), segments.map { it.window })
        assertEquals(listOf(35, 15), segments.map { it.remaining })
        assertEquals(ComposerQuotaPace.Fast, segments.first().pace)
        assertEquals(ComposerQuotaPace.TooFast, overallComposerQuotaPace(segments.map { it.pace }))
        assertEquals(ComposerQuotaPace.Normal, week.copy(resetAt = short.resetAt).paceAt(now))
    }

    @Test fun expiredShortWindowDoesNotMoveWeeklyLimitToTop() {
        val segments = codexQuotaSegments(listOf(short, week.copy(remaining = 0)), short.resetAt)
        assertEquals(ComposerQuotaSegment(QuotaWindow.FiveHours, null, ComposerQuotaPace.Unknown), segments.first())
        assertEquals(ComposerQuotaSegment(QuotaWindow.Week, 0, ComposerQuotaPace.Exhausted, week.resetAt), segments.last())
        assertEquals(ComposerQuotaPace.Exhausted, overallComposerQuotaPace(segments.map { it.pace }))
    }

    @Test fun unknownAndCustomWindowsDoNotInventMonthlyQuota() {
        val missing = codexQuotaSegments(emptyList(), now)
        assertEquals(listOf(ComposerQuotaPace.Unknown, ComposerQuotaPace.Unknown), missing.map { it.pace })
        val custom = CodexWindow(60, 45, now + 30 * 60_000L)
        val segments = codexQuotaSegments(listOf(custom, week), now)
        assertEquals(2, segments.size)
        assertEquals(
            ComposerQuotaSegment(QuotaWindow.FiveHours, 45, ComposerQuotaPace.Normal, custom.resetAt, 60),
            segments.first(),
        )
        val month = CodexWindow(43200, 90, now + 43200 * 60_000L)
        assertEquals(QuotaWindow.Month, codexQuotaSegments(listOf(week, month), now).last().window)
    }
}
