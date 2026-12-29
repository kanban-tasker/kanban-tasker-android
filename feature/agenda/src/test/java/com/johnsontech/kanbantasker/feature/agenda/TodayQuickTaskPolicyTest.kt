package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.InstantValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TodayQuickTaskPolicyTest {
    @Test
    fun `no active boards requires Boards guidance`() {
        val resolution = TodayQuickTaskPolicy.resolve(listOf(board(1, archived = true)), true)

        assertTrue(resolution is TodayQuickTaskResolution.BoardRequired)
    }

    @Test
    fun `one current-workspace board opens the editor directly`() {
        val resolution = TodayQuickTaskPolicy.resolve(listOf(board(7)), true)

        assertEquals(7, (resolution as TodayQuickTaskResolution.OpenEditor).board.id)
    }

    @Test
    fun `an explicitly chosen all-scope workspace still shows its board picker`() {
        val resolution = TodayQuickTaskPolicy.resolve(listOf(board(7)), false)

        assertEquals(listOf(7), (resolution as TodayQuickTaskResolution.ChooseBoard).boards.map(Board::id))
    }

    @Test
    fun `board picker preserves authoritative board ordering`() {
        val resolution = TodayQuickTaskPolicy.resolve(listOf(board(9), board(4)), false)

        assertEquals(listOf(9, 4), (resolution as TodayQuickTaskResolution.ChooseBoard).boards.map(Board::id))
    }

    private fun board(
        id: Int,
        archived: Boolean = false,
    ) = Board(
        id = id,
        workspaceId = 1,
        name = "Board $id",
        archivedAt = InstantValue(Instant.parse("2026-08-03T12:00:00Z")).takeIf { archived },
    )
}
