package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListItemPositionRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListTagReadRepository
import com.johnsontech.kanbantasker.core.domain.ListWriteRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ListCatalogItem
import com.johnsontech.kanbantasker.core.model.ListCatalogPage
import com.johnsontech.kanbantasker.core.model.ListItemPage
import com.johnsontech.kanbantasker.core.model.TaskListItem
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListPagedMutationsTest {
    private val owner = CollectionOwner("development", 1, 2, 3)
    private val owners = MutableStateFlow<CollectionOwner?>(owner)
    private val reads = mockk<ListReadRepository>()
    private val positions = mockk<ListItemPositionRepository>()
    private val tags = mockk<ListTagReadRepository>()
    private val writes = mockk<ListWriteRepository>()
    private val repositories = ListPagingRepositories(reads, positions, tags)

    init {
        every { reads.collectionOwner } returns owners
        coEvery { reads.cards(any(), any(), null) } returns
            Outcome.Success(
                ListCatalogPage(
                    CollectionPage(listOf(ListCatalogItem(5, 4, "List", "", "#123456", "list", 0, 1, 0)), null, "v1", 1),
                    matchedItemCount = 1,
                ),
            )
        coEvery { reads.items(any(), any(), null) } returns
            Outcome.Success(ListItemPage(CollectionPage(listOf(TaskListItem(7, 5, "One")), null, "v1", 1), 1, 0))
    }

    @Test fun `explicit completion is dispatched once with original page owner despite double click`() =
        runTest {
            val pages = ListsPagingController(repositories, MutableStateFlow(4), backgroundScope)
            val mutations = ListPagedMutations(writes, pages, backgroundScope)
            runCurrent()
            val target = ListPageTarget(requireNotNull(pages.state.value.session), 5)
            pages.visible(target.session, listOf(5))
            runCurrent()
            coEvery { writes.setCompleted(owner, 4, 5, 7, true) } returns Outcome.Success(TaskListItem(7, 5, "One", isCompleted = true))
            mutations.submit(target, ListPageMutation.CompleteItem(7, true))
            mutations.submit(target, ListPageMutation.CompleteItem(7, true))
            assertTrue(mutations.state.value.busy)
            runCurrent()
            coVerify(exactly = 1) { writes.setCompleted(owner, 4, 5, 7, true) }
            assertFalse(mutations.state.value.busy)
        }

    @Test fun `old rendered query cannot archive a reused list ID after query replacement`() =
        runTest {
            val pages = ListsPagingController(repositories, MutableStateFlow(4), backgroundScope)
            val mutations = ListPagedMutations(writes, pages, backgroundScope)
            runCurrent()
            val old = ListPageTarget(requireNotNull(pages.state.value.session), 5)
            pages.filter("New search", true, ListGrouping.MANUAL)
            runCurrent()
            mutations.submit(old, ListPageMutation.ArchiveList)
            runCurrent()
            coVerify(exactly = 0) { writes.archiveList(any(), any(), any()) }
        }

    @Test fun `late successful archive cannot publish completion or refresh replacement account`() =
        runTest {
            val pages = ListsPagingController(repositories, MutableStateFlow(4), backgroundScope)
            val mutations = ListPagedMutations(writes, pages, backgroundScope)
            runCurrent()
            val target = ListPageTarget(requireNotNull(pages.state.value.session), 5)
            val pending = CompletableDeferred<Outcome<Unit>>()
            coEvery { writes.archiveList(owner, 4, 5) } coAnswers { pending.await() }
            mutations.submit(target, ListPageMutation.ArchiveList)
            runCurrent()
            owners.value = owner.copy(accountId = 2)
            runCurrent()
            val replacement = pages.state.value.session
            pending.complete(Outcome.Success(Unit))
            runCurrent()
            assertEquals(replacement, pages.state.value.session)
            assertEquals(0L, mutations.state.value.archivedListVersion)
            assertFalse(mutations.state.value.busy)
        }

    @Test fun `unknown mutation failure surfaces once and does not invent success or retry`() =
        runTest {
            val pages = ListsPagingController(repositories, MutableStateFlow(4), backgroundScope)
            val mutations = ListPagedMutations(writes, pages, backgroundScope)
            runCurrent()
            val target = ListPageTarget(requireNotNull(pages.state.value.session), 5)
            coEvery { writes.archiveList(owner, 4, 5) } returns Outcome.Failure(AppError.Network("Response lost"))
            mutations.submit(target, ListPageMutation.ArchiveList)
            runCurrent()
            assertTrue(mutations.state.value.error is AppError.Network)
            assertEquals(0L, mutations.state.value.archivedListVersion)
            coVerify(exactly = 1) { writes.archiveList(any(), any(), any()) }
        }
}
