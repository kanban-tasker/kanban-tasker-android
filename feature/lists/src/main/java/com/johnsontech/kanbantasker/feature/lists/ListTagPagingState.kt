package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.ListTagGroup
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey

data class ListTagPagingState(
    val groups: List<ListTagGroup> = emptyList(),
    val groupCount: Int? = null,
    val uniqueItemCount: Int? = null,
    val membershipCount: Int? = null,
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val hasMore: Boolean = false,
    val windowLimitReached: Boolean = false,
    val isContinuationWindow: Boolean = false,
    val refreshRequired: Boolean = false,
    val error: AppError? = null,
    val restoredGroup: ListTagGroupKey? = null,
    val hasEarlier: Boolean = false,
    val publication: Long = 0,
    val restoreGeneration: Long = 0,
) {
    val canAdvance: Boolean
        get() = !loading && !refreshRequired && error == null
}
