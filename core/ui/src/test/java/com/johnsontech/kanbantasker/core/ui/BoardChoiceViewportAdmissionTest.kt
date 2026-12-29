package com.johnsontech.kanbantasker.core.ui

import androidx.compose.foundation.lazy.LazyListItemInfo
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardChoiceViewportAdmissionTest {
    @Test fun `initial idle edge admits once and a replacement reader gets its own claim`() {
        val state = window(800..800)
        val admission = BoardChoiceScrollAdmission()
        assertTrue(read(state, admission, 800..800))
        assertFalse(read(state, admission, 800..800))
        val replacement = state.copy(readerGeneration = 2)
        assertTrue(read(replacement, BoardChoiceScrollAdmission(), 800..800))
    }

    @Test fun `same boundary publication and busy disabled toggles keep the idle claim`() {
        val state = window(1..50)
        val admission = BoardChoiceScrollAdmission()
        assertTrue(read(state, admission, 45..50))
        assertFalse(read(state.copy(loading = true), admission, 45..50))
        assertFalse(read(state, admission, 45..50, enabled = false))
        val published = state.copy(publication = state.publication + 1)
        assertEquals(observe(state, 45..50).edge, observe(published, 45..50).edge)
        assertFalse(read(published, admission, 45..50))
    }

    @Test fun `failed unresolved busy and disabled windows never dispatch a read`() {
        val state = window(1..100)
        val admission = BoardChoiceScrollAdmission()
        assertFalse(read(state.copy(error = AppError.Network("Unavailable")), admission, 95..100))
        assertFalse(read(state.copy(refreshRequired = true), admission, 95..100))
        assertFalse(read(state.copy(loading = true), admission, 95..100))
        assertFalse(read(state, admission, 95..100, enabled = false))
        assertTrue(read(state, admission, 95..100))
        assertFalse(read(state, admission, 95..100))
    }

    @Test fun `idle initial and full viewport prefill stop after real rows leave the tail`() {
        val initial = window(800..800)
        val admission = BoardChoiceScrollAdmission()
        assertTrue(read(initial, admission, 800..800))
        val appended = initial.copy(items = rows(800..850), publication = 2)
        assertNull(observe(appended, 800..800).edge)
        assertFalse(read(appended, admission, 800..800))

        val fullViewport = window(1..50)
        assertTrue(read(fullViewport, admission, 1..50))
        val filled = fullViewport.copy(items = rows(1..100), publication = 2)
        assertNull(observe(filled, 1..50).edge)
        assertFalse(read(filled, admission, 1..50))
    }

    @Test fun `stationary real IDs and pixels leave the edge after forward and reverse trim`() {
        val full = window(1..300)
        val admission = BoardChoiceScrollAdmission()
        val before = observe(full, 295..300).viewport
        assertTrue(read(full, admission, 295..300))
        val trimmed = full.copy(items = rows(50..349), hasEarlier = true, publication = 2)
        val after = observe(trimmed, 295..300)
        assertEquals(300, trimmed.items.size)
        assertEquals(before.id, after.viewport.id)
        assertEquals(before.offset, after.viewport.offset)
        assertNull(after.edge)
        assertFalse(read(trimmed, admission, 295..300))

        val reverse = window(300..599).copy(hasEarlier = true)
        assertTrue(read(reverse, admission, 300..305))
        val prepended = reverse.copy(items = rows(250..549), publication = 2)
        assertEquals(300, prepended.items.size)
        assertNull(observe(prepended, 300..305).edge)
        assertFalse(read(prepended, admission, 300..305))
    }

    @Test fun `vetoed unchanged edge waits for real leave and reentry even while disabled`() {
        val state = window(1..300)
        val admission = BoardChoiceScrollAdmission()
        assertTrue(read(state, admission, 295..300))
        assertFalse(read(state.copy(loading = true), admission, 295..300))
        assertFalse(read(state, admission, 295..300))
        assertFalse(read(state.copy(loading = true), admission, 150..155, enabled = false))
        assertTrue(read(state, admission, 295..300))
        assertFalse(read(state, admission, 295..300))
    }

    private fun window(ids: IntRange) =
        BoardChoiceState(
            workspaceId = 7,
            items = rows(ids),
            loaded = true,
            hasMore = true,
            readerGeneration = 1,
            publication = 1,
        )

    private fun rows(ids: IntRange) = ids.map { BoardCatalogItem(it, 7, "Board $it", "") }

    private fun read(
        state: BoardChoiceState,
        admission: BoardChoiceScrollAdmission,
        ids: IntRange,
        enabled: Boolean = true,
    ) = admission.admitRead(observe(state, ids).edge, enabled, state.canRead())

    private fun observe(
        state: BoardChoiceState,
        ids: IntRange,
    ) = requireNotNull(
        boardChoiceScrollObservation(
            state,
            ids.mapIndexed { index, id ->
                VisibleRow(state.items.indexOfFirst { it.id == id }, id, offset = index * 48 - 17)
            },
        ),
    )

    private data class VisibleRow(
        override val index: Int,
        override val key: Any,
        override val offset: Int,
        override val size: Int = 48,
        override val contentType: Any? = null,
    ) : LazyListItemInfo
}
