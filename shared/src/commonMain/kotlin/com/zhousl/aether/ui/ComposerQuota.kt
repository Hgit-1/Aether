package com.zhousl.aether.ui

import com.zhousl.aether.data.CodexWindow

enum class QuotaWindow(val minutes: Int) {
    FiveHours(5 * 60), Week(7 * 24 * 60), Month(30 * 24 * 60),
}

enum class ComposerQuotaPace {
    Normal, Fast, TooFast, Exhausted, Unknown,
}

data class ComposerQuotaSegment(
    val window: QuotaWindow,
    val remaining: Int?,
    val pace: ComposerQuotaPace,
    val resetAt: Long? = null,
    val durationMinutes: Int = window.minutes,
)

fun composerQuotaPace(remaining: Int, millisUntilReset: Long, durationMinutes: Int): ComposerQuotaPace {
    if (millisUntilReset <= 0 || durationMinutes <= 0) return ComposerQuotaPace.Unknown
    if (remaining == 0) return ComposerQuotaPace.Exhausted
    // Compare remaining time with remaining quota, in percentage points.
    val duration = durationMinutes * 60_000L
    val timeLeft = millisUntilReset.coerceAtMost(duration) * 100
    return when {
        timeLeft >= (remaining + 35) * duration -> ComposerQuotaPace.TooFast
        timeLeft >= (remaining + 15) * duration -> ComposerQuotaPace.Fast
        else -> ComposerQuotaPace.Normal
    }
}

fun overallComposerQuotaPace(paces: Collection<ComposerQuotaPace>): ComposerQuotaPace = when {
    ComposerQuotaPace.Exhausted in paces -> ComposerQuotaPace.Exhausted
    ComposerQuotaPace.TooFast in paces -> ComposerQuotaPace.TooFast
    ComposerQuotaPace.Fast in paces -> ComposerQuotaPace.Fast
    paces.isEmpty() || ComposerQuotaPace.Unknown in paces -> ComposerQuotaPace.Unknown
    else -> ComposerQuotaPace.Normal
}

internal fun CodexWindow.paceAt(now: Long) = composerQuotaPace(remaining, resetAt - now, minutes)

internal fun codexQuotaSegments(windows: List<CodexWindow>, now: Long): List<ComposerQuotaSegment> {
    // Match by duration before assigning custom windows so a lone weekly limit stays on the lower arc.
    val available = windows.filter { it.resetAt > now }.sortedBy { it.minutes }.toMutableList()
    val slots = QuotaWindow.entries.associateWith { slot ->
        available.firstOrNull { it.minutes == slot.minutes }?.also { available.remove(it) }
    }
    return QuotaWindow.entries.mapNotNull { slot ->
        if (slot == QuotaWindow.Month && slots[slot] == null) return@mapNotNull null
        val meter = slots[slot] ?: available.removeFirstOrNull()
        ComposerQuotaSegment(
            slot, meter?.remaining, meter?.paceAt(now) ?: ComposerQuotaPace.Unknown,
            resetAt = meter?.resetAt, durationMinutes = meter?.minutes ?: slot.minutes,
        )
    }
}
