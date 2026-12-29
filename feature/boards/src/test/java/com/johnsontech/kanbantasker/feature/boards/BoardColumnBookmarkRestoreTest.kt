package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardColumnBookmarkRestoreTest {
    @Test fun `missing layout bookmark must be fetched even if this actor originally started there`() {
        val target = BoardTaskViewport(20, 17)
        val entry = BoardTaskWindowEntry(1, BoardTaskWindowState(items = listOf(windowSummary(400)), loaded = true), target)
        assertTrue(needsBoardBookmarkRead(entry, target))
        assertFalse(needsBoardBookmarkRead(entry, BoardTaskViewport(400, 0)))
    }

    @Test fun `failed read retains the restoration target without starting automatic reads`() {
        val entry = BoardTaskWindowEntry(1, BoardTaskWindowState(loaded = true, error = AppError.Network("Offline")))
        assertTrue(needsBoardBookmarkRead(entry, BoardTaskViewport(20, 0)))
        assertFalse(BoardUiState().canRestoreBookmark(entry))
        assertFalse(needsBoardBookmarkRead(entry, null))
        assertFalse(needsBoardBookmarkRead(null, BoardTaskViewport(20, 0)))
    }
}
