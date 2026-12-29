package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.AgendaGroupSummary
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.GroupedAgendaSummary
import com.johnsontech.kanbantasker.core.model.KanbanTask
import org.junit.Assert.assertEquals
import org.junit.Test

class MyPlateListStateTest {
    @Test
    fun `editor return initializes the retained real task and pixel offset before layout`() {
        assertEquals(MyPlateListPosition(25, 17), initialMyPlateListPosition(state()))
    }

    @Test
    fun `evicted head uses current row identity instead of the old numeric index`() {
        assertEquals(MyPlateListPosition(18, 17), initialMyPlateListPosition(state(11..50)))
    }

    @Test
    fun `query or authority change cannot restore an old task bookmark`() {
        assertEquals(MyPlateListPosition(), initialMyPlateListPosition(state().copy(query = "different")))
        assertEquals(MyPlateListPosition(), initialMyPlateListPosition(state().copy(myPlateOwner = null)))
        assertEquals(MyPlateListPosition(), initialMyPlateListPosition(state().copy(queryChanging = true)))
    }

    @Test
    fun `missing content or unresolved real group falls back to the top`() {
        assertEquals(MyPlateListPosition(), initialMyPlateListPosition(MyPlateUiState()))
        val original = state()
        val content = requireNotNull(original.pagedContent)
        assertEquals(
            MyPlateListPosition(),
            initialMyPlateListPosition(original.copy(pagedContent = content.copy(groups = emptyList()))),
        )
    }

    @Test
    fun `zero rows or removed task cannot restore a different task`() {
        assertEquals(MyPlateListPosition(), initialMyPlateListPosition(state(IntRange.EMPTY)))
        assertEquals(MyPlateListPosition(), initialMyPlateListPosition(state(30..50)))
    }

    @Test
    fun `visible group header and positive task offset keep their actual pixel position`() {
        val original = state()
        val content = requireNotNull(original.pagedContent)
        assertEquals(
            MyPlateListPosition(5, 9),
            initialMyPlateListPosition(
                original.copy(pagedContent = content.copy(headerPosition = content.headerPosition.copy(offset = -9))),
            ),
        )
        assertEquals(
            MyPlateListPosition(25, -23),
            initialMyPlateListPosition(
                original.copy(
                    pagedContent =
                        content.copy(
                            headerPosition = content.headerPosition.copy(offset = 23),
                            taskPositions = mapOf("b:1" to MyPlateWindowPosition(first = 20, offset = 23)),
                        ),
                ),
            ),
        )
    }

    private fun state(range: IntRange = 1..50): MyPlateUiState {
        val initial =
            MyPlateUiState(
                grouping = MyPlateGrouping.BOARD,
                selectedWorkspaceId = 1,
                loading = false,
                myPlateOwner = CollectionOwner("fixture", 1, 1, 1),
                expandedGroups = setOf(MyPlateGroupIdentity(MyPlateGrouping.BOARD, "b:1")),
            )
        return initial.copy(
            pagedContent =
                MyPlatePagedContent(
                    query = initial.groupedQuery(),
                    summary = GroupedAgendaSummary(1000, 1000, 1000, 0, 0, "v1"),
                    groups = listOf(AgendaGroupSummary("b:1", "Board", 1000, 1, 1)),
                    nextGroupCursor = null,
                    totalGroupCount = 1,
                    tasks =
                        mapOf(
                            "b:1" to
                                CollectionPage(
                                    range.map { KanbanTask(it, boardId = 1, workspaceId = 1, title = "Task $it", category = "Open") },
                                    "next",
                                    "v1",
                                    1000,
                                ),
                        ),
                    headerPosition = MyPlateWindowPosition(first = "b:1", offset = -17, hasEarlier = range.first > 1),
                    taskPositions =
                        mapOf("b:1" to MyPlateWindowPosition(first = 20, offset = -17, hasEarlier = range.first > 1)),
                ),
        )
    }
}
