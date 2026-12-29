package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.TaskTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TagCatalogRowsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun stableTagIdentityKeepsPixelOffsetDuringPrependAndEviction() {
        val state = mutableStateOf(state(51..350))
        val list = LazyListState(189, 13)
        compose.setContent {
            MaterialTheme {
                TagCatalogRows(state.value, {}, {}, Modifier.width(320.dp).height(600.dp), list)
            }
        }
        compose.runOnIdle {
            assertEquals(240, firstKey(list))
            state.value = state(1..300)
        }
        compose.runOnIdle {
            assertEquals(240, firstKey(list))
            assertEquals(13, list.firstVisibleItemScrollOffset)
            state.value = state(101..400)
        }
        compose.runOnIdle {
            assertEquals(240, firstKey(list))
            assertEquals(13, list.firstVisibleItemScrollOffset)
            assertEquals(300, list.layoutInfo.totalItemsCount)
        }
    }

    @Test fun approachingTheEdgeRequestsContinuationOnceWithoutAddingLoadingRows() {
        val state = mutableStateOf(state(1..50).let { it.copy(window = it.window.copy(hasMore = true)) })
        val actions = mutableListOf<TagCatalogAction>()
        val list = LazyListState(43, 9)
        compose.setContent {
            MaterialTheme {
                TagCatalogRows(state.value, actions::add, {}, Modifier.width(320.dp).height(600.dp), list)
            }
        }
        compose.runOnIdle {
            assertTrue(actions.any { it is TagCatalogAction.Viewport })
            assertEquals(1, actions.filterIsInstance<TagCatalogAction.Continue>().size)
            state.value = state.value.copy(window = state.value.window.copy(loading = true))
        }
        compose.runOnIdle {
            assertEquals(50, list.layoutInfo.totalItemsCount)
            state.value = state.value.copy(window = state.value.window.copy(loading = false))
        }
        compose.runOnIdle {
            assertEquals(1, actions.filterIsInstance<TagCatalogAction.Continue>().size)
            assertEquals(50, list.layoutInfo.totalItemsCount)
        }
    }

    private fun firstKey(list: LazyListState) =
        list.layoutInfo.visibleItemsInfo
            .first()
            .key

    private fun state(ids: IntRange): TagCatalogUiState {
        val tags = ids.map { TaskTag(it, 1, "Tag $it", colorHex = "#123456") }
        return TagCatalogUiState(
            workspaceId = 1,
            tags = tags,
            window = TagCatalogWindowState(items = tags, loaded = true, collectionVersion = "v1"),
        )
    }
}
