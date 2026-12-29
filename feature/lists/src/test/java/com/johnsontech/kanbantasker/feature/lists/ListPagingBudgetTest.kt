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
import com.johnsontech.kanbantasker.core.model.ListItemPageOrder
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.ListTagGroup
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.ListTagGroupPage
import com.johnsontech.kanbantasker.core.model.ListTagGroupSeek
import com.johnsontech.kanbantasker.core.model.TaskListItem
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListPagingBudgetTest {
    private val owner = CollectionOwner("development", 1, 2, 3)
    private val reads = mockk<ListReadRepository>()
    private val positions = mockk<ListItemPositionRepository>()
    private val tags = mockk<ListTagReadRepository>()
    private val query = ListItemPageQuery(4, 5)

    init {
        every { reads.collectionOwner } returns MutableStateFlow(owner)
    }

    @Test fun `cards retain two hundred rows and recover earlier and later batches without resetting`() =
        runTest {
            coEvery { reads.cards(owner, any(), any()) } answers {
                val selected = secondArg<ListCardPageQuery>()
                val page = ids(selected.anchorListId, selected.beforeListId, thirdArg())
                Outcome.Success(ListCatalogPage(page.map(::card), matchedItemCount = 900, isAnchoredWindow = selected.anchorListId != null))
            }
            val paging = ListCardPaging(reads, MutableStateFlow(4), backgroundScope) {}.also { it.scopeObservation.start() }
            runCurrent()
            repeat(5) {
                paging.rememberViewport(
                    paging.state.value.items
                        .last()
                        .id,
                )
                paging.more()
                runCurrent()
                assertTrue(paging.state.value.items.size <= 200)
            }
            assertEquals(
                (101..300).toList(),
                paging.state.value.items
                    .map { it.id },
            )
            paging.rememberViewport(101)
            paging.earlier()
            runCurrent()
            assertEquals(
                (51..250).toList(),
                paging.state.value.items
                    .map { it.id },
            )
            paging.rememberViewport(250)
            paging.more()
            runCurrent()
            assertEquals(
                (100..299).toList(),
                paging.state.value.items
                    .map { it.id },
            )
            assertEquals(500, paging.state.value.totalCount)
            assertEquals(900, paging.state.value.matchedItemCount)
            assertTrue(paging.state.value.hasEarlier)
            assertFalse(paging.state.value.windowLimitReached)
        }

    @Test fun `manual and due items traverse both directions with bounded retention and unchanged totals`() =
        runTest {
            coEvery { reads.items(owner, any(), any()) } answers {
                val selected = secondArg<ListItemPageQuery>()
                val page = ids(selected.anchorItemId, selected.beforeItemId, thirdArg())
                Outcome.Success(ListItemPage(page.map { TaskListItem(it, 5, "Item $it") }, 400, 100, selected.anchorItemId != null))
            }
            for (order in ListItemPageOrder.entries) {
                val paging = ListItemPaging(reads, positions, backgroundScope)
                paging.open(owner, query.copy(order = order))
                runCurrent()
                repeat(5) {
                    paging.rememberViewport(
                        paging.state.value.items
                            .last()
                            .id,
                    )
                    paging.more()
                    runCurrent()
                    assertTrue(paging.state.value.items.size <= 200)
                }
                assertEquals(
                    (101..300).toList(),
                    paging.state.value.items
                        .map { it.id },
                )
                paging.rememberViewport(101)
                paging.earlier()
                runCurrent()
                assertEquals(
                    (51..250).toList(),
                    paging.state.value.items
                        .map { it.id },
                )
                assertEquals(500, paging.state.value.totalCount)
                assertEquals(400, paging.state.value.openCount)
                assertEquals(100, paging.state.value.completedCount)
                assertTrue(paging.state.value.hasMore)
                paging.close()
            }
        }

    @Test fun `tag headers retain stable identities across renewed handles and reverse batches`() =
        runTest {
            coEvery { tags.groups(owner, query, any(), any()) } answers {
                val seek = arg<ListTagGroupSeek>(3)
                val page = ids(seek.anchor?.identity?.toInt(), seek.before?.identity?.toInt(), thirdArg())
                Outcome.Success(ListTagGroupPage(page.map(::group), 800, 1_200))
            }
            val paging = ListTagPaging(tags, reads, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            repeat(5) {
                paging.rememberViewport(
                    paging.state.value.groups
                        .last()
                        .key,
                )
                paging.more()
                runCurrent()
                assertTrue(paging.state.value.groups.size <= 200)
            }
            assertEquals(
                (101..300).map(Int::toString),
                paging.state.value.groups
                    .map { (it.key as ListTagGroupKey.Protected).identity },
            )
            paging.rememberViewport(
                paging.state.value.groups
                    .first()
                    .key,
            )
            paging.earlier()
            runCurrent()
            assertEquals(
                (51..250).map(Int::toString),
                paging.state.value.groups
                    .map { (it.key as ListTagGroupKey.Protected).identity },
            )
            assertEquals(500, paging.state.value.groupCount)
            assertEquals(800, paging.state.value.uniqueItemCount)
            assertEquals(1_200, paging.state.value.membershipCount)
            assertTrue(paging.state.value.hasMore)
        }

    @Test fun `complete legacy results are not truncated into inaccessible rows`() =
        runTest {
            coEvery { reads.items(owner, query, null) } returns
                Outcome.Success(ListItemPage(CollectionPage((1..250).map { TaskListItem(it, 5, "Item $it") }, null, "legacy", 250), 250, 0))
            val paging = ListItemPaging(reads, positions, backgroundScope)
            paging.open(owner, query)
            runCurrent()
            assertEquals(250, paging.state.value.items.size)
            assertFalse(paging.state.value.hasMore)
        }

    private fun ids(
        anchor: Int?,
        before: Int?,
        cursor: String?,
    ): CollectionPage<Int> {
        val rows =
            when {
                before != null -> (1 until before).toList().takeLast(50)
                else -> (cursor?.toInt() ?: anchor ?: 1).rangeTo(500).take(50)
            }
        val next = if (before != null) rows.firstOrNull()?.takeIf { it > 1 } else rows.lastOrNull()?.takeIf { it < 500 }?.plus(1)

        return CollectionPage(rows, next?.toString(), "v1", 500)
    }

    private fun <T> CollectionPage<Int>.map(transform: (Int) -> T) =
        CollectionPage(items.map(transform), nextCursor, collectionVersion, totalCount)

    private fun card(id: Int) = ListCatalogItem(id, 4, "List $id", "", "#123456", "list", id, 0, 0)

    private fun group(id: Int) = ListTagGroup(ListTagGroupKey.Protected("renewed-$id", "$id"), false, "Tag $id", 1)
}
