package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TagSelection

/** Exact bounded display-color hydration, never a complete tag catalog or editable task. */
interface TagSelectionRepository {
    suspend fun selection(
        workspaceId: Int,
        names: Set<String>,
        expectedOwner: CollectionOwner,
    ): Outcome<TagSelection>
}
