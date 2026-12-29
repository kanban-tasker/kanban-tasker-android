package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DeleteBoardDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun openingAndCancellingNeverDeleteTheBoard() {
        var deletes = 0
        var dismissals = 0
        compose.setContent {
            MaterialTheme {
                DeleteBoardDialog("Roadmap", { dismissals++ }, { deletes++ })
            }
        }
        compose.onNodeWithText("Delete Roadmap?").assertIsDisplayed()
        compose
            .onNodeWithText("This permanently deletes the board and all its tasks. This cannot be undone.")
            .assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, deletes) }
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle {
            assertEquals(1, dismissals)
            assertEquals(0, deletes)
        }
    }

    @Test
    fun onlyExplicitDeleteConfirmationInvokesTheMutation() {
        var deletes = 0
        compose.setContent {
            MaterialTheme {
                DeleteBoardDialog("Roadmap", {}, { deletes++ })
            }
        }
        compose.runOnIdle { assertEquals(0, deletes) }
        compose.onNodeWithText("Delete board").performClick()
        compose.runOnIdle { assertEquals(1, deletes) }
    }
}
