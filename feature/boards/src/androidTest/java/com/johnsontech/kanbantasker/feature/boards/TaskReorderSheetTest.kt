package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TaskReorderSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test fun summaryRowsAreLazyAndSaveCancelRemainVisibleAfterScrolling() {
        compose.setContent {
            MaterialTheme {
                TaskReorderSheet(state(), {}, {}, {}, { _, _ -> }, {}, TaskOrderReadActions(), {})
            }
        }
        compose.onNodeWithTag(TASK_ORDER_ROWS_TAG).performScrollToIndex(250)
        compose.onNodeWithText("Task 251").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Save order").assertIsDisplayed().assertIsNotEnabled()
    }

    @Test fun talkBackButtonsEditTheDraftAndErrorRetryOnlyReads() {
        val value = mutableStateOf(state())
        var saves = 0
        var reads = 0
        compose.setContent {
            MaterialTheme {
                TaskReorderSheet(
                    state = value.value,
                    onDismiss = {},
                    onDismissDiscard = {},
                    onDiscard = {},
                    onMove = { id, delta -> value.value = value.value.move(id, delta) },
                    onSave = { saves++ },
                    reads = TaskOrderReadActions(refresh = { reads++ }),
                    onViewPlans = {},
                )
            }
        }
        compose.onNodeWithContentDescription("Move Task 1 down").performClick()
        compose.onNodeWithText("Save order").assertIsEnabled()
        compose.runOnIdle {
            assertEquals(listOf(2, 1, 3), value.value.draftTaskIds.take(3))
            value.value = value.value.copy(readRequired = true, error = AppError.Network("Read the order before retrying"))
        }
        compose.onNodeWithText("Save order").assertIsNotEnabled()
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle {
            assertEquals(1, reads)
            assertEquals(0, saves)
        }
    }

    private fun state(): TaskReorderUiState {
        val order = (1..300).toList()
        return TaskReorderUiState(
            columnId = 3,
            columnName = "Open",
            authoritativeTaskIds = order,
            draftTaskIds = order,
            window =
                BoardTaskWindowState(
                    items = order.map(::summary),
                    loaded = true,
                    collectionVersion = "200",
                    totalCount = 1000,
                    hasMore = true,
                ),
        )
    }

    private fun summary(id: Int) =
        BoardTaskSummary(
            id,
            2,
            "Task $id",
            "",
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
