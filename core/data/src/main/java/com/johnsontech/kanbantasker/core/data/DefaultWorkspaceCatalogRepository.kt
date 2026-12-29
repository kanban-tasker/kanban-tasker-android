package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogQuery
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultWorkspaceCatalogRepository
    @Inject
    constructor(
        session: SessionRepository,
        access: AccessRepository,
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : WorkspaceCatalogRepository {
        private val reader = WorkspaceCatalogReader(api)

        override val collectionOwner: Flow<CollectionOwner?> =
            combine(session.state, access.state) { state, permission ->
                val user = (state as? SessionState.Authenticated)?.user
                if (user == null || permission !is AccessState.Granted) {
                    null
                } else {
                    CollectionOwner(support.scopeFor(user.id).environment, user.id, session.generation, access.generation)
                }
            }.distinctUntilChanged()

        override suspend fun metadata(
            workspaceId: Int,
            expectedOwner: CollectionOwner?,
        ) = support.call(expectedOwner = expectedOwner) { reader.metadata(workspaceId) }

        override suspend fun page(
            query: WorkspaceCatalogQuery,
            expectedOwner: CollectionOwner?,
        ) = support.call(expectedOwner = expectedOwner) {
            reader.page(query.query, query.archive, query.cursor, query.anchorWorkspaceId, query.beforeWorkspaceId)
        }
    }
