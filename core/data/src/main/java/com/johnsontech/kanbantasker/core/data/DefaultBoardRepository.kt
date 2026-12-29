package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.BoardReadRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.BoardStructureRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskRepository
import javax.inject.Inject
import javax.inject.Singleton

/** Aggregate board repository composed from focused data sources. */
@Singleton
class DefaultBoardRepository
    @Inject
    constructor(
        context: BoardDataContext,
    ) : BoardRepository,
        BoardReadRepository by BoardReadDataSource(context),
        BoardStructureRepository by BoardStructureDataSource(context),
        BoardTaskRepository by BoardTaskDataSource(context)
