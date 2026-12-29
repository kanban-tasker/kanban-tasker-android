package com.johnsontech.kanbantasker.feature.boards

import org.junit.Assert.assertEquals
import org.junit.Test

class BoardTagColorNamesTest {
    @Test fun `retention follows actual bounded summaries including temporarily collapsed windows`() {
        val rows = (1..300).map { summaryTask(it).copy(tags = "tag-$it,shared,third,overflow") }
        val state =
            BoardUiState(
                read =
                    BoardReadState(
                        tasks =
                            BoardTaskWindowsState(
                                columns =
                                    mapOf(
                                        3 to BoardTaskWindowEntry(1, BoardTaskWindowState(items = rows)),
                                    ),
                            ),
                    ),
                collapsedColumns = setOf(3),
            )
        assertEquals((1..300).map { "tag-$it" }.toSet() + setOf("shared", "third"), BoardTagColorNames.retained(state))
        assertEquals(emptySet<String>(), BoardTagColorNames.visible(state, emptyMap()))
    }

    @Test fun `hydrate visible badges only not offscreen summaries or overflow badges`() {
        val rows = (1..300).map { summaryTask(it).copy(tags = "tag-$it,shared,third,overflow") }
        val state =
            BoardUiState(
                read =
                    BoardReadState(
                        tasks =
                            BoardTaskWindowsState(
                                columns =
                                    mapOf(
                                        3 to BoardTaskWindowEntry(1, BoardTaskWindowState(items = rows)),
                                    ),
                            ),
                    ),
            )
        val names = BoardTagColorNames.visible(state, mapOf(3 to BoardTaskViewport(200, 10, 204)))
        assertEquals((200..204).map { "tag-$it" }.toSet() + setOf("shared", "third"), names)
    }

    @Test fun `compact preview is bounded and collapsed columns do not retain colors`() {
        val rows = (1..300).map { summaryTask(it).copy(tags = "tag-$it") }
        val state =
            BoardUiState(
                read =
                    BoardReadState(
                        tasks =
                            BoardTaskWindowsState(
                                columns =
                                    mapOf(
                                        3 to BoardTaskWindowEntry(1, BoardTaskWindowState(items = rows)),
                                    ),
                            ),
                    ),
            )
        assertEquals((1..8).map { "tag-$it" }.toSet(), BoardTagColorNames.visible(state, emptyMap()))
        assertEquals(emptySet<String>(), BoardTagColorNames.visible(state.copy(collapsedColumns = setOf(3)), emptyMap()))
    }
}
