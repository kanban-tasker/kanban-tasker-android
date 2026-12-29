package com.johnsontech.kanbantasker.feature.lists

/** Scroll-driven windows retain bounded rows; legacy complete responses are not silently truncated. */
internal object ListPagingLimits {
    const val ROWS_PER_WINDOW = 200
    const val EXPANDED_GROUPS_PER_LIST = 8
}
