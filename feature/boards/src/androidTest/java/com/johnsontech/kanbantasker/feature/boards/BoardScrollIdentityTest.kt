package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

class BoardScrollIdentityTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun insertingBeforeViewportKeepsTheSameCardVisible() {
        val tasks = mutableStateOf((1..200).map { KanbanTask(it, 9, "Fixture $it", category = "Open") })
        val listState = LazyListState(firstVisibleItemIndex = 50, firstVisibleItemScrollOffset = 12)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(320.dp).height(600.dp)) {
                    BoardColumn(
                        column = KanbanColumn(1, 9, "Open", 0),
                        tasks = tasks.value,
                        authoritativeTaskCount = tasks.value.size,
                        tagCatalog = emptyList(),
                        listState = listState,
                        collapsed = false,
                        pending = emptySet(),
                        insertionIndex = null,
                        reorderEnabled = true,
                        onToggle = {},
                        onOpenTask = {},
                        onMoveSheet = {},
                        onCreateTask = {},
                        onEdit = {},
                        onDelete = {},
                        onReorderTasks = {},
                        onDragStart = { _, _, _ -> },
                        onDrag = {},
                        onDragEnd = {},
                    )
                }
            }
        }
        var oldKey: Any? = null
        var oldOffset = 0
        compose.runOnIdle {
            oldKey =
                listState.layoutInfo.visibleItemsInfo
                    .first()
                    .key
            oldOffset = listState.firstVisibleItemScrollOffset
            tasks.value = listOf(KanbanTask(201, 9, "Inserted", category = "Open")) + tasks.value
        }
        compose.runOnIdle {
            assertEquals("task-51", oldKey)
            assertEquals(
                oldKey,
                listState.layoutInfo.visibleItemsInfo
                    .first()
                    .key,
            )
            assertEquals(oldOffset, listState.firstVisibleItemScrollOffset)
        }
    }

    @Test
    fun columnReorderingRetainsExistingStatesAndPrunesRemovedColumns() {
        val columns = mutableStateOf(listOf(KanbanColumn(1, 9, "Open", 0), KanbanColumn(2, 9, "Review", 1)))
        var states = emptyMap<Int, LazyListState>()
        compose.setContent { states = rememberColumnListStates(columns.value) }
        lateinit var first: LazyListState
        lateinit var second: LazyListState
        compose.runOnIdle {
            first = states.getValue(1)
            second = states.getValue(2)
            columns.value = listOf(columns.value[1], columns.value[0], KanbanColumn(3, 9, "Closed", 2))
        }
        compose.runOnIdle {
            assertSame(first, states.getValue(1))
            assertSame(second, states.getValue(2))
            columns.value = columns.value.filter { it.id != 1 }
        }
        compose.runOnIdle {
            assertFalse(states.containsKey(1))
            assertSame(second, states.getValue(2))
            columns.value = listOf(KanbanColumn(2, 10, "New board", 0))
        }
        compose.runOnIdle { assertNotSame(second, states.getValue(2)) }
    }
}
