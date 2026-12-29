package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListWriteRepository
import javax.inject.Inject

class ListEditorRepositories
    @Inject
    constructor(
        val reads: ListReadRepository,
        val writes: ListWriteRepository,
    )
