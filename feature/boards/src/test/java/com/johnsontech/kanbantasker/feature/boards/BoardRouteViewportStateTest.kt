package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardRouteViewportStateTest {
    private val identity =
        BoardRouteViewportIdentity(CollectionOwner("test", 1, 4, 8), 1, 2, "", false, BoardTaskSort.MANUAL, null, "UTC", 3)

    @Test fun `editor return resolves saved real task and pixel in the current retained interval`() {
        val entry = BoardTaskWindowEntry(4, BoardTaskWindowState(items = (51..350).map(::windowSummary), loaded = true))
        assertEquals(BoardTaskListPosition(189, 13), initialBoardTaskListPosition(entry, BoardTaskViewport(240, 13)))
    }

    @Test fun `prepend resolves identity again rather than reusing an old index`() {
        val entry = BoardTaskWindowEntry(4, BoardTaskWindowState(items = (1..300).map(::windowSummary), loaded = true))
        assertEquals(BoardTaskListPosition(239, 13), initialBoardTaskListPosition(entry, BoardTaskViewport(240, 13)))
    }

    @Test fun `missing identity never guesses a pixel at an unrelated row`() {
        val entry = BoardTaskWindowEntry(4, BoardTaskWindowState(items = (51..100).map(::windowSummary), loaded = true))
        assertEquals(BoardTaskListPosition(), initialBoardTaskListPosition(entry, BoardTaskViewport(240, 13)))
    }

    @Test fun `route save roundtrip preserves expansion task ID pixels and containing column`() {
        val route = BoardRouteViewportState(identity)
        route.toggleExpanded(3)
        route.rememberTask(3, BoardTaskViewport(240, 13, 246))
        route.rememberHeader(3, 27)
        val restored = requireNotNull(BoardRouteViewportState.restore(identity, requireNotNull(route.save())))
        assertTrue(restored.column(3).expanded)
        assertEquals(BoardTaskViewport(240, 13), restored.column(3).viewport)
        assertEquals(BoardTaskViewport(3, 27), restored.header)
    }

    @Test fun `owner session access query board and window replacements cannot restore old route state`() {
        val route = BoardRouteViewportState(identity)
        route.toggleExpanded(3)
        route.rememberTask(3, BoardTaskViewport(240, 13))
        val saved = requireNotNull(route.save())
        val replacements =
            listOf(
                identity.copy(owner = identity.owner.copy(environment = "replacement")),
                identity.copy(owner = identity.owner.copy(accountId = 2)),
                identity.copy(owner = identity.owner.copy(sessionGeneration = 5)),
                identity.copy(owner = identity.owner.copy(accessGeneration = 9)),
                identity.copy(workspaceId = 2),
                identity.copy(boardId = 3),
                identity.copy(query = "new search"),
                identity.copy(archived = true),
                identity.copy(sort = BoardTaskSort.TITLE),
                identity.copy(selectedColumnId = 3),
                identity.copy(timeZoneId = "America/New_York"),
                identity.copy(windowGeneration = 4),
            )
        replacements.forEach { assertNull(BoardRouteViewportState.restore(it, saved)) }
        assertNull(BoardRouteViewportState.restore(null, saved))
        assertNotNull(BoardRouteViewportState.restore(identity, saved))
    }

    @Test fun `saved columns are bounded and oldest expansion is evicted without task graphs`() {
        val route = BoardRouteViewportState(identity)
        (1..1000).forEach { id ->
            route.toggleExpanded(id)
            route.rememberTask(id, BoardTaskViewport(id + 1000, 7))
        }
        val saved = requireNotNull(route.save())
        assertEquals(BoardRouteViewportState.MAX_COLUMNS, (saved[2] as List<*>).size)
        val restored = requireNotNull(BoardRouteViewportState.restore(identity, saved))
        assertFalse(restored.column(1).expanded)
        assertNull(restored.column(1).viewport)
        assertTrue(restored.column(1000).expanded)
        assertEquals(BoardTaskViewport(2000, 7), restored.column(1000).viewport)
    }

    @Test fun `malformed oversized and duplicate saved records reject atomically`() {
        val fields = identity.savedFields()
        val valid = listOf(3, true, 240, 13)
        val variants =
            listOf(
                listOf(fields, listOf(3, 0), List(33) { valid }),
                listOf(fields, listOf(3, 0), listOf(valid, valid)),
                listOf(fields, listOf(3, -1), listOf(valid)),
                listOf(fields, listOf(3, 0), listOf(listOf(3, true, 240, -1))),
                listOf(fields, listOf(3, 0), listOf(listOf(3, "invalid", 240, 13))),
            )
        variants.forEach { assertNull(BoardRouteViewportState.restore(identity, it)) }
    }

    @Test fun `unknown owner cannot persist protected route metadata`() {
        val route = BoardRouteViewportState(null)
        route.toggleExpanded(3)
        route.rememberTask(3, BoardTaskViewport(240, 13))
        assertNull(route.save())
    }

    @Test fun `newer viewport replaces the saved bookmark and retired callbacks cannot mutate replacement`() {
        val old = BoardRouteViewportState(identity)
        old.rememberTask(3, BoardTaskViewport(240, 13))
        old.rememberTask(3, BoardTaskViewport(190, 7))
        val restored = requireNotNull(BoardRouteViewportState.restore(identity, requireNotNull(old.save())))
        val entry = BoardTaskWindowEntry(4, BoardTaskWindowState(items = (51..350).map(::windowSummary), loaded = true))
        assertEquals(BoardTaskListPosition(139, 7), initialBoardTaskListPosition(entry, restored.column(3).viewport))
        val replacement = BoardRouteViewportState(identity.copy(windowGeneration = 4))
        old.rememberTask(3, BoardTaskViewport(250, 29))
        assertNull(replacement.column(3).viewport)
    }

    @Test fun `containing header restore resolves a real ID after prepend and rejects absent IDs`() {
        val columns = (51..100).map { BoardColumnSummary(KanbanColumn(it, 2, "Column $it", it), 500, "Column $it") }
        assertEquals(BoardTaskListPosition(24, 27), initialBoardHeaderListPosition(columns, BoardTaskViewport(75, 27)))
        assertEquals(BoardTaskListPosition(), initialBoardHeaderListPosition(columns, BoardTaskViewport(25, 27)))
    }

    @Test fun `server real anchor offset initializes an empty new actor without a guessed row index`() {
        val entry = BoardTaskWindowEntry(5, BoardTaskWindowState(), BoardTaskViewport(75, 21))
        assertEquals(BoardTaskListPosition(0, 21), initialBoardTaskListPosition(entry, BoardTaskViewport(240, 13)))
    }
}
