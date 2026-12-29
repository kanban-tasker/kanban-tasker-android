package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListItemPositionRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListTagReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ListCardPageQuery
import com.johnsontech.kanbantasker.core.model.ListCatalogItem
import com.johnsontech.kanbantasker.core.model.ListCatalogPage
import com.johnsontech.kanbantasker.core.model.ListItemPage
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.TaskListItem
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListsPagingControllerTest {
    private val owner = CollectionOwner("development", 1, 2, 3)
    private val owners = MutableStateFlow<CollectionOwner?>(owner)
    private val workspace = MutableStateFlow<Int?>(4)
    private val reads = mockk<ListReadRepository>()
    private val positions = mockk<ListItemPositionRepository>()
    private val tags = mockk<ListTagReadRepository>()
    private val repositories = ListPagingRepositories(reads, positions, tags)

    init {
        every { reads.collectionOwner } returns owners
        coEvery { reads.cards(any(), any(), null) } returns
            Outcome.Success(
                ListCatalogPage(CollectionPage(listOf(card(5), card(6)), null, "cards", 2), matchedItemCount = 120),
            )
        coEvery { reads.items(any(), any(), null) } answers {
            val query = secondArg<ListItemPageQuery>()
            Outcome.Success(ListItemPage(CollectionPage(listOf(TaskListItem(7, query.listId, "One")), "next", "items", 120), 120, 0))
        }
    }

    @Test fun `viewport edges from a retired publication cannot advance a refreshed catalog`() =
        runTest {
            coEvery { reads.cards(owner, any(), null) } returns
                Outcome.Success(ListCatalogPage(CollectionPage(listOf(card(5)), "next", "cards", 120), 0))
            coEvery { reads.cards(owner, any(), "next") } returns
                Outcome.Success(ListCatalogPage(CollectionPage(listOf(card(6)), null, "cards", null), null))
            val controller = ListsPagingController(repositories, workspace, backgroundScope)
            runCurrent()
            val old = controller.state.value
            controller.refresh()
            runCurrent()
            val current = controller.state.value

            controller.edge(ListPagedAction.CatalogEdge(requireNotNull(current.session), old.catalog.publication, false))
            runCurrent()
            coVerify(exactly = 0) { reads.cards(owner, any(), "next") }
            controller.edge(ListPagedAction.CatalogEdge(requireNotNull(current.session), current.catalog.publication, false))
            runCurrent()
            coVerify(exactly = 1) { reads.cards(owner, any(), "next") }
        }

    @Test fun `discovery preserves all empty cards and global counts but loads only visible list windows`() =
        runTest {
            val controller = ListsPagingController(repositories, workspace, backgroundScope)
            runCurrent()
            assertEquals(2, controller.state.value.catalog.items.size)
            assertEquals(120, controller.state.value.catalog.matchedItemCount)
            coVerify(exactly = 0) { reads.items(any(), any(), any()) }
            val session = requireNotNull(controller.state.value.session)
            controller.visible(session, listOf(5))
            runCurrent()
            assertEquals(setOf(5), controller.state.value.windows.keys)
            controller.visible(session, listOf(5))
            runCurrent()
            coVerify(exactly = 1) { reads.items(owner, ListItemPageQuery(4, 5), null) }
            coVerify(exactly = 0) { reads.items(any(), match { it.listId == 6 }, any()) }
        }

    @Test fun `immediate dispatch initializes signed in paging and preserves filters on workspace replacement`() =
        runTest {
            val immediateScope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
            val controller = ListsPagingController(repositories, workspace, immediateScope)
            runCurrent()
            assertEquals(
                owner,
                controller.state.value.session
                    ?.owner,
            )
            assertEquals(2, controller.state.value.catalog.items.size)

            controller.filter("Kept filter", false, ListGrouping.DUE_DATE)
            workspace.value = 9
            runCurrent()
            assertEquals(
                9,
                controller.state.value.session
                    ?.workspaceId,
            )
            coVerify(exactly = 1) {
                reads.cards(
                    owner,
                    ListCardPageQuery(
                        9,
                        query = "Kept filter",
                        includeCompleted = false,
                        order = com.johnsontech.kanbantasker.core.model.ListItemPageOrder.DUE,
                    ),
                    null,
                )
            }
            coVerify(exactly = 0) { reads.cards(owner, ListCardPageQuery(9), null) }
        }

    @Test fun `replacement query invalidates rendered actions and cannot reuse a prior list window`() =
        runTest {
            val controller = ListsPagingController(repositories, workspace, backgroundScope)
            runCurrent()
            val old = requireNotNull(controller.state.value.session)
            controller.visible(old, listOf(5))
            runCurrent()
            controller.filter("Beyond page one", true, ListGrouping.DUE_DATE)
            runCurrent()
            assertNotEquals(old, controller.state.value.session)
            assertNull(controller.window(ListPageTarget(old, 5)))
            controller.visible(old, listOf(6))
            runCurrent()
            assertTrue(
                controller.state.value.windows
                    .isEmpty(),
            )
            coVerify(exactly = 0) { reads.items(any(), match { it.listId == 6 }, any()) }
        }

    @Test fun `replacement account clears old query and rendered targets despite reused workspace and list IDs`() =
        runTest {
            val controller = ListsPagingController(repositories, workspace, backgroundScope)
            runCurrent()
            controller.filter("Private query", true, ListGrouping.MANUAL)
            runCurrent()
            val old = requireNotNull(controller.state.value.session)
            val replacement = owner.copy(accountId = 2)
            owners.value = replacement
            runCurrent()
            assertEquals(
                replacement,
                controller.state.value.session
                    ?.owner,
            )
            assertNull(controller.window(ListPageTarget(old, 5)))
            controller.visible(old, listOf(5))
            runCurrent()
            coVerify(exactly = 0) { reads.cards(replacement, match { it.query == "Private query" }, any()) }
            coVerify(exactly = 1) { reads.cards(replacement, ListCardPageQuery(4), null) }
            coVerify(exactly = 0) { reads.items(any(), any(), any()) }
        }

    private fun card(id: Int) = ListCatalogItem(id, 4, "List $id", "", "#123456", "list", id, if (id == 5) 120 else 0, 0)

    @Test fun `explicit refresh preserves owned viewport anchor but filter replacement clears it`() =
        runTest {
            val controller = ListsPagingController(repositories, workspace, backgroundScope)
            runCurrent()
            val original = requireNotNull(controller.state.value.session)
            controller.visible(original, listOf(5))
            runCurrent()
            requireNotNull(controller.window(ListPageTarget(original, 5))).rememberItem(7)

            controller.refresh()
            runCurrent()
            val refreshed = requireNotNull(controller.state.value.session)
            assertNotEquals(original, refreshed)
            controller.visible(original, listOf(6))
            controller.visible(refreshed, listOf(5))
            runCurrent()
            coVerify(exactly = 1) { reads.items(owner, ListItemPageQuery(4, 5, anchorItemId = 7), null) }
            coVerify(exactly = 0) { reads.items(any(), match { it.listId == 6 }, any()) }

            controller.filter("Changed query", true, ListGrouping.MANUAL)
            runCurrent()
            controller.visible(requireNotNull(controller.state.value.session), listOf(5))
            runCurrent()
            coVerify(exactly = 1) { reads.items(owner, ListItemPageQuery(4, 5, query = "Changed query"), null) }
        }

    @Test fun `many visited lists evict only hidden windows and reopen at owned item anchor`() =
        runTest {
            coEvery { reads.cards(any(), any(), null) } returns
                Outcome.Success(ListCatalogPage(CollectionPage((1..30).map(::card), null, "cards", 30), matchedItemCount = 120))
            val controller = ListsPagingController(repositories, workspace, backgroundScope)
            runCurrent()
            val session = requireNotNull(controller.state.value.session)
            (1..30).forEach { listId ->
                controller.visible(session, listOf(1, listId))
                runCurrent()
                assertTrue(1 in controller.state.value.windows)
                assertTrue(listId in controller.state.value.windows)
                assertTrue(controller.state.value.windows.size <= 10)
            }
            assertNull(controller.window(ListPageTarget(session, 2)))
            controller.visible(session, listOf(2))
            runCurrent()
            coVerify(exactly = 1) { reads.items(owner, ListItemPageQuery(4, 2, anchorItemId = 7), null) }
            val replacement = owner.copy(accountId = 2)
            owners.value = replacement
            runCurrent()
            controller.visible(requireNotNull(controller.state.value.session), listOf(2))
            runCurrent()
            coVerify(exactly = 1) { reads.items(replacement, ListItemPageQuery(4, 2), null) }
            coVerify(exactly = 0) { reads.items(replacement, match { it.anchorItemId != null }, null) }
        }
}
