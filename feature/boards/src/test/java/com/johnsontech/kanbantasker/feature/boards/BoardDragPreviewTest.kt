package com.johnsontech.kanbantasker.feature.boards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoardDragPreviewTest {
    @Test
    fun pickupSlotStaysAtTheSourceAcrossItsFirstRemeasure() {
        val preview = BoardDragPreview(2, 100, 1, 2)
        val before = listOf(VisibleBoardItem(1, 40, 110), VisibleBoardItem(2, 150, 110))
        val after = listOf(VisibleBoardItem(1, 40, 0), VisibleBoardItem(2, 40, 220))
        assertEquals(40f, preview.slotTop(before))
        assertEquals(40f, preview.slotTop(after))
    }

    @Test
    fun lastCardPickupAndEarlierDestinationsUseTheSameMeasuredRemoval() {
        val last = BoardDragPreview(2, 100, 1, 2)
        assertEquals(40f, last.slotTop(listOf(VisibleBoardItem(1, 40, 110))))
        assertEquals(40f, last.slotTop(listOf(VisibleBoardItem(1, 40, 0))))
        val earlier = last.copy(insertionIndex = 0)
        assertEquals(-70f, earlier.slotTop(listOf(VisibleBoardItem(0, -70, 110), VisibleBoardItem(1, 40, 110))))
    }

    @Test
    fun sameColumnPreviewMovesOnlyTheInterveningCards() {
        val preview = BoardDragPreview(1, 100, 0, 3)
        assertEquals(listOf(0f, -110f, -110f, 0f), (0..3).map { preview.rowOffset(it, 10f) })
        assertEquals(220f, preview.slotTop(listOf(VisibleBoardItem(3, 220, 220))))
    }

    @Test
    fun firstSlotHasRoomForTheWholeCardAndGap() {
        val preview = BoardDragPreview(1, 100, -1, 0)
        assertEquals(110f, preview.rowOffset(0, 10f))
        assertEquals(0f, preview.slotTop(listOf(VisibleBoardItem(0, 0, 220))))
    }

    @Test
    fun sourceAndDestinationUseUnchangedLazyIndices() {
        val preview = BoardDragPreview(1, 100, 3, 0)
        assertEquals(listOf(110f, 110f, 110f, 0f, 0f), (0..4).map { preview.rowOffset(it, 10f) })
        val source = preview.copy(insertionIndex = null)
        assertEquals(-110f, source.rowOffset(4, 10f))
        assertNull(source.slotTop(emptyList()))
    }

    @Test
    fun farWindowEndDoesNotRequireRealizingTheWholeCollection() {
        val preview = BoardDragPreview(1, 100, -1, 300)
        assertEquals(210f, preview.slotTop(listOf(VisibleBoardItem(299, 100, 110))))
        assertNull(preview.slotTop(listOf(VisibleBoardItem(250, 100, 110))))
    }
}
