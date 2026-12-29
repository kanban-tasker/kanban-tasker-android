package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskListItem
import kotlinx.coroutines.flow.first

/** Fresh complete records for the dialog; final destination concurrency must still be enforced by the server. */
internal class ListConversionSelectionReader(
    private val repositories: ListConversionRepositories,
) {
    suspend fun read(
        owner: CollectionOwner,
        target: ListConversionTarget,
    ): Outcome<ListConversionSelection> {
        if (repositories.lists.collectionOwner.first() != owner) return staleOwner()
        val source = source(owner, target)
        return when (source) {
            is Outcome.Failure -> source
            is Outcome.Success -> destination(owner, target, source.value)
        }
    }

    private suspend fun destination(
        owner: CollectionOwner,
        target: ListConversionTarget,
        item: TaskListItem,
    ): Outcome<ListConversionSelection> {
        val board = repositories.boards.metadata(target.workspaceId, target.boardId, expectedOwner = owner)
        if (board is Outcome.Failure) return board
        val column = repositories.columns.detail(target.workspaceId, target.boardId, target.columnId, expectedOwner = owner)
        if (column is Outcome.Failure) return column
        if (repositories.lists.collectionOwner.first() != owner) return staleOwner()
        val result =
            ListConversionSelection(
                item,
                (board as Outcome.Success).value,
                (column as Outcome.Success).value,
            )
        return if (validDestination(result, target)) Outcome.Success(result) else Outcome.Failure(AppError.NotFound())
    }

    suspend fun source(
        owner: CollectionOwner,
        workspaceId: Int,
        listId: Int,
        itemId: Int,
    ): Outcome<TaskListItem> = source(owner, ListConversionTarget(workspaceId, listId, itemId, 0, 0))

    private suspend fun source(
        owner: CollectionOwner,
        target: ListConversionTarget,
    ): Outcome<TaskListItem> {
        val list = repositories.lists.metadata(owner, target.workspaceId, target.listId)
        if (list is Outcome.Failure) return list
        val metadata = (list as Outcome.Success).value
        if (metadata.id != target.listId || metadata.workspaceId != target.workspaceId || metadata.archivedAt != null) {
            return Outcome.Failure(AppError.NotFound())
        }
        val item = repositories.lists.item(owner, target.workspaceId, target.listId, target.itemId)
        if (item is Outcome.Failure) return item
        val full = (item as Outcome.Success).value
        return if (full.id == target.itemId && full.listId == target.listId && full.archivedAt == null) {
            item
        } else {
            Outcome.Failure(AppError.NotFound())
        }
    }
}

private fun validDestination(
    value: ListConversionSelection,
    target: ListConversionTarget,
): Boolean =
    value.board.id == target.boardId &&
        value.board.workspaceId == target.workspaceId &&
        value.board.archivedAt == null &&
        value.column.id == target.columnId &&
        value.column.boardId == target.boardId &&
        !value.column.isArchive

private fun staleOwner() = Outcome.Failure(AppError.Authentication("The account changed. Reopen the conversion dialog."))
