package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WindowedBoardColumnTest {
    @get:Rule val compose = createComposeRule()

    @Test fun pickupPlaceholderNeverFlashesBelowTheSourceCard() {
        val list = LazyListState()
        val preview = mutableStateOf<BoardDragPreview?>(null)
        val positions = mutableListOf<Float>()
        var viewportTop = 0f
        render(
            { state(1..5) },
            list,
            preview::value,
            callbacks = BoardTaskWindowCallbacks({}, {}, {}, {}, bounds = { viewportTop = it.top }),
            placeholderBounds = { bounds -> bounds?.let { positions.add(it.top) } },
        )
        var expectedTop = 0f
        compose.runOnIdle {
            val source = list.layoutInfo.visibleItemsInfo.first { it.index == 1 }
            expectedTop = viewportTop + source.offset
            preview.value = BoardDragPreview(2, source.size, 1, 2)
        }
        compose.waitForIdle()
        compose.runOnIdle {
            assertTrue("The pickup slot must be presented", positions.isNotEmpty())
            positions.forEachIndexed { sample, top -> assertEquals("Pickup layout $sample", expectedTop, top, 1f) }
            preview.value = null
        }
        compose.waitForIdle()
        compose.onNodeWithTag("board-drag-placeholder").assertDoesNotExist()
    }

    @Test fun changingAnExistingSlotNeverOverlapsNeighboringTitlesInEitherDirection() {
        val list = LazyListState()
        val preview = mutableStateOf<BoardDragPreview?>(null)
        render({ state(1..5) }, list, preview::value)
        compose.runOnIdle { preview.value = BoardDragPreview(999, 180, -1, 1) }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        listOf(0, 1, 2, 0).forEach { slot ->
            compose.runOnIdle { preview.value = preview.value?.copy(insertionIndex = slot) }
            repeat(12) { frame ->
                compose.mainClock.advanceTimeByFrame()
                val bounds = (1..3).map { compose.onNodeWithText("Task $it").fetchSemanticsNode().boundsInRoot }
                bounds.zipWithNext().forEach { (previous, next) ->
                    assertTrue("Slot $slot frame $frame overlaps titles", next.top > previous.bottom)
                }
            }
        }
        compose.mainClock.autoAdvance = true
    }

    @Test fun droppingIntoReservedSlotDoesNotPaintNeighborThroughTheDroppedCard() {
        val window = mutableStateOf(state(1..5))
        val list = LazyListState()
        val preview = mutableStateOf<BoardDragPreview?>(null)
        render(window::value, list, preview::value)
        var height = 0
        compose.runOnIdle {
            height =
                list.layoutInfo.visibleItemsInfo
                    .first()
                    .size
        }
        compose.runOnIdle { preview.value = BoardDragPreview(999, height, -1, 0) }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            window.value = window.value.copy(items = listOf(summary(999)) + window.value.items)
            preview.value = null
        }
        repeat(12) {
            compose.mainClock.advanceTimeByFrame()
            val dropped =
                compose
                    .onNodeWithText("Task 999")
                    .fetchSemanticsNode(
                        "Frame $it keys ${list.layoutInfo.visibleItemsInfo.map { row ->
                            row.key
                        }} index ${list.firstVisibleItemIndex} offset ${list.firstVisibleItemScrollOffset}",
                    ).boundsInRoot
            val neighbor = compose.onNodeWithText("Task 1").fetchSemanticsNode().boundsInRoot
            assertTrue("Frame $it: neighboring title paints through dropped card", neighbor.top > dropped.bottom)
        }
        compose.mainClock.autoAdvance = true
        compose.runOnIdle { window.value = state(1..5) }
        compose.waitForIdle()
        compose.onNodeWithText("Task 999").assertDoesNotExist()
        assertEquals(1, firstKey(list))
    }

    @Test fun sameColumnDropRemovesPreviewAnimationOnTheFirstCommittedFrame() {
        val window = mutableStateOf(state(1..5))
        val list = LazyListState()
        val preview = mutableStateOf<BoardDragPreview?>(null)
        render(window::value, list, preview::value)
        compose.runOnIdle {
            preview.value =
                BoardDragPreview(
                    1,
                    list.layoutInfo.visibleItemsInfo
                        .first()
                        .size,
                    0,
                    3,
                )
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            window.value = window.value.copy(items = listOf(2, 3, 1, 4, 5).map(::summary))
            preview.value = null
        }
        repeat(12) { frame ->
            compose.mainClock.advanceTimeByFrame()
            val bounds = listOf(2, 3, 1, 4).map { compose.onNodeWithText("Task $it").fetchSemanticsNode().boundsInRoot }
            bounds.zipWithNext().forEach { (previous, next) ->
                assertTrue("Frame $frame: stale animation overlaps reordered titles", next.top > previous.bottom)
            }
        }
        compose.mainClock.autoAdvance = true
    }

    @Test fun firstSlotProjectsCardsWithoutAddingLazyRowsAndCancellationRestoresPixels() {
        val window = state(1..300)
        val list = LazyListState()
        val preview = mutableStateOf<BoardDragPreview?>(null)
        var gap = 0f
        render({ window }, list, preview::value) { gap = with(it) { 10.dp.toPx() } }
        val original =
            compose
                .onNodeWithText("Task 1")
                .fetchSemanticsNode()
                .boundsInRoot.top
        compose.runOnIdle { preview.value = BoardDragPreview(999, 100, -1, 0) }
        compose.waitForIdle()
        val shifted =
            compose
                .onNodeWithText("Task 1")
                .fetchSemanticsNode()
                .boundsInRoot.top
        val slot = compose.onNodeWithTag("board-drag-placeholder").fetchSemanticsNode().boundsInRoot
        assertEquals(100f + gap, shifted - original, 1f)
        assertEquals(100f, slot.height, 1f)
        compose.runOnIdle {
            assertEquals(300, list.layoutInfo.totalItemsCount)
            assertEquals(1, firstKey(list))
            preview.value = null
        }
        compose.waitForIdle()
        compose.onNodeWithTag("board-drag-placeholder").assertDoesNotExist()
        assertEquals(
            original,
            compose
                .onNodeWithText("Task 1")
                .fetchSemanticsNode()
                .boundsInRoot.top,
            1f,
        )
    }

    @Test fun farWindowPreviewRetainsKeysCountAndScrollBookmark() {
        val window = state(1..300)
        val list = LazyListState(firstVisibleItemIndex = 239, firstVisibleItemScrollOffset = 13)
        val preview = mutableStateOf<BoardDragPreview?>(null)
        render({ window }, list, preview::value)
        compose.runOnIdle {
            val source = list.layoutInfo.visibleItemsInfo.first { it.key == 240 }
            preview.value = BoardDragPreview(240, source.size, 239, 241)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("board-drag-placeholder").fetchSemanticsNode()
        compose.runOnIdle {
            assertEquals(300, list.layoutInfo.totalItemsCount)
            // The lifted source measures zero; the next real row owns the temporary viewport.
            assertEquals(241, firstKey(list))
            assertEquals(13, list.firstVisibleItemScrollOffset)
            assertTrue(list.layoutInfo.visibleItemsInfo.size < 30)
            preview.value = null
        }
        compose.runOnIdle {
            assertEquals(240, firstKey(list))
            assertEquals(13, list.firstVisibleItemScrollOffset)
        }
    }

    @Test fun endingPreviewDoesNotRewindNewerDragScrolling() {
        val window = state(1..300)
        val list = LazyListState(firstVisibleItemIndex = 239, firstVisibleItemScrollOffset = 13)
        val preview = mutableStateOf<BoardDragPreview?>(null)
        render({ window }, list, preview::value)
        compose.runOnIdle { preview.value = BoardDragPreview(999, 100, -1, 241) }
        compose.runOnIdle {
            list.requestScrollToItem(249, 7)
            preview.value = preview.value?.copy(scrollEpoch = 1)
        }
        compose.runOnIdle { preview.value = null }
        compose.runOnIdle {
            assertEquals(250, firstKey(list))
            assertEquals(7, list.firstVisibleItemScrollOffset)
        }
    }

    @Test fun previewKeepsEdgePagingWithoutPublishingTemporaryBookmarks() {
        val window = state(1..30).copy(hasMore = true)
        val list = LazyListState()
        val preview = mutableStateOf<BoardDragPreview?>(null)
        var requests = 0
        val bookmarks = mutableListOf<BoardTaskViewport>()
        val live = mutableListOf<BoardTaskViewport>()
        render(
            { window },
            list,
            preview::value,
            callbacks = BoardTaskWindowCallbacks({ live.add(it) }, {}, { requests++ }, {}, bookmark = { bookmarks.add(it) }),
        )
        compose.runOnIdle { preview.value = BoardDragPreview(999, 100, -1, 0) }
        compose.runOnIdle {
            bookmarks.clear()
            list.requestScrollToItem(25)
            preview.value = preview.value?.copy(scrollEpoch = 1)
        }
        compose.runOnIdle {
            assertEquals(1, requests)
            assertTrue(bookmarks.isEmpty())
            assertEquals(firstKey(list), live.last().taskId)
            assertTrue(live.last().taskId > 1)
            preview.value = null
        }
        compose.runOnIdle {
            assertEquals(firstKey(list), bookmarks.last().taskId)
        }
    }

    @Test fun draggingAtTheRetentionLimitKeepsTheNewPageInsteadOfProtectingTheOldBookmark() {
        val window = mutableStateOf(state(1..300).copy(hasMore = true))
        val list = LazyListState()
        val preview = mutableStateOf<BoardDragPreview?>(null)
        var live = BoardTaskViewport(1, 0)
        var bookmark = live
        var requests = 0
        val callbacks =
            BoardTaskWindowCallbacks(
                viewport = { live = it },
                previous = {},
                more = {
                    requests++
                    val response = BoardTaskSummaryPage(CollectionPage((301..350).map(::summary), "next", "v1"), false)
                    val plan =
                        BoardTaskWindowPagePlan.create(
                            window.value,
                            response,
                            BoardTaskWindowRead(BoardTaskPageQuery(2, 3, cursor = "page"), false),
                            live,
                            emptySet(),
                        ) as Outcome.Success
                    window.value = window.value.copy(items = requireNotNull(plan.value).rows, hasMore = false)
                },
                retry = {},
                bookmark = { bookmark = it },
            )
        render(window::value, list, preview::value, callbacks)
        compose.runOnIdle { preview.value = BoardDragPreview(999, 100, -1, 0) }
        compose.runOnIdle {
            list.requestScrollToItem(295)
            preview.value = preview.value?.copy(scrollEpoch = 1)
        }
        compose.runOnIdle {
            assertEquals(1, requests)
            assertEquals(300, window.value.items.size)
            assertEquals(
                350,
                window.value.items
                    .last()
                    .id,
            )
            assertEquals(1, bookmark.taskId)
            // The pre-append list clamps the requested offset to fill its viewport.
            assertEquals(firstKey(list), live.taskId)
            assertTrue(live.taskId >= 280)
        }
    }

    @Test fun retainedIdentityKeepsOffsetDuringPrependAndTailEviction() {
        val window = mutableStateOf(state(51..350))
        val list = LazyListState(firstVisibleItemIndex = 189, firstVisibleItemScrollOffset = 13)
        render(window::value, list)
        compose.runOnIdle {
            assertEquals(240, firstKey(list))
            window.value = state(1..300).copy(restore = BoardTaskViewport(240, 13), restoreVersion = 1)
        }
        compose.runOnIdle {
            assertEquals(240, firstKey(list))
            assertEquals(13, list.firstVisibleItemScrollOffset)
        }
    }

    @Test fun staleRestoreBookmarkNeverOverridesNewerPositionOrAddsALoadingRow() {
        val window = mutableStateOf(state(1..300))
        val list = LazyListState(firstVisibleItemIndex = 239, firstVisibleItemScrollOffset = 13)
        render(window::value, list)
        compose.runOnIdle { list.requestScrollToItem(189, 7) }
        compose.runOnIdle {
            assertEquals(190, firstKey(list))
            window.value = window.value.copy(loading = true, restore = BoardTaskViewport(240, 13), restoreVersion = 2)
        }
        compose.runOnIdle {
            assertEquals(190, firstKey(list))
            assertEquals(7, list.firstVisibleItemScrollOffset)
            assertEquals(300, list.layoutInfo.totalItemsCount)
            window.value = state(51..350).copy(restore = BoardTaskViewport(240, 13), restoreVersion = 3)
        }
        compose.runOnIdle {
            assertEquals(190, firstKey(list))
            assertEquals(7, list.firstVisibleItemScrollOffset)
            assertEquals(300, list.layoutInfo.totalItemsCount)
        }
    }

    @Test fun reopenedActorInitialisesBookmarkOffsetOnceAndOnlyNewActorChangesListState() {
        val entry = mutableStateOf(BoardTaskWindowEntry(1, state(25..74), BoardTaskViewport(25, 13)))
        lateinit var list: LazyListState
        lateinit var initial: LazyListState
        compose.setContent { list = rememberBoardTaskWindowListState(entry.value) }
        compose.runOnIdle {
            initial = list
            assertEquals(0, list.firstVisibleItemIndex)
            assertEquals(13, list.firstVisibleItemScrollOffset)
            entry.value = entry.value.copy(window = state(25..124), initialViewport = BoardTaskViewport(25, 29))
        }
        compose.runOnIdle {
            assertSame(initial, list)
            assertEquals(13, list.firstVisibleItemScrollOffset)
            entry.value = BoardTaskWindowEntry(2, state(75..124), BoardTaskViewport(75, 21))
        }
        compose.runOnIdle {
            assertNotSame(initial, list)
            assertEquals(0, list.firstVisibleItemIndex)
            assertEquals(21, list.firstVisibleItemScrollOffset)
        }
    }

    @Test fun saveableEntryReturnKeepsExpansionAndRealTaskPixelsWithoutRewindingNewerInput() {
        val visible = mutableStateOf(true)
        val entry = mutableStateOf(BoardTaskWindowEntry(4, state(51..350)))
        val ui =
            BoardUiState(
                workspaceId = 1,
                boardId = 2,
                read = BoardReadState(board = Board(2, 1, name = "Board"), owner = CollectionOwner("test", 1, 4, 8)),
            )
        lateinit var route: BoardRouteViewportState
        lateinit var list: LazyListState
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            if (visible.value) {
                holder.SaveableStateProvider("board") {
                    route = rememberBoardRouteViewportState(ui)
                    list = rememberBoardTaskWindowListState(entry.value, route, 3)
                    BoardTaskWindowViewportEffect(
                        entry.value.window,
                        list,
                        BoardTaskWindowCallbacks({}, {}, {}, {}).rememberIn(route, 3),
                    )
                    LazyColumn(Modifier.width(320.dp).height(440.dp), state = list) {
                        items(entry.value.window.items, key = { it.id }) { Text(it.title, Modifier.height(80.dp)) }
                    }
                }
            }
        }
        compose.runOnIdle {
            route.toggleExpanded(3)
            list.requestScrollToItem(189, 13)
        }
        compose.runOnIdle {
            assertEquals(240, firstKey(list))
            assertEquals(13, list.firstVisibleItemScrollOffset)
            visible.value = false
        }
        compose.runOnIdle { visible.value = true }
        compose.runOnIdle {
            assertTrue(route.column(3).expanded)
            assertEquals(240, firstKey(list))
            assertEquals(13, list.firstVisibleItemScrollOffset)
            list.requestScrollToItem(139, 7)
        }
        compose.runOnIdle {
            assertEquals(190, firstKey(list))
            entry.value = entry.value.copy(window = state(1..300), initialViewport = BoardTaskViewport(240, 13))
        }
        compose.runOnIdle {
            assertEquals(190, firstKey(list))
            assertEquals(7, list.firstVisibleItemScrollOffset)
        }
    }

    private fun render(
        window: () -> BoardTaskWindowState,
        list: LazyListState,
        preview: () -> BoardDragPreview? = { null },
        callbacks: BoardTaskWindowCallbacks = BoardTaskWindowCallbacks({}, {}, {}, {}),
        placeholderBounds: (Rect?) -> Unit = {},
        density: (androidx.compose.ui.unit.Density) -> Unit = {},
    ) {
        compose.setContent {
            density(LocalDensity.current)
            MaterialTheme {
                Box(Modifier.width(320.dp).height(600.dp)) {
                    WindowedBoardColumn(
                        column = BoardColumnSummary(KanbanColumn(3, 2, "Open", 0), 500, "Open"),
                        window = window(),
                        listState = list,
                        callbacks = callbacks,
                        interactions = BoardTaskWindowInteractions({}, {}, { _, _, _ -> }, {}, {}, {}),
                        tagCatalog = emptyList(),
                        pending = emptySet(),
                        collapsed = false,
                        reorderEnabled = true,
                        onToggle = {},
                        onCreateTask = {},
                        onEdit = {},
                        onDelete = {},
                        onReorderTasks = {},
                        preview = preview(),
                        onPlaceholderBounds = placeholderBounds,
                    )
                }
            }
        }
    }

    private fun firstKey(list: LazyListState) =
        list.layoutInfo.visibleItemsInfo
            .first()
            .key

    private fun state(ids: IntRange) = BoardTaskWindowState(items = ids.map(::summary), loaded = true, collectionVersion = "v1")

    private fun summary(id: Int) =
        BoardTaskSummary(
            id,
            2,
            "Task $id",
            "preview",
            "Open",
            id.toLong(),
            "None",
            "",
            false,
            false,
            null,
            null,
            null,
            null,
            0,
            0,
            0,
            "None",
            emptyList(),
        )
}
