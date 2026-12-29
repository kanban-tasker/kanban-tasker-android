package com.johnsontech.kanbantasker.feature.boards

import org.junit.Assert.assertEquals
import org.junit.Test

class BoardDropGeometryTest {
    @Test
    fun `destination visible bounds determine insertion instead of source index`() {
        val visible =
            listOf(
                VisibleBoardItem(index = 0, offsetPx = 0, sizePx = 120),
                VisibleBoardItem(index = 1, offsetPx = 130, sizePx = 120),
                VisibleBoardItem(index = 2, offsetPx = 260, sizePx = 120),
            )

        assertEquals(0, BoardDropGeometry.insertionIndex(visible, pointerViewportY = 20f, taskCount = 10))
        assertEquals(2, BoardDropGeometry.insertionIndex(visible, pointerViewportY = 240f, taskCount = 10))
        assertEquals(3, BoardDropGeometry.insertionIndex(visible, pointerViewportY = 500f, taskCount = 10))
    }

    @Test
    fun `scrolled destination indices remain authoritative`() {
        val visible =
            listOf(
                VisibleBoardItem(index = 8, offsetPx = -40, sizePx = 100),
                VisibleBoardItem(index = 9, offsetPx = 70, sizePx = 100),
            )

        assertEquals(9, BoardDropGeometry.insertionIndex(visible, pointerViewportY = 30f, taskCount = 12))
        assertEquals(10, BoardDropGeometry.insertionIndex(visible, pointerViewportY = 160f, taskCount = 12))
    }
}
