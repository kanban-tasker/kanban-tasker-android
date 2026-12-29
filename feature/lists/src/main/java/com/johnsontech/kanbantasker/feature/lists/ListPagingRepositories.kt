package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.domain.ListItemPositionRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListTagReadRepository
import javax.inject.Inject

class ListPagingRepositories
    @Inject
    constructor(
        val reads: ListReadRepository,
        val positions: ListItemPositionRepository,
        val tags: ListTagReadRepository,
    )
