package com.johnsontech.kanbantasker.session

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceArchiveFilter
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogQuery
import kotlinx.coroutines.flow.first

/** Resolves one authorized startup workspace; a loaded page is never treated as the complete catalog. */
internal class WorkspaceBootstrapSelection(
    private val repository: WorkspaceRepository,
    private val catalog: WorkspaceCatalogRepository,
) {
    suspend fun prepare(
        owner: CollectionOwner?,
        allowCreate: Boolean,
    ): Outcome<Unit> {
        if (owner == null || !current(owner)) return changed()
        val selected = repository.selectedWorkspaceId.value
        val target = if (selected == null) firstActive(owner, allowCreate) else retained(owner, selected, allowCreate)
        if (!current(owner)) return changed()
        return when (target) {
            is Outcome.Failure -> target
            is Outcome.Success -> repository.selectOwned(owner, target.value.id)
        }
    }

    private suspend fun retained(
        owner: CollectionOwner,
        id: Int,
        allowCreate: Boolean,
    ): Outcome<Workspace> {
        val result = catalog.metadata(id, expectedOwner = owner)
        if (!current(owner)) return changed()
        return when (result) {
            is Outcome.Success -> if (result.value.archivedAt == null) result else firstActive(owner, allowCreate)
            is Outcome.Failure -> if (result.error is AppError.NotFound) firstActive(owner, allowCreate) else result
        }
    }

    private suspend fun firstActive(
        owner: CollectionOwner,
        allowCreate: Boolean,
    ): Outcome<Workspace> {
        val result = catalog.page(WorkspaceCatalogQuery(archive = WorkspaceArchiveFilter.ACTIVE), expectedOwner = owner)
        if (!current(owner)) return changed()
        if (result is Outcome.Failure) return result
        val page = (result as Outcome.Success).value.page
        return resolvePage(page, owner, allowCreate)
    }

    private suspend fun resolvePage(
        page: CollectionPage<Workspace>,
        owner: CollectionOwner,
        allowCreate: Boolean,
    ): Outcome<Workspace> {
        val total = page.totalCount
        val first = page.items.firstOrNull()
        return when {
            total == null || total < page.items.size -> Outcome.Failure(AppError.Unexpected("Workspace availability is incomplete. Retry."))
            first.isActiveChoice() -> Outcome.Success(requireNotNull(first))
            page.isAuthoritativelyEmpty() -> createIfAllowed(owner, allowCreate)
            else -> Outcome.Failure(AppError.Conflict("Workspace results changed. Retry loading your workspaces."))
        }
    }

    private suspend fun createIfAllowed(
        owner: CollectionOwner,
        allowCreate: Boolean,
    ): Outcome<Workspace> {
        if (!current(owner)) return changed()
        if (!allowCreate) return Outcome.Failure(AppError.NotFound("No active workspace is available."))
        return repository.ensureDefaultWorkspace(owner)
    }

    private suspend fun current(owner: CollectionOwner): Boolean = catalog.collectionOwner.first() == owner
}

private fun changed() = Outcome.Failure(AppError.Authentication("Workspace loading was replaced by a new sign-in. Retry."))

private fun Workspace?.isActiveChoice(): Boolean = this != null && archivedAt == null && id > 0

private fun CollectionPage<Workspace>.isAuthoritativelyEmpty(): Boolean = totalCount == 0 && items.isEmpty() && nextCursor == null
