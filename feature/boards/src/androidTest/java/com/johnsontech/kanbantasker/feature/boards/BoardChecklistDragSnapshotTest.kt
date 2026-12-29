package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.TaskDisplayPreferences
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.ui.BoardTaskDragCard
import com.johnsontech.kanbantasker.core.ui.BoardTaskDragSnapshot
import com.johnsontech.kanbantasker.core.ui.BoardTaskSummaryCard
import com.johnsontech.kanbantasker.core.ui.InlineChecklistHost
import com.johnsontech.kanbantasker.core.ui.InlineChecklistKey
import com.johnsontech.kanbantasker.core.ui.InlineChecklistState
import com.johnsontech.kanbantasker.core.ui.LocalBoardTaskWorkspace
import com.johnsontech.kanbantasker.core.ui.LocalTaskDisplayPreferences
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardActions
import com.johnsontech.kanbantasker.core.ui.boardTaskDragSnapshotFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BoardChecklistDragSnapshotTest {
    @get:Rule val compose = createComposeRule()

    @Test fun expandedChecklistSurvivesSourceDisposalWithoutNewReadsOrWrites() {
        val key = InlineChecklistKey(1, 9, 1)
        val steps = (1..5).map { TaskStep(it, 1, "Checklist step $it", it <= 2, it) }
        val state = InlineChecklistState(steps, 5, 2, visibleCount = 5, loading = false)
        val checklists = mutableStateOf(mapOf(key to state))
        val ghost = mutableStateOf<BoardTaskDragSnapshot?>(null)
        val task =
            BoardLayoutTestFixture
                .task(
                    1,
                    "Whole card",
                ).copy(stepCount = 5, completedStepCount = 2, descriptionPreview = "Keep this description")
        var capture: (BoardTaskSummary) -> BoardTaskDragSnapshot = { error("Not composed") }
        var callbacks = 0
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalBoardTaskWorkspace provides 1,
                    LocalTaskDisplayPreferences provides TaskDisplayPreferences(boardDetailed = true),
                ) {
                    InlineChecklistHost(checklists.value, { callbacks++ }) {
                        capture = boardTaskDragSnapshotFactory(emptyList())
                        Box(Modifier.width(300.dp).testTag("appearance")) {
                            val snapshot = ghost.value
                            if (snapshot == null) {
                                BoardTaskSummaryCard(task, TaskSummaryCardActions({}, {}))
                            } else {
                                BoardTaskDragCard(snapshot)
                            }
                        }
                    }
                }
            }
        }
        val before = compose.onNodeWithTag("appearance").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle {
            ghost.value = capture(task)
            checklists.value = emptyMap()
        }
        val after = compose.onNodeWithTag("appearance").fetchSemanticsNode().boundsInRoot
        assertEquals(before.height, after.height, 1f)
        assertEquals(before.width, after.width, 1f)
        compose.runOnIdle {
            assertEquals(steps, ghost.value?.checklist?.visibleSteps)
            assertEquals("Keep this description", ghost.value?.presentation?.supportingDescription)
            // Only the source acquires/releases its lease. The ghost never attaches or toggles.
            assertEquals(2, callbacks)
            assertTrue(
                ghost.value
                    ?.checklist
                    ?.steps
                    ?.get(0)
                    ?.isComplete == true,
            )
        }
    }
}
