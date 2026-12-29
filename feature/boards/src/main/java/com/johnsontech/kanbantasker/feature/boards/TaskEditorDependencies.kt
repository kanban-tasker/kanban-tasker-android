package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.domain.AttachmentTransferRepository
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.TagCatalogRepository
import com.johnsontech.kanbantasker.core.domain.TagSelectionRepository
import com.johnsontech.kanbantasker.core.domain.TaskActivityRepository
import com.johnsontech.kanbantasker.core.domain.TaskChecklistOrderRepository
import com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import javax.inject.Inject

class TaskEditorDependencies
    @Suppress("LongParameterList") // Composition groups independent editor service boundaries.
    @Inject
    constructor(
        val repository: BoardRepository,
        val attachmentTransfers: AttachmentTransferRepository,
        val sessionRepository: SessionRepository,
        val listReads: ListReadRepository,
        val checklistOrderRepository: TaskChecklistOrderRepository,
        val taskMutationSignals: TaskMutationSignals,
        val catalogs: TaskEditorCatalogDependencies,
        val checklist: TaskChecklistRepository,
        val activity: TaskActivityRepository,
    )

class TaskEditorCatalogDependencies
    @Inject
    constructor(
        val boards: BoardCatalogRepository,
        val columns: ColumnCatalogRepository,
        val tags: TagCatalogRepository,
        val selectedTags: TagSelectionRepository,
    )
