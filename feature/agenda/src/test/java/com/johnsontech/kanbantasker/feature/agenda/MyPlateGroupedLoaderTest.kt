package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.GroupedAgendaRepository
import com.johnsontech.kanbantasker.core.model.AgendaBoardOption
import com.johnsontech.kanbantasker.core.model.AgendaGroupPreview
import com.johnsontech.kanbantasker.core.model.AgendaGroupSummary
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.GroupedAgendaRead
import com.johnsontech.kanbantasker.core.model.GroupedAgendaSummary
import com.johnsontech.kanbantasker.core.model.KanbanTask
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MyPlateGroupedLoaderTest {
    private val repository = mockk<GroupedAgendaRepository>()
    private val identity = MyPlateGroupIdentity(MyPlateGrouping.DUE, "1")
    private val owner = CollectionOwner("test", 1, 1, 1)

    @Before
    fun ownedRepository() {
        every { repository.collectionOwner } returns MutableStateFlow(owner)
        coEvery { repository.summary(any(), owner) } returns Outcome.Success(view().summary)
        coEvery { repository.groups(any(), any(), owner) } returns Outcome.Success(view().groups)
        coEvery { repository.tasks(any(), "1", null, owner) } returns
            Outcome.Success(view().previews.single().tasks)
    }

    @Test
    fun `refresh at the head does not invent earlier pages or hide cards behind a runway`() =
        runTest {
            val state = MutableStateFlow(MyPlateUiState(selectedWorkspaceId = 1))
            coEvery { repository.view(any(), null, owner) } returns Outcome.Success(view())
            val loader = MyPlateGroupedLoader(repository, backgroundScope, state)
            loader.load()
            runCurrent()
            repeat(2) {
                loader.load()
                runCurrent()
                val content = requireNotNull(state.value.pagedContent)
                assertFalse(content.headerPosition.hasEarlier)
                assertFalse(content.taskPositions["1"]?.hasEarlier == true)
                assertEquals(
                    8,
                    content.tasks
                        .getValue("1")
                        .items.size,
                )
            }
            coVerify(exactly = 2) { repository.groups(match { it.anchorGroupKey == null }, null, owner) }
            coVerify(exactly = 2) { repository.tasks(match { it.anchorTaskId == null }, "1", null, owner) }
        }

    @Test
    fun `refresh of a trimmed window retains its real group and task anchors`() =
        runTest {
            val state = MutableStateFlow(MyPlateUiState(selectedWorkspaceId = 1))
            coEvery { repository.view(any(), null, owner) } returns Outcome.Success(view())
            val loader = MyPlateGroupedLoader(repository, backgroundScope, state)
            loader.load()
            runCurrent()
            state.value =
                state.value.copy(
                    pagedContent =
                        requireNotNull(state.value.pagedContent).copy(
                            headerPosition = MyPlateWindowPosition(hasEarlier = true),
                            taskPositions = mapOf("1" to MyPlateWindowPosition(hasEarlier = true)),
                        ),
                )
            loader.load()
            runCurrent()
            val content = requireNotNull(state.value.pagedContent)
            assertTrue(content.headerPosition.hasEarlier)
            assertTrue(content.taskPositions.getValue("1").hasEarlier)
            coVerify(exactly = 1) { repository.groups(match { it.anchorGroupKey == "1" }, null, owner) }
            coVerify(exactly = 1) { repository.tasks(match { it.anchorTaskId == 1 }, "1", null, owner) }
        }

    @Test
    fun `complete counts survive partial preview and task continuation deduplicates`() =
        runTest {
            val state = MutableStateFlow(MyPlateUiState(selectedWorkspaceId = 1))
            coEvery { repository.view(any(), null, owner) } returns Outcome.Success(view())
            coEvery { repository.tasks(match { it.anchorTaskId == 8 }, "1", null, owner) } returns
                Outcome.Success(
                    CollectionPage((8..12).map(::task), null, "v1"),
                )
            val loader = MyPlateGroupedLoader(repository, backgroundScope, state)
            loader.load()
            runCurrent()
            assertEquals(120, state.value.presentation.visibleCount)
            assertEquals(
                100,
                state.value.presentation.groups
                    .single()
                    .totalCount,
            )
            assertEquals(
                8,
                state.value.presentation.groups
                    .single()
                    .tasks.size,
            )
            state.value = state.value.copy(expandedGroups = setOf(identity))
            loader.loadMoreTasks(identity)
            runCurrent()
            assertEquals(
                12,
                state.value.presentation.groups
                    .single()
                    .tasks.size,
            )
            assertEquals(
                100,
                state.value.presentation.groups
                    .single()
                    .totalCount,
            )
            assertNull(
                state.value.presentation.groups
                    .single()
                    .nextCursor,
            )
        }

    @Test
    fun `one automatic stale refresh then explicit manual recovery`() =
        runTest {
            val state = MutableStateFlow(MyPlateUiState(selectedWorkspaceId = 1, expandedGroups = setOf(identity)))
            coEvery { repository.view(any(), null, owner) } returns Outcome.Success(view())
            coEvery { repository.tasks(match { it.anchorTaskId == 8 }, "1", null, owner) } returns
                Outcome.Failure(
                    AppError.Conflict("Changed", "paging_collection_changed"),
                )
            val loader = MyPlateGroupedLoader(repository, backgroundScope, state)
            loader.load()
            runCurrent()
            loader.loadMoreTasks(identity)
            runCurrent()
            assertEquals(setOf(identity), state.value.expandedGroups)
            loader.loadMoreTasks(identity)
            runCurrent()
            coVerify(exactly = 1) { repository.summary(any(), owner) }
            assertTrue(state.value.pagedContent!!.invalidated)
            assertTrue(state.value.error is AppError.Conflict)
            loader.load()
            runCurrent()
            assertFalse(state.value.pagedContent!!.invalidated)
        }

    @Test
    fun `cancelled old workspace response cannot replace current result`() =
        runTest {
            val old = CompletableDeferred<Outcome<GroupedAgendaRead>>()
            coEvery { repository.view(match { it.workspaceId == 1 }, null, owner) } coAnswers {
                withContext(NonCancellable) { old.await() }
            }
            coEvery { repository.view(match { it.workspaceId == 2 }, null, owner) } returns Outcome.Success(view("v2", taskWorkspace = 2))
            val state = MutableStateFlow(MyPlateUiState(selectedWorkspaceId = 1))
            val loader = MyPlateGroupedLoader(repository, backgroundScope, state)
            loader.load()
            runCurrent()
            state.value = state.value.copy(selectedWorkspaceId = 2)
            loader.load()
            runCurrent()
            old.complete(Outcome.Success(view()))
            runCurrent()
            assertEquals(
                "v2",
                state.value.pagedContent!!
                    .summary.collectionVersion,
            )
            assertEquals(
                2,
                state.value.presentation.groups
                    .single()
                    .tasks
                    .first()
                    .task.workspaceId,
            )
        }

    @Test
    fun `query generations hide old rows and authorization failure clears content`() =
        runTest {
            val state = MutableStateFlow(MyPlateUiState(selectedWorkspaceId = 1))
            coEvery { repository.view(any(), null, owner) } returns Outcome.Success(view())
            val loader = MyPlateGroupedLoader(repository, backgroundScope, state)
            loader.load()
            runCurrent()
            val delayed = CompletableDeferred<Outcome<GroupedAgendaRead>>()
            coEvery { repository.view(match { it.query == "new" }, null, owner) } coAnswers { delayed.await() }
            state.value = state.value.copy(query = "new", filterDraft = MyPlateFilters(priority = MyPlatePriorityFilter.HIGH))
            loader.load(debounce = true)
            advanceTimeBy(300)
            assertTrue(state.value.queryChanging)
            assertTrue(state.value.hasContent) // Search input stays mounted while stale result rows are hidden.
            delayed.complete(Outcome.Failure(AppError.Access("Membership removed")))
            runCurrent()
            assertNull(state.value.pagedContent)
            assertNull(state.value.agenda)
            assertNotNull(state.value.filterDraft)
        }

    @Test
    fun `group continuation retains revision and deduplicates group identities`() =
        runTest {
            coEvery { repository.view(any(), null, owner) } returns Outcome.Success(view())
            coEvery { repository.groups(match { it.collectionVersion == "v1" }, null, owner) } returns Outcome.Success(view().groups)
            val state = MutableStateFlow(MyPlateUiState(selectedWorkspaceId = 1))
            val loader = MyPlateGroupedLoader(repository, backgroundScope, state)
            loader.load()
            runCurrent()
            loader.loadMoreGroups()
            runCurrent()
            assertEquals(
                1,
                state.value.pagedContent!!
                    .groups.size,
            )
            assertFalse(state.value.pagedContent!!.loadingGroups)
        }

    @Test
    fun `missing header neighbor uses one final pinned proof and preserves protected catalog`() =
        runTest {
            val state = MutableStateFlow(MyPlateUiState(selectedWorkspaceId = 1, myPlateOwner = owner, loading = false))
            val content =
                view().toContent(state.value.groupedQuery()).copy(
                    groups = listOf(AgendaGroupSummary("1", "Today", 100), AgendaGroupSummary("2", "Tomorrow", 20)),
                    headerPosition = MyPlateWindowPosition(first = "1", visible = setOf("1", "2"), offset = -17, hasEarlier = true),
                    taskPin = "1" to 1,
                )
            state.value = state.value.copy(pagedContent = content)
            coEvery { repository.groups(any(), null, owner) } returns Outcome.Failure(AppError.NotFound())
            val loader = MyPlateGroupedLoader(repository, backgroundScope, state)
            loader.load()
            runCurrent()
            assertEquals("paging_anchor_missing", (state.value.error as AppError.Conflict).code)
            assertEquals(content.groups, state.value.pagedContent!!.groups)
            assertEquals(content.summary, state.value.pagedContent!!.summary)
            assertEquals(content.taskPin, state.value.pagedContent!!.taskPin)
            assertEquals(
                -17,
                state.value.pagedContent!!
                    .headerPosition.offset,
            )
            assertTrue(state.value.pagedContent!!.invalidated)
            coVerify(exactly = 2) { repository.groups(any(), null, owner) }
            coVerify(exactly = 3) { repository.summary(match { it.collectionVersion == null || it.collectionVersion == "v1" }, owner) }
            coVerify(exactly = 0) { repository.tasks(any(), any(), any(), owner) }
        }

    @Test
    fun `owner replacement during final missing neighbor proof cannot retire new catalog`() =
        runTest {
            val owners = MutableStateFlow(owner)
            every { repository.collectionOwner } returns owners
            val state = MutableStateFlow(MyPlateUiState(selectedWorkspaceId = 1, myPlateOwner = owner, loading = false))
            val content =
                view().toContent(state.value.groupedQuery()).copy(
                    groups = listOf(AgendaGroupSummary("1", "Today", 100), AgendaGroupSummary("2", "Tomorrow", 20)),
                    headerPosition = MyPlateWindowPosition(visible = setOf("1", "2"), hasEarlier = true),
                )
            state.value = state.value.copy(pagedContent = content)
            val finalProof = CompletableDeferred<Outcome<GroupedAgendaSummary>>()
            var summaries = 0
            coEvery { repository.summary(any(), owner) } coAnswers {
                summaries += 1
                if (summaries == 3) withContext(NonCancellable) { finalProof.await() } else Outcome.Success(view().summary)
            }
            coEvery { repository.groups(any(), null, owner) } returns Outcome.Failure(AppError.NotFound())
            val replacement = CollectionOwner("test", 2, 1, 1)
            coEvery { repository.view(any(), null, replacement) } returns Outcome.Success(view("v2"))
            val loader = MyPlateGroupedLoader(repository, backgroundScope, state)
            loader.load()
            runCurrent()
            assertEquals(3, summaries)
            owners.value = replacement
            runCurrent()
            finalProof.complete(Outcome.Failure(AppError.Network("503")))
            runCurrent()
            assertEquals(replacement, state.value.myPlateOwner)
            assertEquals(
                "v2",
                state.value.pagedContent!!
                    .summary.collectionVersion,
            )
            assertEquals(120, state.value.presentation.visibleCount)
            assertNull(state.value.error)
            assertFalse(state.value.pagedContent!!.invalidated)
            coVerify(exactly = 2) { repository.groups(any(), null, owner) }
            coVerify(exactly = 1) { repository.view(any(), null, replacement) }
        }

    @Test
    fun `same owner picker denial fences held grouped refresh and pending automatic refresh`() =
        runTest {
            val state = MutableStateFlow(MyPlateUiState(selectedWorkspaceId = 1, myPlateOwner = owner, loading = false))
            state.value = state.value.copy(pagedContent = view().toContent(state.value.groupedQuery()))
            val held = CompletableDeferred<Outcome<GroupedAgendaSummary>>()
            coEvery { repository.summary(any(), owner) } coAnswers { withContext(NonCancellable) { held.await() } }
            coEvery { repository.boardWindow(any(), null, owner) } returns Outcome.Failure(AppError.Access("403"))
            val loader = MyPlateGroupedLoader(repository, backgroundScope, state)
            val pager = MyPlateBoardPager(repository, backgroundScope, state)
            loader.load()
            runCurrent()
            loader.load() // One pending refresh must not automatically recover denied authority.
            pager.search("")
            runCurrent()
            held.complete(Outcome.Success(view().summary))
            runCurrent()
            assertNull(state.value.pagedContent)
            assertTrue(
                state.value.boardPage.options
                    .isEmpty(),
            )
            assertTrue(state.value.error is AppError.Access)
            assertEquals(1L, state.value.authorityGeneration)
            coVerify(exactly = 1) { repository.summary(any(), owner) }
            coVerify(exactly = 0) { repository.view(any(), null, owner) }
            coEvery { repository.view(any(), null, owner) } returns Outcome.Success(view("v2"))
            loader.load()
            runCurrent()
            assertEquals(
                "v2",
                state.value.pagedContent!!
                    .summary.collectionVersion,
            )
            assertNull(state.value.error)
            assertTrue(
                state.value.boardPage.items
                    .isEmpty(),
            )
        }

    @Test
    fun `same owner failed picker missing anchor proof fences held grouped refresh`() =
        runTest {
            val state = MutableStateFlow(MyPlateUiState(selectedWorkspaceId = 1, myPlateOwner = owner, loading = false))
            state.value = state.value.copy(pagedContent = view().toContent(state.value.groupedQuery()))
            val held = CompletableDeferred<Outcome<GroupedAgendaSummary>>()
            coEvery { repository.summary(any(), owner) } coAnswers { withContext(NonCancellable) { held.await() } }
            coEvery { repository.boardWindow(any(), null, owner) } returns
                Outcome.Success(CollectionPage(listOf(AgendaBoardOption(1, 1, "Workspace", "Board")), "next", "v1", 100))
            val loader = MyPlateGroupedLoader(repository, backgroundScope, state)
            val pager = MyPlateBoardPager(repository, backgroundScope, state)
            pager.search("")
            runCurrent()
            loader.load()
            runCurrent()
            coEvery { repository.boardWindow(match { it.anchorBoardId == 1 }, null, owner) } returns
                Outcome.Failure(AppError.NotFound())
            coEvery { repository.boardWindow(match { it.anchorBoardId == null }, null, owner) } returns
                Outcome.Failure(AppError.Network("503"))
            pager.more()
            runCurrent()
            held.complete(Outcome.Success(view().summary))
            runCurrent()
            assertNull(state.value.pagedContent)
            assertNull(state.value.boardPage.totalCount)
            assertTrue(state.value.error is AppError.Access)
            assertEquals(1L, state.value.authorityGeneration)
            coVerify(exactly = 1) { repository.boardWindow(match { it.anchorBoardId == 1 }, null, owner) }
            coVerify(exactly = 2) { repository.boardWindow(match { it.anchorBoardId == null }, null, owner) }
        }

    @Test
    fun `same owner grouped denial fences held picker even after explicit grouped recovery`() =
        runTest {
            val state = MutableStateFlow(MyPlateUiState(selectedWorkspaceId = 1, myPlateOwner = owner, loading = false))
            state.value = state.value.copy(pagedContent = view().toContent(state.value.groupedQuery()))
            val held = CompletableDeferred<Outcome<CollectionPage<AgendaBoardOption>>>()
            coEvery { repository.boardWindow(any(), null, owner) } coAnswers { withContext(NonCancellable) { held.await() } }
            coEvery { repository.summary(any(), owner) } returns Outcome.Failure(AppError.Access("403"))
            val loader = MyPlateGroupedLoader(repository, backgroundScope, state)
            val pager = MyPlateBoardPager(repository, backgroundScope, state)
            pager.search("")
            runCurrent()
            loader.load()
            runCurrent()
            assertNull(state.value.pagedContent)
            assertTrue(state.value.error is AppError.Access)
            coEvery { repository.view(any(), null, owner) } returns Outcome.Success(view("v2"))
            loader.load()
            runCurrent()
            held.complete(Outcome.Success(CollectionPage(listOf(AgendaBoardOption(1, 1, "Old", "Old")), null, "v1", 100)))
            runCurrent()
            assertTrue(
                state.value.boardPage.items
                    .isEmpty(),
            )
            assertNull(state.value.boardPage.totalCount)
            assertEquals(
                "v2",
                state.value.pagedContent!!
                    .summary.collectionVersion,
            )
            assertNull(state.value.error)
            coEvery { repository.boardWindow(any(), null, owner) } returns
                Outcome.Success(CollectionPage(listOf(AgendaBoardOption(42, 1, "New", "New")), null, "v2", 1))
            pager.retry()
            runCurrent()
            assertEquals(
                42,
                state.value.boardPage.items
                    .single()
                    .identity.boardId,
            )
        }

    private fun view(
        version: String = "v1",
        taskWorkspace: Int = 1,
    ): GroupedAgendaRead.Paged =
        GroupedAgendaRead.Paged(
            GroupedAgendaSummary(200, 120, 110, 20, 60, version),
            CollectionPage(listOf(AgendaGroupSummary("1", "Today", 100)), "groups-next", version, 20),
            listOf(
                AgendaGroupPreview(
                    "1",
                    CollectionPage((1..8).map { task(it).copy(workspaceId = taskWorkspace) }, "tasks-next", version, 100),
                ),
            ),
        )

    private fun task(id: Int): KanbanTask = KanbanTask(id = id, boardId = 1, title = "Task $id", category = "Doing", workspaceId = 1)
}
