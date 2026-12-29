package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListItemPositionRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ListItemMove
import com.johnsontech.kanbantasker.core.model.ListItemPage
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.TaskListItem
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
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListItemPagingTest {
    private val owner = CollectionOwner("development", 1, 2, 3)
    private val owners = MutableStateFlow<CollectionOwner?>(owner)
    private val reader = mockk<ListReadRepository>()
    private val positions = mockk<ListItemPositionRepository>()
    private val query = ListItemPageQuery(4, 5)

    init {
        every { reader.collectionOwner } returns owners
    }

    @Test fun `explicit continuation preserves server order totals and deduplicates overlap`() =
        runTest {
            coEvery { reader.items(owner, query, null) } returns page(listOf(7, 9), "next")
            coEvery { reader.items(owner, query, "next") } returns
                page(
                    listOf(9, 12),
                    null,
                ).let { Outcome.Success(it.value.copy(page = it.value.page.copy(totalCount = null), openCount = null)) }
            val paging = ListItemPaging(reader, positions, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            assertEquals(
                listOf(7, 9),
                paging.state.value.items
                    .map { it.id },
            )
            assertEquals(120, paging.state.value.totalCount)
            paging.more()
            runCurrent()
            assertEquals(
                listOf(7, 9, 12),
                paging.state.value.items
                    .map { it.id },
            )
            assertEquals(120, paging.state.value.totalCount)
            assertFalse(paging.state.value.hasMore)
        }

    @Test fun `query replacement cannot publish a delayed old response`() =
        runTest {
            val pending = CompletableDeferred<Outcome<ListItemPage>>()
            coEvery { reader.items(owner, query, null) } coAnswers { withContext(NonCancellable) { pending.await() } }
            val searched = query.copy(query = "far away")
            coEvery { reader.items(owner, searched, null) } returns page(listOf(900), null)
            val paging = ListItemPaging(reader, positions, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            paging.open(owner, searched)
            runCurrent()
            pending.complete(page(listOf(1), null))
            runCurrent()
            assertEquals(
                listOf(900),
                paging.state.value.items
                    .map { it.id },
            )
        }

    @Test fun `same account generation and closing reader fence ignored cancellation`() =
        runTest {
            val pending = CompletableDeferred<Outcome<ListItemPage>>()
            coEvery { reader.items(owner, query, null) } coAnswers { withContext(NonCancellable) { pending.await() } }
            val paging = ListItemPaging(reader, positions, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            owners.value = owner.copy(sessionGeneration = 3)
            runCurrent()
            pending.complete(page(listOf(1), null))
            runCurrent()
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            assertFalse(paging.state.value.loading)
            coEvery { reader.items(owner, query, null) } returns page(listOf(2), null)
            paging.open(requireNotNull(owners.value), query)
            paging.close()
            runCurrent()
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
        }

    @Test fun `stale collection refreshes once at owned viewport then requires explicit recovery`() =
        runTest {
            val stale = Outcome.Failure(AppError.Conflict("Changed", code = "paging_collection_changed"))
            coEvery { reader.items(owner, query, null) } returns page(listOf(7), "next")
            coEvery { reader.items(owner, query, "next") } returns stale
            val anchored = query.copy(anchorItemId = 7)
            coEvery { reader.items(owner, anchored, null) } returns page(listOf(7, 8), "new", "v2")
            coEvery { reader.items(owner, anchored, "new") } returns stale
            val paging = ListItemPaging(reader, positions, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            paging.rememberViewport(7)
            paging.more()
            runCurrent()
            assertEquals(
                listOf(7, 8),
                paging.state.value.items
                    .map { it.id },
            )
            paging.more()
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            paging.more()
            runCurrent()
            coVerify(exactly = 1) { reader.items(owner, anchored, null) }
            coVerify(exactly = 1) { reader.items(owner, anchored, "new") }
        }

    @Test fun `repeated cursor is a terminal page conflict instead of a loop`() =
        runTest {
            coEvery { reader.items(owner, query, any()) } returns page(listOf(7), "same")
            val paging = ListItemPaging(reader, positions, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            paging.more()
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            assertEquals(
                listOf(7),
                paging.state.value.items
                    .map { it.id },
            )
        }

    @Test fun `permission removal clears loaded rows and disallows continuation`() =
        runTest {
            coEvery { reader.items(owner, query, null) } returns page(listOf(7), "next")
            coEvery { reader.items(owner, query, "next") } returns Outcome.Failure(AppError.Access("Removed"))
            val paging = ListItemPaging(reader, positions, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            paging.more()
            runCurrent()
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            assertFalse(paging.state.value.hasMore)
            assertTrue(paging.state.value.error is AppError.Access)
        }

    @Test fun `last loaded item can move beyond page using original owner revision and direction`() =
        runTest {
            coEvery { reader.items(owner, query, null) } returns page(listOf(49, 50), "next")
            coEvery { positions.step(owner, ListItemMove(4, 5, 50, 1, "v1")) } returns Outcome.Success(Unit)
            val paging = ListItemPaging(reader, positions, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            paging.move(50, 1)
            runCurrent()
            coVerify(exactly = 1) { positions.step(owner, ListItemMove(4, 5, 50, 1, "v1")) }
            coVerify(exactly = 2) { reader.items(owner, query, null) }
            assertFalse(paging.state.value.moving)
        }

    @Test fun `stale move failure never automatically retries the mutation`() =
        runTest {
            coEvery { reader.items(owner, query, null) } returns page(listOf(50), "next")
            coEvery { positions.step(owner, ListItemMove(4, 5, 50, 1, "v1")) } returns
                Outcome.Failure(AppError.Conflict("Changed", code = "paging_collection_changed"))
            val paging = ListItemPaging(reader, positions, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            paging.move(50, 1)
            runCurrent()
            paging.move(50, 1)
            runCurrent()
            coVerify(exactly = 1) { positions.step(any(), any()) }
            assertTrue(paging.state.value.refreshRequired)
            assertFalse(paging.state.value.moving)
        }

    @Test fun `deleted refresh anchor retries a fresh owned window once instead of stranding the list`() =
        runTest {
            coEvery { reader.items(owner, query, null) } returns page(listOf(7), null)
            coEvery { reader.items(owner, query.copy(anchorItemId = 7), null) } returns Outcome.Failure(AppError.NotFound())
            val paging = ListItemPaging(reader, positions, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            paging.rememberViewport(7)
            coEvery { reader.items(owner, query, null) } returns page(listOf(9), null, "v2")
            paging.refresh()
            runCurrent()

            assertEquals(
                listOf(9),
                paging.state.value.items
                    .map { it.id },
            )
            assertFalse(paging.state.value.refreshRequired)
            coVerify(exactly = 1) { reader.items(owner, query.copy(anchorItemId = 7), null) }
        }

    @Test fun `network failure stops repeated automatic edge reads until explicit retry`() =
        runTest {
            coEvery { reader.items(owner, query, null) } returns page(listOf(7), "next")
            coEvery { reader.items(owner, query, "next") } returns Outcome.Failure(AppError.Network("offline"))
            val paging = ListItemPaging(reader, positions, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            paging.more()
            runCurrent()
            repeat(3) {
                paging.more()
                paging.earlier()
            }
            runCurrent()

            assertEquals(
                listOf(7),
                paging.state.value.items
                    .map { it.id },
            )
            assertTrue(paging.state.value.error is AppError.Network)
            coVerify(exactly = 1) { reader.items(owner, query, "next") }
        }

    private fun item(id: Int) = TaskListItem(id, 5, "Item $id")

    private fun page(
        ids: List<Int>,
        cursor: String?,
        revision: String = "v1",
    ) = Outcome.Success(
        ListItemPage(CollectionPage(ids.map(::item), cursor, revision, 120), 100, 20),
    )
}
