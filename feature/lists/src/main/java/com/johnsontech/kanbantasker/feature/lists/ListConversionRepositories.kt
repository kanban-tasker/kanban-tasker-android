package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.domain.ListConversionRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListWriteRepository
import javax.inject.Inject

class ListConversionRepositories
    @Inject
    constructor(
        val lists: ListReadRepository,
        val writes: ListWriteRepository,
        val boards: BoardCatalogRepository,
        val columns: ColumnCatalogRepository,
        val conversions: ListConversionRepository? = null,
    )
