package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListItemPositionRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListTagReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.ListTagGroup
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.ListTagGroupPage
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListTagPagingTest {
    private val owner = CollectionOwner("development", 1, 2, 3)
    private val owners = MutableStateFlow<CollectionOwner?>(owner)
    private val reads = mockk<ListReadRepository>()
    private val tags = mockk<ListTagReadRepository>()
    private val positions = mockk<ListItemPositionRepository>()
    private val query = ListItemPageQuery(4, 5)
    private val named = ListTagGroup(ListTagGroupKey.Protected("named"), false, "Untagged", 9)
    private val untagged = ListTagGroup(ListTagGroupKey.Protected("empty"), true, "", 1)

    init {
        every { reads.collectionOwner } returns owners
    }

    @Test fun `headers retain separate counts and typed identity without eagerly requesting items`() =
        runTest {
            coEvery { tags.groups(owner, query, null) } returns page(listOf(named), "next")
            coEvery { tags.groups(owner, query, "next") } returns page(listOf(untagged), null, first = false)
            val paging = ListTagPaging(tags, reads, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            assertEquals(8, paging.state.value.uniqueItemCount)
            assertEquals(10, paging.state.value.membershipCount)
            assertEquals(2, paging.state.value.groupCount)
            paging.more()
            runCurrent()
            assertEquals(listOf(named, untagged), paging.state.value.groups)
            assertEquals(8, paging.state.value.uniqueItemCount)
            coVerify(exactly = 0) { tags.items(any(), any(), any(), any()) }
        }

    @Test fun `changed group revision refreshes once then presents explicit recovery`() =
        runTest {
            coEvery { tags.groups(owner, query, null) } returnsMany
                listOf(
                    page(listOf(named), "next"),
                    Outcome.Failure(AppError.Conflict("Changed", "paging_collection_changed")),
                )
            coEvery { tags.groups(owner, query, "next") } returns Outcome.Failure(AppError.Conflict("Changed", "paging_collection_changed"))
            val paging = ListTagPaging(tags, reads, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            paging.more()
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            assertTrue(
                paging.state.value.groups
                    .isEmpty(),
            )
            paging.more()
            runCurrent()
            coVerify(exactly = 3) { tags.groups(any(), any(), any()) }
        }

    @Test fun `same account replacement rejects late group result despite ignored cancellation`() =
        runTest {
            val pending = CompletableDeferred<Outcome<ListTagGroupPage>>()
            coEvery { tags.groups(owner, query, null) } coAnswers { withContext(NonCancellable) { pending.await() } }
            val paging = ListTagPaging(tags, reads, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            owners.value = owner.copy(sessionGeneration = 7)
            runCurrent()
            pending.complete(page(listOf(named), null))
            runCurrent()
            assertTrue(
                paging.state.value.groups
                    .isEmpty(),
            )
            assertFalse(paging.state.value.loading)
        }

    @Test fun `repeated cursor stops traversal and permission removal clears group handles`() =
        runTest {
            coEvery { tags.groups(owner, query, null) } returns page(listOf(named), "repeat")
            coEvery { tags.groups(owner, query, "repeat") } returns page(listOf(untagged), "repeat", first = false)
            val paging = ListTagPaging(tags, reads, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            paging.more()
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            coEvery { tags.groups(owner, query, null, any()) } returns Outcome.Failure(AppError.Access("Removed"))
            paging.refresh()
            runCurrent()
            assertTrue(
                paging.state.value.groups
                    .isEmpty(),
            )
            assertNull(paging.state.value.uniqueItemCount)
        }

    @Test fun `group item windows use only their own totals and cannot reorder or replay stale handles`() =
        runTest {
            coEvery { tags.items(owner, query, named.key, null) } returns
                Outcome.Success(CollectionPage(listOf(TaskListItem(8, 5, "Tagged")), "items-next", "v1", 9))
            coEvery { tags.items(owner, query, named.key, "items-next") } returns
                Outcome.Failure(AppError.Conflict("Changed", "paging_collection_changed"))
            val paging = ListItemPaging(reads, positions, backgroundScope, ListTagItemSource(tags, named.key))
            paging.open(owner, query)
            runCurrent()
            assertEquals(9, paging.state.value.totalCount)
            assertNull(paging.state.value.openCount)
            paging.move(8, 1)
            paging.more()
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            coVerify(exactly = 2) { tags.items(any(), any(), any(), any()) }
            coVerify(exactly = 0) { positions.step(any(), any()) }
            coVerify(exactly = 0) { reads.items(any(), any(), any()) }
        }

    private fun page(
        groups: List<ListTagGroup>,
        cursor: String?,
        first: Boolean = true,
    ) = Outcome.Success(
        ListTagGroupPage(CollectionPage(groups, cursor, "v1", if (first) 2 else null), if (first) 8 else null, if (first) 10 else null),
    )
}
