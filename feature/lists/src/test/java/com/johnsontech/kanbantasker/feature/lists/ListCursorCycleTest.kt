package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListItemPositionRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListTagReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ListCatalogItem
import com.johnsontech.kanbantasker.core.model.ListCatalogPage
import com.johnsontech.kanbantasker.core.model.ListItemPage
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.ListTagGroup
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.ListTagGroupPage
import com.johnsontech.kanbantasker.core.model.TaskListItem
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNotNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListCursorCycleTest {
    private val owner = CollectionOwner("development", 1, 2, 3)
    private val reads = mockk<ListReadRepository>()
    private val positions = mockk<ListItemPositionRepository>()
    private val tags = mockk<ListTagReadRepository>()
    private val query = ListItemPageQuery(4, 5)

    init {
        every { reads.collectionOwner } returns MutableStateFlow(owner)
    }

    @Test fun `cards reject a cursor cycle after its rows have been trimmed`() =
        runTest {
            coEvery { reads.cards(owner, any(), any()) } answers {
                Outcome.Success(
                    ListCatalogPage(cycle(thirdArg()).map(::card)),
                )
            }
            val paging = ListCardPaging(reads, MutableStateFlow(4), backgroundScope) {}.also { it.scopeObservation.start() }
            runCurrent()

            repeat(12) {
                paging.rememberViewport(
                    paging.state.value.items
                        .last()
                        .id,
                )
                paging.more()
                runCurrent()
            }

            assertNotNull(paging.state.value.error)
        }

    @Test fun `items reject a cursor cycle after its rows have been trimmed`() =
        runTest {
            coEvery { reads.items(owner, any(), any()) } answers {
                Outcome.Success(ListItemPage(cycle(thirdArg()).map { TaskListItem(it, 5, "Item $it") }))
            }
            val paging = ListItemPaging(reads, positions, backgroundScope)
            paging.open(owner, query)
            runCurrent()

            repeat(12) {
                paging.rememberViewport(
                    paging.state.value.items
                        .last()
                        .id,
                )
                paging.more()
                runCurrent()
            }

            assertNotNull(paging.state.value.error)
            paging.close()
        }

    @Test fun `tag headers reject a cursor cycle after its rows have been trimmed`() =
        runTest {
            coEvery { tags.groups(owner, query, any(), any()) } answers {
                val groups = cycle(thirdArg()).map { ListTagGroup(ListTagGroupKey.Protected("group-$it"), false, "Tag $it", 1) }
                Outcome.Success(ListTagGroupPage(groups, 250, 250))
            }
            val paging = ListTagPaging(tags, reads, backgroundScope)
            paging.open(owner, query)
            runCurrent()

            repeat(12) {
                paging.rememberViewport(
                    paging.state.value.groups
                        .last()
                        .key,
                )
                paging.more()
                runCurrent()
            }

            assertNotNull(paging.state.value.error)
            paging.close()
        }

    private fun cycle(cursor: String?): CollectionPage<Int> {
        val index = cursor?.toInt() ?: 0
        val start = index * 50 + 1
        return CollectionPage((start until start + 50).toList(), ((index + 1) % 5).toString(), "v1", 250)
    }

    private fun <T> CollectionPage<Int>.map(transform: (Int) -> T) =
        CollectionPage(items.map(transform), nextCursor, collectionVersion, totalCount)

    private fun card(id: Int) = ListCatalogItem(id, 4, "List $id", "", "#123456", "list", id, 0, 0)
}
