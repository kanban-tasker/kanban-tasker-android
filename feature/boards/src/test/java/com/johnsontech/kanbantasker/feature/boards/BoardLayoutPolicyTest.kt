package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.BoardLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardLayoutPolicyTest {
    @Test fun existingDefaultsRemainAdaptiveUntilTheUserChooses() {
        assertEquals(BoardLayout.LIST, BoardLayoutPolicy.resolve(null, 360.dp))
        assertEquals(BoardLayout.BOARD, BoardLayoutPolicy.resolve(null, 900.dp))
    }

    @Test fun explicitChoiceSurvivesWindowResizingInBothDirections() {
        listOf(280.dp, 360.dp, 599.dp, 600.dp, 900.dp, 1600.dp).forEach { width ->
            BoardLayout.entries.forEach { layout -> assertEquals(layout, BoardLayoutPolicy.resolve(layout, width)) }
        }
    }

    @Test fun phoneColumnsFitTheViewportAndExposeTheNextColumn() {
        listOf(280.dp, 360.dp, 599.dp).forEach { width ->
            assertEquals(width - 48.dp, BoardLayoutPolicy.columnWidth(width))
            assertTrue(BoardLayoutPolicy.columnWidth(width) + 24.dp < width)
        }
    }

    @Test fun wideColumnsRemainReadableAndWithinTheBoundedReadBudget() {
        listOf(600.dp, 900.dp, 1600.dp, 3000.dp).forEach { width ->
            val column = BoardLayoutPolicy.columnWidth(width)
            assertTrue(column >= 320.dp)
            assertTrue(width / (column + 16.dp) < BoardTaskWindows.MAX_COLUMNS)
        }
    }
}
