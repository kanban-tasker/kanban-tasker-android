package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.feature.ai.KoraActions
import com.johnsontech.kanbantasker.feature.ai.KoraConversationNavigation
import com.johnsontech.kanbantasker.feature.ai.KoraConversationScreen
import com.johnsontech.kanbantasker.feature.ai.KoraUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant

/** Real-screen fixtures; no account, network request or action execution. */
class KoraUnconfirmedActionsInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun multipleUnconfirmedActionsRemainIdentifiableAndCannotExecute() = verify(1f)

    @Test fun unconfirmedActionNamesRemainReachableAtLargeText() = verify(1.5f)

    private fun verify(fontScale: Float) {
        val now = InstantValue(Instant.EPOCH)
        val names = listOf("Create release preparation tasks", "Move existing review tasks to the completed column")
        val pending =
            listOf("executing", "execution_unknown").mapIndexed { index, status ->
                AiConversationAction(index.toLong() + 1, 10, names[index], "", status = status, createdAt = now)
            }
        var executions = 0
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MaterialTheme {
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
                                        title = "Review actions",
                                        createdAt = now,
                                        updatedAt = now,
                                        lastMessageAt = now,
                                    ),
                                pendingActionCount = pending.size,
                                pendingActions = pending,
                            ),
                        actions =
                            KoraActions(
                                newConversation = {},
                                send = {},
                                quote = {},
                                clearQuote = {},
                                executeAction = { executions++ },
                                requestDeleteCurrent = {},
                                retry = {},
                                refresh = {},
                            ),
                        navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                    )
                }
            }
        }
        names.forEach { name ->
            compose
                .onNodeWithText(name)
                .performScrollTo()
                .assertIsDisplayed()
                .assertHasNoClickAction()
                .performTouchInput { click() }
        }
        compose.onNodeWithText("Action outcome not confirmed").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Couldn't confirm this action").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, executions) }
    }
}
