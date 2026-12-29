package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.johnsontech.kanbantasker.core.model.AccountDeletionOperation
import com.johnsontech.kanbantasker.core.model.AccountDeletionRecovery
import com.johnsontech.kanbantasker.core.model.AccountDeletionState
import com.johnsontech.kanbantasker.feature.account.DeletionRecoveryNotice
import com.johnsontech.kanbantasker.feature.account.DeletionRecoveryUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DeletionRecoveryPresentationInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    private val recovery = AccountDeletionRecovery("https://api.example.test", 1, "operation", "receipt", System.currentTimeMillis(), 0)

    @Test fun automaticObservationHasSteadyLabelAndReviewAllowsSafeStatusCheck() {
        var checks = 0
        var state by mutableStateOf(DeletionRecoveryUiState(recovery = recovery, busy = true, signedIn = true))
        compose.setContent {
            MaterialTheme { DeletionRecoveryNotice(state, { checks++ }, {}, {}) }
        }
        compose.onNodeWithText("Checking automatically…").assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle {
            state =
                state.copy(
                    busy = false,
                    operation =
                        AccountDeletionOperation(
                            "operation",
                            AccountDeletionState.RECONCILIATION_REQUIRED,
                            false,
                            null,
                            0,
                            "receipt",
                        ),
                )
        }
        compose.onNodeWithText("Check status").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, checks) }
    }

    @Test fun completedCleanupRemovesRecoveryDialog() {
        var state by mutableStateOf(DeletionRecoveryUiState(recovery = recovery, signedIn = true))
        compose.setContent {
            MaterialTheme { DeletionRecoveryNotice(state, {}, {}, {}) }
        }
        compose.onNodeWithText("Account deletion").assertIsDisplayed()
        compose.runOnIdle { state = DeletionRecoveryUiState() }
        compose.onNodeWithText("Account deletion").assertDoesNotExist()
    }
}
