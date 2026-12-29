package com.johnsontech.kanbantasker

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollToIndex
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.ui.BoardChoiceActions
import com.johnsontech.kanbantasker.core.ui.BoardChoiceContent
import com.johnsontech.kanbantasker.core.ui.BoardChoiceState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ScrollPageContinuationInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun pickerScrollLoadsOnceAndRetainsExistingRows() {
        var requests = 0
        val state = mutableStateOf(page(50))
        compose.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    BoardChoiceContent(state.value, BoardChoiceActions(loadMore = { requests++ }), select = {})
                }
            }
        }
        compose.runOnIdle { assertEquals(0, requests) }
        compose.onNode(hasScrollAction()).performScrollToIndex(50)
        compose.runOnIdle {
            assertEquals(1, requests)
            state.value = state.value.copy(loading = true)
        }
        compose.runOnIdle { state.value = state.value.copy(loading = false) }
        compose.runOnIdle {
            assertEquals(1, requests)
            state.value = page(100)
        }
        compose.onNode(hasScrollAction()).performScrollToIndex(100)
        compose.runOnIdle {
            assertEquals(2, requests)
            assertEquals((1..100).toList(), state.value.items.map { it.id })
            state.value = state.value.copy(readerGeneration = 1)
        }
        compose.runOnIdle { assertEquals(3, requests) }
    }

    @Test
    fun failedContinuationCannotAutomaticallyRepeat() {
        var requests = 0
        val state = mutableStateOf(page(50).copy(error = AppError.Network("Offline")))
        compose.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    BoardChoiceContent(state.value, BoardChoiceActions(loadMore = { requests++ }), select = {})
                }
            }
        }
        compose.onNode(hasScrollAction()).performScrollToIndex(50)
        compose.runOnIdle { assertEquals(0, requests) }
    }

    @Test
    fun idleVisibleEdgeWaitsForReadinessThenLoadsOnlyOnce() {
        var requests = 0
        val state = mutableStateOf(page(1).copy(loading = true))
        val enabled = mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    BoardChoiceContent(
                        state.value,
                        BoardChoiceActions(loadMore = { requests++ }),
                        enabled = enabled.value,
                        select = {},
                    )
                }
            }
        }
        compose.runOnIdle {
            assertEquals(0, requests)
            state.value = state.value.copy(loading = false)
        }
        compose.runOnIdle {
            assertEquals(0, requests)
            enabled.value = true
        }
        compose.waitUntil { requests == 1 }
        compose.runOnIdle { state.value = state.value.copy(loading = true) }
        compose.runOnIdle {
            state.value = state.value.copy(loading = false)
            enabled.value = false
        }
        compose.runOnIdle {
            enabled.value = true
            state.value = state.value.copy(publication = state.value.publication + 1)
        }
        compose.runOnIdle { assertEquals(1, requests) }
    }

    private fun page(count: Int) =
        BoardChoiceState(
            workspaceId = 7,
            items = (1..count).map { BoardCatalogItem(it, 7, "Board $it", "") },
            totalCount = 200,
            loaded = true,
            hasMore = true,
        )
}
