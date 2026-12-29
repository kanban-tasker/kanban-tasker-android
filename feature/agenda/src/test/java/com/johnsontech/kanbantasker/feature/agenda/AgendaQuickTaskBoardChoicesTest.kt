package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AgendaQuickTaskBoardChoicesTest {
    @Test fun `one visible summary cannot shortcut when the server reports additional boards`() =
        runTest {
            val repository = repository(total = 51, cursor = "more")
            var selected: Board? = null
            val choices = AgendaQuickTaskBoardChoices(repository, backgroundScope, { _, board -> selected = board }, {})
            runCurrent()
            choices.open(7, "Workspace", directWhenSingle = true)
            runCurrent()
            assertNull(selected)
            assertEquals(
                1,
                choices.state.value.boardChoices
                    ?.items
                    ?.size,
            )
            coVerify(exactly = 0) { repository.metadata(any(), any(), expectedOwner = any()) }
            choices.select(1)
            runCurrent()
            assertEquals("Full notes", selected?.notes)
            coVerify(exactly = 1) { repository.metadata(7, 1, expectedOwner = any()) }
        }

    @Test fun `single-board shortcut hydrates authorized metadata before editor navigation`() =
        runTest {
            val repository = repository(total = 1, cursor = null)
            var selected: Board? = null
            val choices = AgendaQuickTaskBoardChoices(repository, backgroundScope, { _, board -> selected = board }, {})
            runCurrent()
            choices.open(7, "Workspace", directWhenSingle = true)
            runCurrent()
            assertEquals("Full notes", selected?.notes)
            assertEquals(AgendaQuickTaskPicker.NONE, choices.state.value.picker)
        }

    private fun repository(
        total: Int,
        cursor: String?,
    ): BoardCatalogRepository =
        mockk<BoardCatalogRepository>().also { repository ->
            every { repository.collectionOwner } returns MutableStateFlow(CollectionOwner("test", 1, 1, 1))
            coEvery { repository.page(any(), any(), any(), any(), any(), any()) } returns
                Outcome.Success(
                    BoardCatalogPage(CollectionPage(listOf(BoardCatalogItem(1, 7, "Board", "Preview")), cursor, "v1", total)),
                )
            coEvery { repository.metadata(7, 1, expectedOwner = any()) } returns
                Outcome.Success(Board(1, workspaceId = 7, name = "Board", notes = "Full notes"))
        }
}
