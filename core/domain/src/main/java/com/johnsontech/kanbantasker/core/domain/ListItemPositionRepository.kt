package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListItemMove

interface ListItemPositionRepository {
    /** The server resolves the adjacent item across the complete list, not just a loaded page. */
    suspend fun step(
        owner: CollectionOwner,
        move: ListItemMove,
    ): Outcome<Unit>
}
