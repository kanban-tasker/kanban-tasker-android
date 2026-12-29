package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListItemPositionRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListTagReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.TaskListItem
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListItemViewportTest {
    private val owner = CollectionOwner("development", 1, 2, 3)
    private val query = ListItemPageQuery(4, 5)
    private val reads = mockk<ListReadRepository>()
    private val tags = mockk<ListTagReadRepository>()
    private val positions = mockk<ListItemPositionRepository>()
    private val key = ListTagGroupKey.Protected("renewed")
    private val checkpoint = ListItemViewport(owner, query, "v1", "item-next", 8, 90)

    init {
        every { reads.collectionOwner } returns MutableStateFlow<CollectionOwner?>(owner)
    }

    @Test fun `changed revision or missing item cannot claim successful position restoration`() =
        runTest {
            val paging = ListItemPaging(reads, positions, backgroundScope, ListTagItemSource(tags, key))
            coEvery { tags.items(owner, query.copy(anchorItemId = 8), key, null) } returns
                Outcome.Success(CollectionPage(listOf(TaskListItem(8, 5, "Changed")), null, "v2", null))
            paging.open(owner, query, checkpoint)
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            assertNull(paging.state.value.restoredItemId)
            coEvery { tags.items(owner, query.copy(anchorItemId = 8), key, null) } returns
                Outcome.Success(CollectionPage(listOf(TaskListItem(9, 5, "Different")), null, "v1", null))
            paging.open(owner, query, checkpoint)
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            assertNull(paging.state.value.restoredItemId)
        }

    @Test fun `expired item checkpoint cannot repeatedly issue the old cursor`() =
        runTest {
            coEvery { tags.items(owner, query.copy(anchorItemId = 8), key, null) } returns Outcome.Failure(AppError.Validation("Expired"))
            val paging = ListItemPaging(reads, positions, backgroundScope, ListTagItemSource(tags, key))
            paging.open(owner, query, checkpoint)
            runCurrent()
            paging.more()
            paging.earlier()
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            coVerify(exactly = 1) { tags.items(any(), any(), any(), any()) }
            coVerify(exactly = 0) { tags.items(any(), any(), any(), "item-next") }
        }
}
