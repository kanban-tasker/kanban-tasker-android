package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.GroupedAgendaRepository
import com.johnsontech.kanbantasker.core.model.AgendaBoardOption
import com.johnsontech.kanbantasker.core.model.AgendaGrouping
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.GroupedAgendaQuery
import com.johnsontech.kanbantasker.core.model.GroupedAgendaRead
import com.johnsontech.kanbantasker.core.model.GroupedAgendaSummary
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class MyPlateBoardPagerTest {
    private val repository = mockk<GroupedAgendaRepository>()
    private val owner = CollectionOwner("test", 1, 1, 1)

    @Before
    fun ownedRepository() {
        every { repository.collectionOwner } returns MutableStateFlow(owner)
    }

    @Test
    fun `later options deduplicate and selected board survives new search`() =
        runTest {
            val state = MutableStateFlow(state())
            val selected = MyPlateBoardOption(MyPlateBoardIdentity(1, 1), "Selected", "Workspace")
            state.value = state.value.copy(boardPage = MyPlateBoardPage(selected = selected))
            coEvery { repository.boardWindow(match { it.agenda.query == "" }, null, owner) } returns
                Outcome.Success(
                    CollectionPage(listOf(AgendaBoardOption(1, 1, "Workspace", "Selected")), "next", "v1", 100),
                )
            coEvery { repository.boardWindow(match { it.anchorBoardId == 1 }, null, owner) } returns
                Outcome.Success(
                    CollectionPage(
                        listOf(AgendaBoardOption(1, 1, "Workspace", "Selected"), AgendaBoardOption(2, 2, "Other", "Later")),
                        null,
                        "v1",
                    ),
                )
            coEvery { repository.boardWindow(match { it.agenda.query == "empty" }, null, owner) } returns
                Outcome.Success(
                    CollectionPage(listOf(AgendaBoardOption(3, 2, "Other", "Empty")), null, "v2", 1),
                )
            val pager = MyPlateBoardPager(repository, backgroundScope, state)
            pager.search("")
            runCurrent()
            pager.more()
            runCurrent()
            assertEquals(2, state.value.boardPage.items.size)
            assertEquals(100, state.value.boardPage.totalCount)
            pager.search("empty")
            runCurrent()
            assertEquals(
                listOf(1, 3),
                state.value.boardPage.options
                    .map { it.identity.boardId },
            )
            assertEquals(1, state.value.boardPage.totalCount)
        }

    @Test
    fun `old scope completion is ignored after picker ownership is cleared`() =
        runTest {
            val state = MutableStateFlow(state())
            val old = CompletableDeferred<Outcome<CollectionPage<AgendaBoardOption>>>()
            coEvery { repository.boardWindow(match { it.agenda.workspaceId == 1 }, null, owner) } coAnswers
                { withContext(NonCancellable) { old.await() } }
            coEvery { repository.boardWindow(match { it.agenda.workspaceId == 2 }, null, owner) } returns
                Outcome.Success(
                    CollectionPage(listOf(AgendaBoardOption(2, 2, "New", "Current")), null, "v2", 1),
                )
            val pager = MyPlateBoardPager(repository, backgroundScope, state)
            pager.search("")
            runCurrent()
            pager.clear()
            state.value = state.value.copy(selectedWorkspaceId = 2)
            pager.search("")
            runCurrent()
            old.complete(Outcome.Success(CollectionPage(listOf(AgendaBoardOption(1, 1, "Old", "Old")), null, "v1", 1)))
            runCurrent()
            assertEquals(
                2,
                state.value.boardPage.items
                    .single()
                    .identity.workspaceId,
            )
        }

    @Test
    fun `stale picker has one automatic refresh and access loss hides all cloud content`() =
        runTest {
            val state = MutableStateFlow(state())
            coEvery { repository.boardWindow(any(), null, owner) } returns
                Outcome.Failure(AppError.Conflict("Changed", "paging_collection_changed"))
            val pager = MyPlateBoardPager(repository, backgroundScope, state)
            pager.search("")
            runCurrent()
            coVerify(exactly = 2) { repository.boardWindow(any(), null, owner) }
            assertFalse(state.value.boardPage.loading)
            assertTrue(state.value.boardPage.error is AppError.Conflict)
            coEvery { repository.boardWindow(any(), null, owner) } returns Outcome.Failure(AppError.Access("Revoked"))
            pager.retry()
            runCurrent()
            assertNull(state.value.pagedContent)
            assertTrue(
                state.value.boardPage.options
                    .isEmpty(),
            )
        }

    private fun state(): MyPlateUiState {
        val query = GroupedAgendaQuery(AgendaScope.CURRENT, 1, AgendaGrouping.DUE, "UTC", Instant.EPOCH)
        val view =
            GroupedAgendaRead.Paged(
                GroupedAgendaSummary(0, 0, 0, 0, 0, "v1"),
                CollectionPage(emptyList(), null, "v1", 0),
                emptyList(),
            )
        return MyPlateUiState(selectedWorkspaceId = 1, pagedContent = view.toContent(query), loading = false, myPlateOwner = owner)
    }

    @Test
    fun `expired continuation waits for explicit first-page refresh`() =
        runTest {
            val state = MutableStateFlow(state())
            coEvery { repository.boardWindow(any(), null, owner) } returns
                Outcome.Success(CollectionPage(listOf(AgendaBoardOption(1, 1, "Workspace", "First")), "expired", "v1", 125))
            coEvery { repository.boardWindow(match { it.anchorBoardId == 1 }, null, owner) } returns
                Outcome.Failure(AppError.Validation("Expired", code = "paging_cursor_invalid"))
            val pager = MyPlateBoardPager(repository, backgroundScope, state)
            pager.search("")
            runCurrent()
            pager.more()
            runCurrent()
            assertTrue(state.value.boardPage.invalidated)
            pager.more()
            runCurrent()
            coVerify(exactly = 1) { repository.boardWindow(match { it.anchorBoardId == 1 }, null, owner) }
            coEvery { repository.boardWindow(match { it.anchorBoardId == 1 }, null, owner) } returns
                Outcome.Success(CollectionPage(listOf(AgendaBoardOption(1, 1, "Workspace", "First")), null, "v1", 125))
            pager.retry()
            runCurrent()
            coVerify(exactly = 2) { repository.boardWindow(match { it.anchorBoardId == null }, null, owner) }
            coVerify(exactly = 2) { repository.boardWindow(match { it.anchorBoardId == 1 }, null, owner) }
            assertNull(state.value.boardPage.error)
        }
}
