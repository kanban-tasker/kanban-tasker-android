package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.TagSelectionRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultTagSelectionRepository
    @Inject
    constructor(
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : TagSelectionRepository {
        private val reader = TagSelectionReader(api)

        override suspend fun selection(
            workspaceId: Int,
            names: Set<String>,
            expectedOwner: CollectionOwner,
        ) = support.call(expectedOwner = expectedOwner) { reader.read(workspaceId, names) }
    }
