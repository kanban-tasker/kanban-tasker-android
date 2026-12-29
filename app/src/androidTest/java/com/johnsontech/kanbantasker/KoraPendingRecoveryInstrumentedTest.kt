package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.feature.ai.KoraActions
import com.johnsontech.kanbantasker.feature.ai.KoraConversationNavigation
import com.johnsontech.kanbantasker.feature.ai.KoraConversationScreen
import com.johnsontech.kanbantasker.feature.ai.KoraOutgoingMessage
import com.johnsontech.kanbantasker.feature.ai.KoraOutgoingStatus
import com.johnsontech.kanbantasker.feature.ai.KoraUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class KoraPendingRecoveryInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun uncertainActionExplainsTheOutcomeWithoutOfferingExecution() {
        verifyUnresolvedAction("execution_unknown", "Couldn't confirm this action")
    }

    @Test
    fun interruptedActionShowsUncertaintyAndRefreshNeverExecutesIt() {
        verifyUnresolvedAction("executing", "Action outcome not confirmed")
    }

    private fun verifyUnresolvedAction(
        status: String,
        heading: String,
    ) {
        var executions = 0
        var statusReads = 0
        compose.setContent {
            MaterialTheme {
                KoraConversationScreen(
                    state =
                        KoraUiState(
                            workspaceId = 1,
                            loading = false,
                            aiEnabled = true,
                            pendingActionCount = 1,
                            pendingActions =
                                listOf(
                                    AiConversationAction(
                                        id = 1,
                                        conversationMessageId = 2,
                                        name = "create_task",
                                        description = "Create task",
                                        status = status,
                                        isAutoApplied = true,
                                        createdAt = InstantValue(Instant.EPOCH),
                                    ),
                                ),
                        ),
                    actions =
                        KoraActions(
                            newConversation = {},
                            send = {},
                            quote = {},
                            clearQuote = {},
                            executeAction = { executions++ },
                            resumePendingActions = { statusReads++ },
                            requestDeleteCurrent = {},
                            retry = {},
                            refresh = {},
                        ),
                    navigation = KoraConversationNavigation({}, {}, {}),
                )
            }
        }
        compose.onNodeWithText(heading).performScrollTo().assertIsDisplayed()
        compose
            .onNodeWithText(
                if (status == "executing") {
                    "It may still be processing. Check your workspace before trying again. This action won't be repeated automatically."
                } else {
                    "Check your workspace before trying again. This action won't be retried automatically."
                },
            ).performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithText("Auto $status: create_task").assertDoesNotExist()
        compose
            .onNodeWithText("create_task")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHasNoClickAction()
            .performTouchInput { click() }
        compose.onNodeWithText("Refresh action status").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(0, executions)
            assertEquals(1, statusReads)
        }
    }

    @Test
    fun unknownConversationOffersHistoryReviewWithoutRetryingTheRequest() {
        var historyOpens = 0
        var sends = 0
        var retries = 0
        compose.setContent {
            MaterialTheme {
                KoraConversationScreen(
                    state =
                        KoraUiState(
                            workspaceId = 1,
                            loading = false,
                            aiEnabled = true,
                            pendingOutgoing =
                                KoraOutgoingMessage("request", "Keep my request", status = KoraOutgoingStatus.NEEDS_REVIEW),
                        ),
                    actions =
                        KoraActions(
                            newConversation = {},
                            send = { sends++ },
                            quote = {},
                            clearQuote = {},
                            executeAction = {},
                            requestDeleteCurrent = {},
                            retry = { retries++ },
                            refresh = {},
                        ),
                    navigation = KoraConversationNavigation(back = {}, newConversation = {}, openLibrary = { historyOpens++ }),
                )
            }
        }
        compose
            .onNodeWithText("Review chat history")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithText("Retry").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, historyOpens)
            assertEquals(0, sends)
            assertEquals(0, retries)
        }
    }
}
