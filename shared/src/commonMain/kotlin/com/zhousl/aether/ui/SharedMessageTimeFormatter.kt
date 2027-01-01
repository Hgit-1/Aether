package com.zhousl.aether.ui

internal expect fun formatSharedMessageTimestamp(epochMillis: Long): String

internal expect fun formatQuotaTimestamp(epochMillis: Long, includeDate: Boolean): String
