package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KoraResponseReport
import com.johnsontech.kanbantasker.feature.account.FeedbackAction
import com.johnsontech.kanbantasker.feature.account.FeedbackScreen
import com.johnsontech.kanbantasker.feature.account.FeedbackUiState
import com.johnsontech.kanbantasker.feature.ai.KoraActions
import com.johnsontech.kanbantasker.feature.ai.KoraConversationNavigation
import com.johnsontech.kanbantasker.feature.ai.KoraConversationScreen
import com.johnsontech.kanbantasker.feature.ai.KoraUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class KoraResponseReportInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun reportIsReviewableAtLargeTextAndRequiresExplicitSubmission() {
        val now = InstantValue(Instant.EPOCH)
        val message = AiConversationMessage(12, 11, "assistant", "Harmless response for reporting acceptance.", now)
        val report = KoraResponseReport(7, 4, 11, 12, message.content)
        val showingReport = mutableStateOf(false)
        val feedback = mutableStateOf(FeedbackUiState(accountId = 7))
        var submissions = 0
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                MaterialTheme {
                    if (showingReport.value) {
                        FeedbackScreen(
                            state = feedback.value,
                            onBack = { showingReport.value = false },
                            onViewPlans = {},
                            onAction = { action ->
                                when (action) {
                                    is FeedbackAction.Open ->
                                        feedback.value =
                                            feedback.value.copy(message = report.feedbackMessage(), responseReportKey = report.key)
                                    is FeedbackAction.ChangeCanContact ->
                                        feedback.value = feedback.value.copy(canContact = action.value)
                                    FeedbackAction.Submit -> {
                                        submissions++
                                        feedback.value = feedback.value.copy(submitted = true)
                                    }
                                    else -> Unit
                                }
                            },
                        )
                    } else {
                        KoraConversationScreen(
                            state =
                                KoraUiState(
                                    workspaceId = 4,
                                    loading = false,
                                    aiEnabled = true,
                                    current =
                                        AiConversationDetail(
                                            11,
                                            4,
                                            title = "Report acceptance",
                                            createdAt = now,
                                            updatedAt = now,
                                            lastMessageAt = now,
                                            messages = listOf(message),
                                        ),
                                ),
                            actions =
                                KoraActions(
                                    newConversation = {},
                                    send = {},
                                    quote = {},
                                    clearQuote = {},
                                    executeAction = {},
                                    requestDeleteCurrent = {},
                                    retry = {},
                                    refresh = {},
                                    reportResponse = { selected ->
                                        assertEquals(message, selected)
                                        feedback.value =
                                            feedback.value.copy(message = report.feedbackMessage(), responseReportKey = report.key)
                                        showingReport.value = true
                                    },
                                ),
                            navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Report response").performClick()
        compose.onNodeWithText(report.feedbackMessage()).assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, submissions) }
        compose
            .onNodeWithText("You may contact me about this feedback")
            .performScrollTo()
            .assertIsOn()
            .performClick()
            .assertIsOff()
        compose.onNodeWithText("Send report").performScrollTo().performClick()
        compose.onNodeWithText("Report sent").assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle { assertEquals(1, submissions) }
        compose.onNodeWithText("Harmless response for reporting acceptance.").assertIsDisplayed()
    }
}
