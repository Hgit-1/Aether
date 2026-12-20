package com.zhousl.aether.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val FastWorkspaceTransferChunkBytes = 48 * 1024
internal const val LegacyWorkspaceTransferChunkBytes = 6 * 1024

/** The command succeeded but its returned data was incomplete or truncated. */
internal class IncompleteWorkspaceChunk : IllegalStateException("Termux returned an incomplete file chunk.")

internal suspend fun readWorkspaceChunks(
    byteLimit: Int,
    read: suspend (offset: Long, maxBytes: Int) -> WorkspaceFilePayload,
    consume: (ByteArray) -> Unit,
): Long {
    require(byteLimit > 0)
    var upperChunkSize = FastWorkspaceTransferChunkBytes
    var offset = 0L
    var total: Long? = null
    while (total == null || offset < total) {
        currentCoroutineContext().ensureActive()
        val remaining = byteLimit - offset
        check(remaining > 0) { "File exceeds the requested limit." }
        val requested = minOf(remaining, upperChunkSize.toLong()).toInt()
        val part = try {
            read(offset,requested)
        } catch (e: IncompleteWorkspaceChunk) {
            if (requested <= LegacyWorkspaceTransferChunkBytes) throw e
            // Older Android/Termux builds may truncate big Intent results.
            // Repeat only this read at the same offset and retain legacy mode for this transfer.
            upperChunkSize = LegacyWorkspaceTransferChunkBytes
            continue
        }
        val size = part.sizeBytes
        check(size in offset..byteLimit.toLong() && (total == null || size == total)) {
            "The file size changed during reading or exceeded the limit."
        }
        check(part.bytes.size.toLong() == minOf(requested.toLong(), size - offset)) {
            "The file changed or did not return the requested amount of data."
        }
        total = size
        if (part.bytes.isNotEmpty()) consume(part.bytes)
        offset += part.bytes.size
    }
    return checkNotNull(total)
}
