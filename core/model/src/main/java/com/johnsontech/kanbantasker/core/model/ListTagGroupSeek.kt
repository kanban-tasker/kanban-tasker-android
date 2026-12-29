package com.johnsontech.kanbantasker.core.model

/** Protected boundaries; clients never decode or rebuild the authority handle. */
data class ListTagGroupSeek(
    val before: ListTagGroupKey.Protected? = null,
    val anchor: ListTagGroupKey.Protected? = null,
) {
    init {
        require(before == null || anchor == null)
    }
}
