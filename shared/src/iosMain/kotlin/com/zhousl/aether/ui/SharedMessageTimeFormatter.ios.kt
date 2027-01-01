package com.zhousl.aether.ui

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale

internal actual fun formatQuotaTimestamp(epochMillis: Long, includeDate: Boolean): String =
    formatLocalTimestamp(epochMillis, if (includeDate) "M/d HH:mm" else "HH:mm")

internal actual fun formatSharedMessageTimestamp(epochMillis: Long): String =
    formatLocalTimestamp(epochMillis, "MMMM d, h:mm a")

private fun formatLocalTimestamp(epochMillis: Long, pattern: String): String {
    if (epochMillis <= 0L) return ""
    return runCatching {
        val formatter = NSDateFormatter().apply {
            locale = NSLocale(localeIdentifier = "en_US_POSIX")
            dateFormat = pattern
        }
        formatter.stringFromDate(
            NSDate(timeIntervalSinceReferenceDate = epochMillis / 1_000.0 - 978_307_200.0)
        )
    }.getOrDefault("")
}
