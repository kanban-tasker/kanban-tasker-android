package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ListCardPageQuery
import com.johnsontech.kanbantasker.core.model.ListCatalogItem
import com.johnsontech.kanbantasker.core.model.ListCatalogPage
import com.johnsontech.kanbantasker.core.model.ListItemPageOrder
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
class ListCardPagingTest {
    private val owner = CollectionOwner("development", 1, 2, 3)
    private val owners = MutableStateFlow<CollectionOwner?>(owner)
    private val workspaces = MutableStateFlow<Int?>(4)
    private val reader = mockk<ListReadRepository>()
    private val query = ListCardPageQuery(4)

    init {
        every { reader.collectionOwner } returns owners
    }

    @Test fun `item filter preserves configured empty card and complete off page match count`() =
        runTest {
            coEvery { reader.cards(owner, query, null) } returns page(listOf(1), "next")
            val searched = query.copy(query = "beyond", includeCompleted = false, order = ListItemPageOrder.DUE)
            coEvery { reader.cards(owner, searched, null) } returns page(listOf(1), "next", matched = 300)
            coEvery { reader.cards(owner, searched, "next") } returns page(listOf(99), null, matched = null)
            val paging = ListCardPaging(reader, workspaces, backgroundScope) {}.also { it.scopeObservation.start() }
            runCurrent()
            paging.filter("beyond", false, ListItemPageOrder.DUE)
            runCurrent()
            assertEquals(
                0,
                paging.state.value.items
                    .single()
                    .itemCount,
            )
            assertEquals(300, paging.state.value.matchedItemCount)
            paging.more()
            runCurrent()
            assertEquals(
                listOf(1, 99),
                paging.state.value.items
                    .map { it.id },
            )
            assertEquals(300, paging.state.value.matchedItemCount)
            assertEquals(120, paging.state.value.totalCount)
            coVerify(exactly = 0) { reader.lists(owner, any(), any(), any(), any()) }
            coVerify(exactly = 0) { reader.items(owner, any(), any()) }
        }

    @Test fun `changed filters cancel old query and ignore late response`() =
        runTest {
            val pending = CompletableDeferred<Outcome<ListCatalogPage>>()
            coEvery { reader.cards(owner, query, null) } coAnswers { withContext(NonCancellable) { pending.await() } }
            coEvery { reader.cards(owner, query.copy(query = "new"), null) } returns page(listOf(50), null)
            val paging = ListCardPaging(reader, workspaces, backgroundScope) {}.also { it.scopeObservation.start() }
            runCurrent()
            paging.filter("new", true, ListItemPageOrder.MANUAL)
            runCurrent()
            pending.complete(page(listOf(1), null))
            runCurrent()
            assertEquals(
                listOf(50),
                paging.state.value.items
                    .map { it.id },
            )
        }

    @Test fun `same account generation replacement clears cards while new query is pending`() =
        runTest {
            coEvery { reader.cards(owner, query, null) } returns page(listOf(1), null)
            val paging = ListCardPaging(reader, workspaces, backgroundScope) {}.also { it.scopeObservation.start() }
            runCurrent()
            val pending = CompletableDeferred<Outcome<ListCatalogPage>>()
            coEvery { reader.cards(owner.copy(sessionGeneration = 3), query, null) } coAnswers { pending.await() }
            owners.value = owner.copy(sessionGeneration = 3)
            runCurrent()
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            pending.complete(page(listOf(20), null))
            runCurrent()
            assertEquals(
                listOf(20),
                paging.state.value.items
                    .map { it.id },
            )
            owners.value = null
            runCurrent()
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            assertFalse(paging.state.value.loading)
        }

    @Test fun `changed revision restores owned list anchor only once`() =
        runTest {
            val changed = Outcome.Failure(AppError.Conflict("Changed", code = "paging_collection_changed"))
            coEvery { reader.cards(owner, query, null) } returns page(listOf(1, 5), "next")
            coEvery { reader.cards(owner, query, "next") } returns changed
            val anchored = query.copy(anchorListId = 5)
            coEvery { reader.cards(owner, anchored, null) } returns page(listOf(5), "next2", version = "v2")
            coEvery { reader.cards(owner, anchored, "next2") } returns changed
            val paging = ListCardPaging(reader, workspaces, backgroundScope) {}.also { it.scopeObservation.start() }
            runCurrent()
            paging.rememberViewport(5)
            paging.more()
            runCurrent()
            assertEquals(5, paging.state.value.restoreListId)
            paging.more()
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            paging.more()
            runCurrent()
            coVerify(exactly = 1) { reader.cards(owner, anchored, null) }
        }

    @Test fun `permission removal clears both rows and counts`() =
        runTest {
            coEvery { reader.cards(owner, query, null) } returns page(listOf(1), "next")
            coEvery { reader.cards(owner, query, "next") } returns Outcome.Failure(AppError.Access("Removed"))
            val paging = ListCardPaging(reader, workspaces, backgroundScope) {}.also { it.scopeObservation.start() }
            runCurrent()
            paging.more()
            runCurrent()
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            assertEquals(null, paging.state.value.matchedItemCount)
            assertFalse(paging.state.value.hasMore)
        }

    @Test fun `repeated cursor prevents further requests until explicit refresh`() =
        runTest {
            coEvery { reader.cards(owner, query, any()) } returns page(listOf(1), "same")
            val paging = ListCardPaging(reader, workspaces, backgroundScope) {}.also { it.scopeObservation.start() }
            runCurrent()
            paging.more()
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            paging.more()
            runCurrent()
            coVerify(exactly = 2) { reader.cards(owner, any(), any()) }
        }

    @Test fun `overlong search remains invalid rather than silently querying a prefix`() =
        runTest {
            coEvery { reader.cards(owner, query, null) } returns page(listOf(1), null)
            val paging = ListCardPaging(reader, workspaces, backgroundScope) {}.also { it.scopeObservation.start() }
            runCurrent()
            val text = "x".repeat(501)
            paging.filter(text, true, ListItemPageOrder.MANUAL)
            runCurrent()
            assertTrue(paging.state.value.error is AppError.Validation)
            assertFalse(paging.state.value.loading)
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            paging.refresh()
            runCurrent()
            assertTrue(paging.state.value.error is AppError.Validation)
            coVerify(exactly = 1) { reader.cards(any(), any(), any()) }
            coEvery { reader.cards(owner, query.copy(query = "corrected"), null) } returns page(listOf(2), null)
            paging.filter("corrected", true, ListItemPageOrder.MANUAL)
            runCurrent()
            assertEquals(
                listOf(2),
                paging.state.value.items
                    .map { it.id },
            )
        }

    private fun page(
        ids: List<Int>,
        cursor: String?,
        matched: Int? = 125,
        version: String = "v1",
    ) = Outcome.Success(
        ListCatalogPage(
            CollectionPage(ids.map { ListCatalogItem(it, 4, "List $it", "", "#123456", "list.bullet", it, 0, 0) }, cursor, version, 120),
            matchedItemCount = matched,
        ),
    )
}
