package com.johnsontech.kanbantasker.feature.lists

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
import com.johnsontech.kanbantasker.core.model.ListTagGroupSeek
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
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListVisibleWindowTest {
    private val owner = CollectionOwner("development", 1, 2, 3)
    private val reads = mockk<ListReadRepository>()
    private val tags = mockk<ListTagReadRepository>()
    private val positions = mockk<ListItemPositionRepository>()
    private val repositories = ListPagingRepositories(reads, positions, tags)
    private val query = ListItemPageQuery(4, 5)
    private val first = ListTagGroup(ListTagGroupKey.Protected("first"), false, "First", 2)
    private val second = ListTagGroup(ListTagGroupKey.Protected("second"), false, "Second", 3)

    init {
        every { reads.collectionOwner } returns MutableStateFlow<CollectionOwner?>(owner)
        coEvery { tags.groups(owner, query, null) } returns
            Outcome.Success(ListTagGroupPage(CollectionPage(listOf(first, second), null, "v1", 2), 4, 5))
    }

    @Test fun `first group opens automatically while other groups wait for expansion`() =
        runTest {
            coEvery { tags.items(owner, query, first.key, null) } returns
                Outcome.Success(CollectionPage(listOf(TaskListItem(7, 5, "One")), "next", "v1", 2))
            val window = ListVisibleWindow(repositories, owner, query, ListGrouping.TAG, backgroundScope)
            runCurrent()
            coVerify(exactly = 1) { tags.items(any(), any(), any(), any()) }
            runCurrent()
            assertEquals(
                2,
                window.state.value.groupItems[first.key]
                    ?.totalCount,
            )
            coVerify(exactly = 0) { tags.items(any(), any(), second.key, any()) }
            window.close()
        }

    @Test fun `overlapping headers renew the expanded source and viewport handle`() =
        runTest {
            val renewed = first.copy(key = ListTagGroupKey.Protected("renewed-first", "first"))
            val handles = mutableListOf<String>()
            coEvery { tags.groups(owner, query, null, any()) } returns
                Outcome.Success(ListTagGroupPage(CollectionPage(listOf(first), "headers", "v1", 2), 4, 5))
            coEvery { tags.groups(owner, query, "headers", any()) } returns
                Outcome.Success(ListTagGroupPage(CollectionPage(listOf(renewed, second), null, "v1", null), null, null))
            coEvery { tags.items(owner, any(), any(), any()) } answers {
                handles += (thirdArg<ListTagGroupKey>() as ListTagGroupKey.Protected).handle
                val cursor = arg<String?>(3)
                val itemId = if (cursor == null) 7 else 8
                Outcome.Success(
                    CollectionPage(
                        listOf(TaskListItem(itemId, 5, "Item")),
                        if (cursor == null) "items" else null,
                        "v1",
                        2,
                    ),
                )
            }
            val window = ListVisibleWindow(repositories, owner, query, ListGrouping.TAG, backgroundScope)
            runCurrent()
            window.rememberGroup(first.key)

            window.more()
            runCurrent()
            window.more(first.key)
            runCurrent()

            assertEquals(listOf("first", "renewed-first"), handles)
            assertEquals(
                "renewed-first",
                (
                    window.state.value.tags!!
                        .groups
                        .first()
                        .key as ListTagGroupKey.Protected
                ).handle,
            )
            assertEquals("renewed-first", (window.tagViewport!!.header.groupKey as ListTagGroupKey.Protected).handle)
            window.close()
        }

    @Test fun `ninth expansion requires closing a group without silently collapsing visible content`() =
        runTest {
            val groups = (1..9).map { ListTagGroup(ListTagGroupKey.Protected("group-$it"), false, "Tag $it", 1) }
            coEvery { tags.groups(owner, query, null) } returns
                Outcome.Success(ListTagGroupPage(CollectionPage(groups, null, "v1", 9), 9, 9))
            coEvery { tags.items(owner, query, any(), null) } returns
                Outcome.Success(CollectionPage(listOf(TaskListItem(7, 5, "One")), null, "v1", 1))
            val window = ListVisibleWindow(repositories, owner, query, ListGrouping.TAG, backgroundScope)
            runCurrent()
            groups.drop(1).forEach {
                window.toggleGroup(it.key)
                runCurrent()
            }
            assertEquals(8, window.state.value.groupItems.size)
            assertTrue(window.state.value.expansionLimitReached)
            coVerify(exactly = 0) { tags.items(owner, query, groups.last().key, null) }
            window.toggleGroup(groups.first().key)
            window.toggleGroup(groups.last().key)
            runCurrent()
            assertEquals(8, window.state.value.groupItems.size)
            assertTrue(groups.last().key in window.state.value.groupItems)
            coVerify(exactly = 1) { tags.items(owner, query, groups.last().key, null) }
            window.close()
        }

    @Test fun `collapsed group cannot publish a late response or restart its item window`() =
        runTest {
            val pending = CompletableDeferred<Outcome<CollectionPage<TaskListItem>>>()
            coEvery { tags.items(owner, query, first.key, null) } coAnswers { withContext(NonCancellable) { pending.await() } }
            val window = ListVisibleWindow(repositories, owner, query, ListGrouping.TAG, backgroundScope)
            runCurrent()
            window.toggleGroup(first.key)
            pending.complete(Outcome.Success(CollectionPage(listOf(TaskListItem(7, 5, "Late")), null, "v1", 1)))
            runCurrent()
            assertTrue(
                window.state.value.groupItems
                    .isEmpty(),
            )
            window.more(first.key)
            runCurrent()
            coVerify(exactly = 1) { tags.items(any(), any(), any(), any()) }
            window.close()
        }

    @Test fun `refreshing group headers removes previous handles and expanded item windows`() =
        runTest {
            coEvery { tags.items(owner, query, first.key, null) } returns
                Outcome.Success(CollectionPage(listOf(TaskListItem(7, 5, "One")), null, "v1", 1))
            val window = ListVisibleWindow(repositories, owner, query, ListGrouping.TAG, backgroundScope)
            runCurrent()
            coEvery { tags.groups(owner, query, null, any()) } returns
                Outcome.Success(ListTagGroupPage(CollectionPage(listOf(second), null, "v2", 1), 3, 3))
            window.refreshGroups()
            runCurrent()
            assertTrue(
                window.state.value.groupItems
                    .isEmpty(),
            )
            window.toggleGroup(first.key)
            runCurrent()
            assertTrue(
                window.state.value.groupItems
                    .isEmpty(),
            )
            coVerify(exactly = 1) { tags.items(any(), any(), first.key, any()) }
            window.close()
        }

    @Test fun `recreated window restores authorized item page with newly issued group handle`() =
        runTest {
            coEvery { tags.items(owner, query, first.key, null) } returns
                Outcome.Success(CollectionPage(listOf(TaskListItem(7, 5, "One")), "item-next", "v1", 2))
            coEvery { tags.items(owner, query, first.key, "item-next") } returns
                Outcome.Success(CollectionPage(listOf(TaskListItem(8, 5, "Two")), null, "v1", null))
            val original = ListVisibleWindow(repositories, owner, query, ListGrouping.TAG, backgroundScope)
            runCurrent()
            original.more(first.key)
            runCurrent()
            original.rememberItem(8, first.key)
            val checkpoint = requireNotNull(original.tagViewport)
            original.close()

            val renewed = first.copy(key = ListTagGroupKey.Protected("renewed-first", "first"))
            coEvery { tags.groups(owner, query, null, ListTagGroupSeek(anchor = first.key as ListTagGroupKey.Protected)) } returns
                Outcome.Success(ListTagGroupPage(CollectionPage(listOf(renewed, second), null, "v1", 2), 4, 5))
            coEvery { tags.items(owner, query.copy(anchorItemId = 8), renewed.key, null) } returns
                Outcome.Success(CollectionPage(listOf(TaskListItem(8, 5, "Two")), null, "v1", null))
            val restored = ListVisibleWindow(repositories, owner, query, ListGrouping.TAG, backgroundScope, checkpoint)
            runCurrent()
            val items = requireNotNull(restored.state.value.groupItems[renewed.key])
            assertEquals(listOf(8), items.items.map { it.id })
            assertEquals(8, items.restoredItemId)
            assertEquals(2, items.totalCount)
            coVerify(exactly = 0) {
                tags.items(owner, query, match { it is ListTagGroupKey.Protected && it.handle == "renewed-first" }, null)
            }
            coVerify(exactly = 1) { tags.items(owner, query.copy(anchorItemId = 8), renewed.key, null) }
            coVerify(exactly = 0) {
                tags.items(owner, any(), match { it is ListTagGroupKey.Protected && it.handle == "renewed-first" }, "item-next")
            }
            restored.close()
        }
}
