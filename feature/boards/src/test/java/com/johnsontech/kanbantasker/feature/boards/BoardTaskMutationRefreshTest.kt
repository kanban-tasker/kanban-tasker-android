package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BoardTaskMutationRefreshTest {
    private val owner = CollectionOwner("development", 7, 2, 3)
    private val query = BoardTaskPageQuery(2, 3)

    @Test fun `refresh includes a task reordered before the old first card`() =
        runTest {
            val source = Source(listOf(1, 2))
            val window = BoardTaskWindowController(source, backgroundScope)
            window.open(owner, 1, query)
            runCurrent()
            source.ids = listOf(2, 1)
            window.refresh()
            runCurrent()
            assertEquals(
                listOf(2, 1),
                window.state.value.items
                    .map { it.id },
            )
            assertNull(source.requests.last().anchorTaskId)
            assertFalse(window.state.value.hasEarlier)
            window.dispose()
        }

    @Test fun `moving the only task out refreshes to an empty successful column`() =
        runTest {
            val source = Source(listOf(1))
            val window = BoardTaskWindowController(source, backgroundScope)
            window.open(owner, 1, query)
            runCurrent()
            source.ids = emptyList()
            window.refresh()
            runCurrent()
            assertTrue(window.state.value.loaded)
            assertTrue(
                window.state.value.items
                    .isEmpty(),
            )
            assertNull(window.state.value.error)
            assertEquals(2, source.requests.size)
            window.dispose()
        }

    @Test fun `reopening a removed bookmark performs one owned head read`() =
        runTest {
            val source = Source(listOf(2, 3))
            val window = BoardTaskWindowController(source, backgroundScope)
            window.open(owner, 1, query.copy(anchorTaskId = 1))
            runCurrent()
            assertEquals(
                listOf(2, 3),
                window.state.value.items
                    .map { it.id },
            )
            assertEquals(listOf(1, null), source.requests.map { it.anchorTaskId })
            assertFalse(window.state.value.hasEarlier)
            assertNull(window.state.value.error)
            window.dispose()
        }

    @Test fun `refresh of a removed deep anchor resets without a retry loop`() =
        runTest {
            val source = Source(listOf(1, 2, 3))
            val window = BoardTaskWindowController(source, backgroundScope)
            window.open(owner, 1, query.copy(anchorTaskId = 2))
            runCurrent()
            source.ids = listOf(1, 3)
            window.refresh()
            runCurrent()
            assertEquals(
                listOf(1, 3),
                window.state.value.items
                    .map { it.id },
            )
            assertEquals(listOf(2, 2, null), source.requests.map { it.anchorTaskId })
            assertFalse(window.state.value.hasEarlier)
            assertNull(window.state.value.error)
            window.dispose()
        }

    @Test fun `valid deep anchor retains the viewport when other cards change`() =
        runTest {
            val source = Source(listOf(1, 2, 3))
            val window = BoardTaskWindowController(source, backgroundScope)
            window.open(owner, 1, query.copy(anchorTaskId = 2))
            runCurrent()
            window.rememberViewport(2, 17)
            source.ids = listOf(4, 1, 2, 3)
            window.refresh()
            runCurrent()
            assertEquals(
                listOf(2, 3),
                window.state.value.items
                    .map { it.id },
            )
            assertEquals(BoardTaskViewport(2, 17), window.state.value.restore)
            assertTrue(window.state.value.hasEarlier)
            window.dispose()
        }

    @Test fun `missing board still terminates after one fallback and clears cards`() =
        runTest {
            val source = Source(listOf(1, 2))
            val window = BoardTaskWindowController(source, backgroundScope)
            window.open(owner, 1, query.copy(anchorTaskId = 2))
            runCurrent()
            source.failure = AppError.NotFound()
            window.refresh()
            runCurrent()
            assertEquals(3, source.requests.size)
            assertTrue(window.state.value.error is AppError.NotFound)
            assertTrue(
                window.state.value.items
                    .isEmpty(),
            )
            assertFalse(window.state.value.loading)
            window.dispose()
        }

    @Test fun `access denial does not trigger anchor fallback`() =
        runTest {
            val source = Source(listOf(1))
            source.failure = AppError.Access("Access changed")
            val window = BoardTaskWindowController(source, backgroundScope)
            window.open(owner, 1, query.copy(anchorTaskId = 1))
            runCurrent()
            assertEquals(1, source.requests.size)
            assertTrue(window.state.value.error is AppError.Access)
            assertTrue(
                window.state.value.items
                    .isEmpty(),
            )
            window.dispose()
        }

    private inner class Source(
        var ids: List<Int>,
    ) : BoardTaskPageRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(owner)
        val requests = mutableListOf<BoardTaskPageQuery>()
        var failure: AppError? = null

        override suspend fun page(
            workspaceId: Int,
            query: BoardTaskPageQuery,
            expectedOwner: CollectionOwner,
        ): Outcome<BoardTaskSummaryPage> {
            assertEquals(owner, expectedOwner)
            requests.add(query)
            failure?.let { return Outcome.Failure(it) }
            val start = query.anchorTaskId?.let { ids.indexOf(it) } ?: 0
            if (start < 0) return Outcome.Failure(AppError.NotFound())
            return Outcome.Success(
                BoardTaskSummaryPage(
                    CollectionPage(ids.drop(start).map { windowSummary(it) }, null, "v1", ids.size),
                    query.anchorTaskId != null,
                ),
            )
        }
    }
}
