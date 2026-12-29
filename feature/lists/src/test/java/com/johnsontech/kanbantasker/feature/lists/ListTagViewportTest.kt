package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListTagReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.ListTagGroup
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.ListTagGroupPage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListTagViewportTest {
    private val owner = CollectionOwner("development", 1, 2, 3)
    private val query = ListItemPageQuery(4, 5)
    private val owners = MutableStateFlow<CollectionOwner?>(owner)
    private val reads = mockk<ListReadRepository>()
    private val tags = mockk<ListTagReadRepository>()

    init {
        every { reads.collectionOwner } returns owners
    }

    @Test fun `same revision ordinal restores newly issued handle without label or token matching`() =
        runTest {
            val first = group("first", "Shared label")
            val selected = group("old", "Shared label")
            val renewed = group("renewed", "Changed presentation")
            coEvery { tags.groups(owner, query, "page-two") } returns result(listOf(first, renewed))
            val checkpoint = ListTagViewport(owner, query, "v1", "page-two", 1, ListTagViewportCounts(90, 100, 120))
            val paging = ListTagPaging(tags, reads, backgroundScope)
            paging.open(owner, query, checkpoint)
            runCurrent()
            assertEquals(renewed.key, paging.state.value.restoredGroup)
            assertEquals(90, paging.state.value.groupCount)
            assertEquals(100, paging.state.value.uniqueItemCount)
            assertEquals(120, paging.state.value.membershipCount)
            assertTrue(paging.state.value.isContinuationWindow)
            assertTrue(
                selected.key !in
                    paging.state.value.groups
                        .map { it.key },
            )
            coVerify(exactly = 0) { tags.groups(any(), any(), null) }
            coVerify(exactly = 0) { tags.items(any(), any(), any(), any()) }
        }

    @Test fun `changed revision and missing ordinal cannot restore another group`() =
        runTest {
            val checkpoint = ListTagViewport(owner, query, "v1", "page-two", 1, ListTagViewportCounts(90, 100, 120))
            val paging = ListTagPaging(tags, reads, backgroundScope)
            coEvery { tags.groups(owner, query, "page-two") } returns result(listOf(group("a"), group("b")), "v2")
            paging.open(owner, query, checkpoint)
            runCurrent()
            assertNull(paging.state.value.restoredGroup)
            assertTrue(paging.state.value.refreshRequired)
            assertTrue(
                paging.state.value.groups
                    .isEmpty(),
            )
            coEvery { tags.groups(owner, query, "page-two") } returns result(listOf(group("a")))
            paging.open(owner, query, checkpoint)
            runCurrent()
            assertNull(paging.state.value.restoredGroup)
            assertTrue(paging.state.value.refreshRequired)
        }

    @Test fun `expired cursor requires explicit refresh and does not repeat restoration`() =
        runTest {
            val checkpoint = ListTagViewport(owner, query, "v1", "expired", 0, ListTagViewportCounts(90, 100, 120))
            coEvery { tags.groups(owner, query, "expired") } returns Outcome.Failure(AppError.Validation("Cursor expired"))
            coEvery { tags.groups(owner, query, null) } returns result(listOf(group("fresh")))
            val paging = ListTagPaging(tags, reads, backgroundScope)
            paging.open(owner, query, checkpoint)
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            paging.more()
            runCurrent()
            coVerify(exactly = 1) { tags.groups(any(), any(), any()) }
            paging.refresh()
            runCurrent()
            assertEquals(
                "fresh",
                (
                    paging.state.value.groups
                        .single()
                        .key as ListTagGroupKey.Protected
                ).handle,
            )
            assertNull(paging.state.value.restoredGroup)
            coVerify(exactly = 1) { tags.groups(owner, query, null) }
        }

    @Test fun `owner or query replacement discards checkpoint before dispatch`() =
        runTest {
            val checkpoint = ListTagViewport(owner, query, "v1", "old-cursor", 0, ListTagViewportCounts(90, 100, 120))
            val replacement = owner.copy(sessionGeneration = 10)
            owners.value = replacement
            coEvery { tags.groups(any(), any(), null) } returns result(listOf(group("fresh")))
            val paging = ListTagPaging(tags, reads, backgroundScope)
            paging.open(replacement, query, checkpoint)
            runCurrent()
            paging.open(replacement, query.copy(query = "new query"), checkpoint)
            runCurrent()
            coVerify(exactly = 0) { tags.groups(any(), any(), "old-cursor") }
            assertNull(paging.state.value.restoredGroup)
        }

    @Test fun `expired protected seek renews the header window once without replaying the handle`() =
        runTest {
            val saved = group("expired", "Saved")
            val checkpoint =
                ListTagViewport(owner, query, "v1", null, 0, ListTagViewportCounts(90, 100, 120)).also {
                    it.groupKey = saved.key
                }
            coEvery { tags.groups(owner, query, null, match { it.anchor != null }) } returns
                Outcome.Failure(AppError.Validation("Expired", code = "paging_cursor_invalid"))
            coEvery { tags.groups(owner, query, null) } returns result(listOf(group("fresh")))
            val paging = ListTagPaging(tags, reads, backgroundScope)
            paging.open(owner, query, checkpoint)
            runCurrent()

            assertEquals(
                "fresh",
                (
                    paging.state.value.groups
                        .single()
                        .key as ListTagGroupKey.Protected
                ).handle,
            )
            assertNull(paging.state.value.restoredGroup)
            coVerify(exactly = 1) { tags.groups(owner, query, null, match { it.anchor != null }) }
            coVerify(exactly = 1) { tags.groups(owner, query, null) }
        }

    private fun group(
        handle: String,
        label: String = "Tag",
    ) = ListTagGroup(ListTagGroupKey.Protected(handle), false, label, 1)

    private fun result(
        groups: List<ListTagGroup>,
        revision: String = "v1",
    ) = Outcome.Success(ListTagGroupPage(CollectionPage(groups, null, revision, null), null, null))
}
