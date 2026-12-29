package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoardTaskWindowBoundaryTest {
    private val state =
        BoardTaskWindowState(
            items = (51..100).map { windowSummary(it) },
            loaded = true,
            hasMore = true,
            hasEarlier = true,
            collectionVersion = "v1",
        )

    @Test fun `each actual edge is claimed only once even after a failed or refused read`() {
        val gate = BoardTaskWindowBoundary()
        repeat(50) { index ->
            assertEquals(
                if (index ==
                    0
                ) {
                    BoardTaskWindowBoundary.Direction.PREVIOUS
                } else {
                    null
                },
                gate.claim(state, BoardTaskViewport(52, 11), 58),
            )
        }
        repeat(50) { index ->
            assertEquals(if (index == 0) BoardTaskWindowBoundary.Direction.NEXT else null, gate.claim(state, BoardTaskViewport(92, 11), 99))
        }
    }

    @Test fun `new retained edge or released pin reopens a claim but changed pixel offset does not`() {
        val gate = BoardTaskWindowBoundary()
        assertEquals(BoardTaskWindowBoundary.Direction.NEXT, gate.claim(state, BoardTaskViewport(92, 0), 99))
        assertNull(gate.claim(state, BoardTaskViewport(93, 28), 100))
        assertEquals(BoardTaskWindowBoundary.Direction.NEXT, gate.claim(state.copy(interactionVersion = 1), BoardTaskViewport(93, 28), 100))
        val advanced = state.copy(items = (51..150).map { windowSummary(it) })
        assertEquals(BoardTaskWindowBoundary.Direction.NEXT, gate.claim(advanced, BoardTaskViewport(143, 28), 150))
    }

    @Test fun `loading errors missing and stale realized identities never claim a page`() {
        val variants =
            listOf(
                state.copy(loaded = false),
                state.copy(loading = true),
                state.copy(error = AppError.RateLimited(500)),
                state.copy(error = AppError.Network("fixture")),
                state.copy(items = emptyList()),
            )
        variants.forEach { assertNull(BoardTaskWindowBoundary().claim(it, BoardTaskViewport(52, 11), 58)) }
        val gate = BoardTaskWindowBoundary()
        assertNull(gate.claim(state, BoardTaskViewport(50, 0), 58))
        assertNull(gate.claim(state, BoardTaskViewport(52, 0), 101))
        assertNull(gate.claim(state, BoardTaskViewport(99, 0), 52))
        assertEquals(BoardTaskWindowBoundary.Direction.PREVIOUS, gate.claim(state, BoardTaskViewport(52, 0), 58))
    }

    @Test fun `middle of the retained window does not prefetch either edge`() {
        assertNull(BoardTaskWindowBoundary().claim(state, BoardTaskViewport(75, 8), 80))
        assertNull(BoardTaskWindowBoundary().claim(state.copy(hasEarlier = false, hasMore = false), BoardTaskViewport(51, 8), 100))
    }
}
