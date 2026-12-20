package com.zhousl.aether.ui

/** User-message targets are sorted by list position, but not every visible row is a target. */
internal class ConversationViewportIndex(targetIndices: List<Int>) {
    private val orderedByListIndex = targetIndices.toIntArray()
    private val indexByListIndex = HashMap<Int, Int>(targetIndices.size).apply {
        targetIndices.forEachIndexed { index, listIndex -> put(listIndex, index) }
    }

    fun <T> currentIndex(
        visibleItems: List<T>,
        probeOffset: Float,
        listIndex: (T) -> Int,
        offset: (T) -> Int,
    ): Int {
        if (orderedByListIndex.isEmpty()) return 0
        val firstVisibleIndex = visibleItems.firstOrNull()?.let(listIndex) ?: 0
        val location = orderedByListIndex.binarySearch(firstVisibleIndex)
        var result = if (location >= 0) location - 1 else -location - 2
        for (item in visibleItems) {
            if (offset(item) <= probeOffset) {
                val candidate = indexByListIndex[listIndex(item)] ?: continue
                if (candidate > result) result = candidate
            }
        }
        return result.coerceAtLeast(0)
    }
}

internal data class DisplayToolIndex<T>(
    val firstPhoneBlock: Int = -1,
    val firstBrowserBlock: Int = -1,
    val lastPhoneTool: T? = null,
    val lastBrowserTool: T? = null,
)

internal inline fun <B, T> indexDisplayTools(
    blocks: List<B>,
    phoneEnabled: Boolean,
    browserEnabled: Boolean,
    invocations: (B) -> List<T>,
    isPhone: (T) -> Boolean,
    isBrowser: (T) -> Boolean,
): DisplayToolIndex<T> {
    if (!phoneEnabled && !browserEnabled) return DisplayToolIndex()
    var firstPhoneBlock = -1
    var firstBrowserBlock = -1
    var lastPhoneTool: T? = null
    var lastBrowserTool: T? = null
    blocks.forEachIndexed { index, block ->
        invocations(block).forEach { tool ->
            if (phoneEnabled && isPhone(tool)) {
                if (firstPhoneBlock < 0) firstPhoneBlock = index
                lastPhoneTool = tool
            }
            if (browserEnabled && isBrowser(tool)) {
                if (firstBrowserBlock < 0) firstBrowserBlock = index
                lastBrowserTool = tool
            }
        }
    }
    return DisplayToolIndex(firstPhoneBlock, firstBrowserBlock, lastPhoneTool, lastBrowserTool)
}
