package com.johnsontech.kanbantasker.feature.boards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardOrderStateTest {
    @Test
    fun `dirty column order retains survivors and appends new columns on rebase`() {
        val state =
            ColumnManagerUiState(
                authoritativeOrder = listOf(1, 2, 3),
                draftOrder = listOf(3, 1, 2),
            )

        val rebased = state.rebase(listOf(1, 3, 4))

        assertEquals(listOf(3, 1, 4), rebased.draftOrder)
        assertEquals(listOf(1, 3, 4), rebased.authoritativeOrder)
        assertTrue(rebased.dirty)
    }

    @Test
    fun `clean column order follows authoritative changes`() {
        val state =
            ColumnManagerUiState(
                authoritativeOrder = listOf(1, 2),
                draftOrder = listOf(1, 2),
            )

        val rebased = state.rebase(listOf(2, 1, 3))

        assertEquals(listOf(2, 1, 3), rebased.draftOrder)
        assertFalse(rebased.dirty)
    }

    @Test
    fun `task order rebase preserves desired survivors and appends new tasks`() {
        val state =
            TaskReorderUiState(
                columnId = 10,
                authoritativeTaskIds = listOf(1, 2, 3),
                draftTaskIds = listOf(3, 1, 2),
            )
        val rebased = state.rebase(BoardTaskWindowState(items = listOf(1, 3, 4).map(::windowSummary), loaded = true))

        assertEquals(listOf(3, 1, 4), rebased.draftTaskIds)
        assertEquals(listOf(1, 3, 4), rebased.authoritativeTaskIds)
    }
}
