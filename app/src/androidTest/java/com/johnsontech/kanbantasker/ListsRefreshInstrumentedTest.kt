package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListCatalogItem
import com.johnsontech.kanbantasker.core.model.ListTagGroup
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import com.johnsontech.kanbantasker.feature.lists.ListActions
import com.johnsontech.kanbantasker.feature.lists.ListCardPagingState
import com.johnsontech.kanbantasker.feature.lists.ListConversionActions
import com.johnsontech.kanbantasker.feature.lists.ListEditorActions
import com.johnsontech.kanbantasker.feature.lists.ListGrouping
import com.johnsontech.kanbantasker.feature.lists.ListItemEditorActions
import com.johnsontech.kanbantasker.feature.lists.ListItemEditorState
import com.johnsontech.kanbantasker.feature.lists.ListItemPagingState
import com.johnsontech.kanbantasker.feature.lists.ListPageSession
import com.johnsontech.kanbantasker.feature.lists.ListPagedAction
import com.johnsontech.kanbantasker.feature.lists.ListTagPagingState
import com.johnsontech.kanbantasker.feature.lists.ListVisibleWindowState
import com.johnsontech.kanbantasker.feature.lists.ListsPagingState
import com.johnsontech.kanbantasker.feature.lists.ListsScreen
import com.johnsontech.kanbantasker.feature.lists.ListsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ListsRefreshInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun completeAnchoredResultsHaveNoRedundantBeginningActions() {
        show(pagedState(totalItems = 2)) {}

        compose.onNodeWithText("Delivery").assertIsDisplayed()
        compose.onNodeWithText("Item 1").assertIsDisplayed()
        compose.onAllNodesWithText("Go to beginning").assertCountEquals(0)
    }

    @Test
    fun completeResultsHaveOneSummaryAndReadableFilterLabels() {
        show(pagedState(totalItems = 2)) {}

        compose.onNodeWithText("Manual").assertIsDisplayed()
        compose.onNodeWithText("Due date").assertIsDisplayed()
        compose.onNodeWithText("Tags").assertIsDisplayed()
        compose.onNodeWithText("Show completed").assertIsDisplayed()
        compose.onNodeWithText("1 list • — matching items").assertIsDisplayed()
        compose.onAllNodesWithText("2 shown • 2 matching items").assertCountEquals(0)
    }

    @Test
    fun partialAnchoredItemsUseScrollPagingWithoutTechnicalRecoveryButtons() {
        show(pagedState(totalItems = 20)) {}

        compose.onAllNodesWithText("Go to beginning").assertCountEquals(0)
        compose.onAllNodesWithText("Load more").assertCountEquals(0)
        compose.onAllNodesWithText("Continue to next window").assertCountEquals(0)
    }

    @Test
    fun boundedBatchReplacementKeepsTheVisibleItemAtItsPixelOffsetInBothDirections() {
        val current = mutableStateOf(windowState(1..200))
        compose.setContent { MaterialTheme { ListsScreen(current.value, actions {}, onBack = {}) } }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Item 195"))
        compose.onNodeWithText("Item 195").assertIsDisplayed()
        val laterOffset =
            compose
                .onNodeWithText("Item 195")
                .fetchSemanticsNode()
                .boundsInRoot.top

        compose.runOnIdle { current.value = windowState(151..350) }
        compose.onNodeWithText("Item 195").assertIsDisplayed()
        assertEquals(
            laterOffset,
            compose
                .onNodeWithText("Item 195")
                .fetchSemanticsNode()
                .boundsInRoot.top,
            1f,
        )

        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Item 152"))
        val earlierOffset =
            compose
                .onNodeWithText("Item 152")
                .fetchSemanticsNode()
                .boundsInRoot.top
        compose.runOnIdle { current.value = windowState(101..300) }
        compose.onNodeWithText("Item 152").assertIsDisplayed()
        assertEquals(
            earlierOffset,
            compose
                .onNodeWithText("Item 152")
                .fetchSemanticsNode()
                .boundsInRoot.top,
            1f,
        )
    }

    @Test
    fun scrollingToEitherRetainedEdgeRequestsItsDirectionWithoutPagingButtons() {
        val events = mutableListOf<ListPagedAction.WindowEdge>()
        val state = windowState(51..100)
        val callbacks = actions {}.copy(paging = { if (it is ListPagedAction.WindowEdge) events += it })
        compose.setContent { MaterialTheme { ListsScreen(state, callbacks, onBack = {}) } }

        compose.runOnIdle { events.clear() }

        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Item 100"))
        compose.runOnIdle { assertTrue(events.any { !it.earlier }) }
        compose.runOnIdle { events.clear() }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Item 51"))
        compose.onNode(hasScrollAction()).performTouchInput { swipeDown() }
        compose.runOnIdle { assertTrue(events.any { it.earlier }) }
        compose.onAllNodesWithText("Go to beginning").assertCountEquals(0)
        compose.onAllNodesWithText("Load more").assertCountEquals(0)
    }

    @Test
    fun tagHeaderBatchReplacementKeepsItsVisiblePositionInBothDirections() {
        val current = mutableStateOf(tagWindowState(1..200))
        compose.setContent { MaterialTheme { ListsScreen(current.value, actions {}, onBack = {}) } }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Group 195 • 50 items"))
        val laterOffset = rowOffset("Group 195 • 50 items")

        compose.runOnIdle { current.value = tagWindowState(151..350) }
        compose.onNodeWithText("Group 195 • 50 items").assertIsDisplayed()
        assertEquals(laterOffset, rowOffset("Group 195 • 50 items"), 1f)
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Group 152 • 50 items"))
        val earlierOffset = rowOffset("Group 152 • 50 items")

        compose.runOnIdle { current.value = tagWindowState(101..300) }
        compose.onNodeWithText("Group 152 • 50 items").assertIsDisplayed()
        assertEquals(earlierOffset, rowOffset("Group 152 • 50 items"), 1f)
    }

    @Test
    fun refreshRestoresTheItemOffsetAfterCatalogAndWindowReplacement() {
        val current = mutableStateOf(windowState(1..200))
        compose.setContent { MaterialTheme { ListsScreen(current.value, actions {}, onBack = {}) } }
        compose.onNode(hasScrollAction()).performScrollToIndex(150)
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp(startY = centerY, endY = centerY - 12f, durationMillis = 1000) }
        val offset = rowOffset("Item 150")
        val previous = requireNotNull(current.value.paging)
        val refreshedSession = requireNotNull(previous.session).copy(generation = 2)

        compose.runOnIdle {
            current.value = current.value.copy(paging = ListsPagingState(refreshedSession, ListCardPagingState(loading = true)))
        }
        compose.onNodeWithText("Loading lists").assertIsDisplayed()
        val fresh = windowState(150..199)
        val freshPage = requireNotNull(fresh.paging)
        val items = requireNotNull(freshPage.windows[1]?.items).copy(restoredItemId = 150, restoreGeneration = 100)
        compose.runOnIdle {
            current.value =
                fresh.copy(
                    paging =
                        freshPage.copy(
                            session = refreshedSession,
                            catalog = freshPage.catalog.copy(restoreListId = 1, restoreGeneration = 99),
                            windows = mapOf(1 to ListVisibleWindowState(items = items)),
                        ),
                )
        }
        compose.onNodeWithText("Item 150").assertIsDisplayed()
        assertEquals(offset, rowOffset("Item 150"), 1f)
    }

    private fun rowOffset(title: String) =
        compose
            .onNodeWithText(title)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun tagWindowState(ids: IntRange): ListsUiState {
        val state = windowState(ids)
        val page = requireNotNull(state.paging)
        val groups = ids.map { ListTagGroup(ListTagGroupKey.Protected("handle-$it", "group-$it"), false, "Group $it", 50) }
        val tags = ListTagPagingState(groups = groups, groupCount = 500, loaded = true, hasMore = true, hasEarlier = ids.first > 1)

        return state.copy(grouping = ListGrouping.TAG, paging = page.copy(windows = mapOf(1 to ListVisibleWindowState(tags = tags))))
    }

    private fun windowState(ids: IntRange): ListsUiState {
        val state = pagedState(500)
        val page = requireNotNull(state.paging)
        val items =
            ListItemPagingState(
                items = ids.map { TaskListItem(it, 1, "Item $it") },
                totalCount = 500,
                loaded = true,
                hasMore = true,
                hasEarlier = ids.first > 1,
                publication = ids.first.toLong(),
            )

        return state.copy(paging = page.copy(windows = mapOf(1 to ListVisibleWindowState(items = items))))
    }

    private fun pagedState(totalItems: Int): ListsUiState {
        val items = (1..2).map { TaskListItem(it, 1, "Item $it") }
        val catalog = ListCatalogItem(1, 1, "Delivery", "", "#336699", "list", 0, totalItems, 0)
        return ListsUiState(
            workspaceId = 1,
            loading = false,
            paging =
                ListsPagingState(
                    session = ListPageSession(CollectionOwner("fixture", 1, 1, 1), 1, 1),
                    catalog =
                        ListCardPagingState(
                            items = listOf(catalog),
                            totalCount = 1,
                            loaded = true,
                            isAnchoredWindow = true,
                        ),
                    windows =
                        mapOf(
                            1 to
                                ListVisibleWindowState(
                                    items =
                                        ListItemPagingState(
                                            items = items,
                                            totalCount = totalItems,
                                            loaded = true,
                                            isAnchoredWindow = true,
                                        ),
                                ),
                        ),
                ),
        )
    }

    @Test
    fun toolbarRefreshWorksWithAnEmptyList() {
        var refreshes = 0
        show(ListsUiState(workspaceId = 1, loading = false)) { refreshes++ }

        compose.onNodeWithContentDescription("Refresh lists").assertIsDisplayed().performClick()

        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun pullToRefreshWorksWithAnEmptyList() {
        var refreshes = 0
        show(ListsUiState(workspaceId = 1, loading = false)) { refreshes++ }

        compose.onNode(hasScrollAction()).performTouchInput { swipeDown() }

        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun pullToRefreshKeepsLoadedListsVisible() {
        var refreshes = 0
        show(
            ListsUiState(workspaceId = 1, loading = false, lists = listOf(TaskList(1, 1, "Physical refresh check"))),
        ) { refreshes++ }

        compose.onNode(hasScrollAction()).performTouchInput { swipeDown() }

        compose.runOnIdle { assertEquals(1, refreshes) }
        compose.onNodeWithText("Physical refresh check").assertIsDisplayed()
    }

    @Test
    fun failedInitialLoadHasACompactBannerAndCanBePulledToRefresh() {
        var refreshes = 0
        show(ListsUiState(workspaceId = 1, loading = false, error = AppError.Network("offline"))) { refreshes++ }

        val viewport = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        val banner = compose.onNodeWithTag("lists-load-error").fetchSemanticsNode().boundsInRoot
        assertTrue("The error surface must remain sized to its content", banner.height < viewport.height)
        compose.onNode(hasScrollAction()).performTouchInput { swipeDown() }

        compose.runOnIdle { assertEquals(1, refreshes) }
        compose.onNodeWithTag("lists-load-error").assertIsDisplayed()
    }

    @Test
    fun toolbarRefreshIsDisabledWhileRefreshing() {
        show(ListsUiState(workspaceId = 1, loading = false, refreshing = true)) {}

        compose.onNodeWithContentDescription("Refresh lists").assertIsNotEnabled()
    }

    @Test
    fun itemFormKeepsFieldsAlignedAndActionsReachableWhileEditing() {
        val initial = ListItemEditorState(1, TaskListItemDraft(listId = 2, title = ""))
        val editor = mutableStateOf(initial)
        var saved = false
        val callbacks = actions {}
        compose.setContent {
            MaterialTheme {
                ListsScreen(
                    ListsUiState(workspaceId = 1, loading = false, itemEditor = editor.value),
                    callbacks.copy(
                        itemEditor =
                            callbacks.itemEditor.copy(
                                changeDraft = { editor.value = editor.value.copy(draft = it) },
                                save = { saved = true },
                            ),
                    ),
                    onBack = {},
                )
            }
        }
        val title = compose.onNodeWithText("Title")
        val notes = compose.onNodeWithText("Notes")
        val titleBounds = title.fetchSemanticsNode().boundsInRoot
        val notesBounds = notes.fetchSemanticsNode().boundsInRoot
        assertEquals(titleBounds.left, notesBounds.left, 1f)
        assertEquals(titleBounds.right, notesBounds.right, 1f)
        compose.onNodeWithText("Save").assertIsNotEnabled()
        title.performClick().performTextInput("Review delivery")
        compose.onNodeWithText("Weekly").performScrollTo().performClick()
        compose.onNodeWithText("Repeat interval").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertTrue(saved)
            assertEquals("Review delivery", editor.value.draft.title)
            assertEquals("Weekly", editor.value.draft.recurrenceKind)
        }
    }

    private fun show(
        state: ListsUiState,
        refresh: () -> Unit,
    ) {
        compose.setContent {
            MaterialTheme {
                ListsScreen(state, actions(refresh), onBack = {})
            }
        }
    }

    private fun actions(refresh: () -> Unit) =
        ListActions(
            refresh = refresh,
            setQuery = {},
            toggleCompletedFilter = {},
            setGrouping = {},
            listEditor = ListEditorActions({}, {}, {}, {}, {}, {}),
            itemEditor = ListItemEditorActions({}, {}, {}, {}, {}, {}),
            conversion = ListConversionActions({ _, _ -> }, {}, {}, {}, {}, {}),
            archiveList = {},
            toggleItem = { _, _ -> },
            archiveItem = { _, _ -> },
            moveItem = { _, _, _ -> },
            clearError = {},
        )
}
