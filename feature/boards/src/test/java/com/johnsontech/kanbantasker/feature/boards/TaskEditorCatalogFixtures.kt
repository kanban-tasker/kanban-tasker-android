package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.domain.TagCatalogRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnPage
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnSelection
import com.johnsontech.kanbantasker.core.model.TaskEditorContext
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow

internal class TaskEditorCatalogFixtures(
    owner: Flow<CollectionOwner?>,
    context: (Int) -> TaskEditorContext,
    choices: () -> List<Board>,
) {
    val boards = mockk<BoardCatalogRepository>()
    val columns = mockk<ColumnCatalogRepository>()
    val tags = mockk<TagCatalogRepository>()

    init {
        every { boards.collectionOwner } returns owner
        every { columns.collectionOwner } returns owner
        every { tags.collectionOwner } returns owner
        coEvery { boards.metadata(any(), any(), any()) } answers { Outcome.Success(context(secondArg()).board) }
        coEvery { boards.page(any(), any(), any(), any(), any(), any(), any()) } answers {
            val items = choices().map { BoardCatalogItem(it.id, requireNotNull(it.workspaceId), it.name, "") }
            Outcome.Success(BoardCatalogPage(CollectionPage(items, null, "boards", items.size), items.size, 0))
        }
        coEvery { columns.selection(any(), any(), any(), any()) } answers {
            val items = context(secondArg()).columns
            val query = thirdArg<com.johnsontech.kanbantasker.core.model.ConfiguredColumnSelectionQuery>()
            val selected =
                when {
                    query.columnId != null -> items.firstOrNull { it.id == query.columnId }
                    query.name != null -> items.firstOrNull { it.columnName.equals(query.name, true) }
                    else -> items.firstOrNull()
                }
            Outcome.Success(ConfiguredColumnSelection(selected, items.firstOrNull()?.columnName.orEmpty(), items.firstOrNull(), "columns"))
        }
        coEvery { columns.window(any(), any(), any(), any()) } answers {
            val items = context(secondArg()).columns
            Outcome.Success(ConfiguredColumnPage(CollectionPage(items, null, "columns", items.size), false))
        }
    }
}
