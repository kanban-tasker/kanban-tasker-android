package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.feature.ai.KoraActions
import com.johnsontech.kanbantasker.feature.ai.KoraConversationNavigation
import com.johnsontech.kanbantasker.feature.ai.KoraConversationScreen
import com.johnsontech.kanbantasker.feature.ai.KoraLibraryActions
import com.johnsontech.kanbantasker.feature.ai.KoraLibraryScreen
import com.johnsontech.kanbantasker.feature.ai.KoraLibraryUiState
import com.johnsontech.kanbantasker.feature.ai.KoraOutgoingMessage
import com.johnsontech.kanbantasker.feature.ai.KoraQuotePurpose
import com.johnsontech.kanbantasker.feature.ai.KoraUiState
import com.johnsontech.kanbantasker.feature.ai.KoraWorkspaceSummary
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class KoraDestinationSeparationInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun libraryShowsSavedChatsWithoutComposer() {
        compose.setContent {
            MaterialTheme {
                KoraLibraryScreen(
                    state =
                        KoraLibraryUiState(
                            workspaceId = 1,
                            conversations = listOf(summary()),
                            loading = false,
                        ),
                    actions = libraryActions(),
                    onBack = {},
                    onViewPlans = {},
                )
            }
        }

        compose.onNodeWithContentDescription("New chat").assertIsDisplayed()
        compose.onNodeWithText("New chat", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Saved conversation").assertIsDisplayed()
        compose.onAllNodesWithText("Ask Kora").assertCountEquals(0)
    }

    @Test
    fun newChatShowsComposerWithoutSavedHistory() {
        compose.setContent {
            MaterialTheme {
                KoraConversationScreen(
                    state =
                        KoraUiState(
                            workspaceId = 1,
                            contextAvailable = true,
                            loading = false,
                            aiEnabled = true,
                        ),
                    actions = conversationActions(),
                    navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                )
            }
        }

        compose.onNodeWithText("Ask Kora").assertIsDisplayed()
        compose.onAllNodesWithText("Saved conversation").assertCountEquals(0)
        compose.onAllNodesWithText("Estimate").assertCountEquals(0)
        compose.onNodeWithText("What should we plan?").assertIsDisplayed()
    }

    @Test
    fun unmeteredDraftCanSendWithoutCreditOrEstimateControls() {
        compose.setContent {
            CompositionLocalProvider(LocalCommerceVisible provides false) {
                MaterialTheme {
                    KoraConversationScreen(
                        state =
                            KoraUiState(
                                workspaceId = 1,
                                contextAvailable = true,
                                loading = false,
                                aiEnabled = true,
                                unmetered = true,
                                draft = "Plan my week",
                            ),
                        actions = conversationActions(),
                        navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                    )
                }
            }
        }

        compose.onNodeWithContentDescription("Send").assertIsEnabled()
        compose.onNodeWithText("Estimate").assertDoesNotExist()
        compose.onNodeWithTag("kora-credit-status").assertDoesNotExist()
        compose.onNodeWithText("Credits unavailable").assertDoesNotExist()
    }

    @Test
    fun nonblankDraftShowsCompactEstimateAction() {
        compose.setContent {
            MaterialTheme {
                KoraConversationScreen(
                    state =
                        KoraUiState(
                            workspaceId = 1,
                            contextAvailable = true,
                            loading = false,
                            aiEnabled = true,
                            creditsRemaining = 100,
                            draft = "Plan my week",
                        ),
                    actions = conversationActions(),
                    navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                )
            }
        }

        compose.onNodeWithText("100 credits available").assertIsDisplayed()
        compose.onNodeWithText("Estimate").assertIsDisplayed()
        val statusHeight =
            compose
                .onNodeWithTag("kora-credit-status")
                .fetchSemanticsNode()
                .boundsInRoot.height
        val minimumHeight = with(compose.density) { 48.dp.toPx() }
        assertTrue("Credit status must retain a 48dp touch target", statusHeight >= minimumHeight - 1f)
    }

    @Test
    fun sendAuthorizationDoesNotShowTranscriptProgressMessages() {
        compose.setContent {
            MaterialTheme {
                KoraConversationScreen(
                    state =
                        KoraUiState(
                            workspaceId = 1,
                            contextAvailable = true,
                            loading = false,
                            aiEnabled = true,
                            draft = "Send quietly",
                            quotePurpose = KoraQuotePurpose.SendAuthorization,
                        ),
                    actions = conversationActions(),
                    navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                )
            }
        }

        compose.onNodeWithText("Estimating Kora credits…").assertDoesNotExist()
        compose.onNodeWithText("Kora is working…").assertDoesNotExist()
        compose.onNodeWithTag("kora-credit-status").assertDoesNotExist()
    }

    @Test
    fun unknownCreditLabelsBecomeKnownWithoutShowingFalseZero() {
        val state =
            mutableStateOf(
                KoraUiState(
                    workspaceId = 1,
                    contextAvailable = true,
                    loading = false,
                    aiEnabled = true,
                    draft = "Read only",
                ),
            )
        compose.setContent {
            MaterialTheme {
                KoraConversationScreen(
                    state = state.value,
                    actions = conversationActions(),
                    navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                )
            }
        }

        val loadingHeader =
            compose.onNode(
                hasText("Loading…") and hasAnyAncestor(hasTestTag("kora-context")),
                useUnmergedTree = true,
            )
        val loadingStatus =
            compose.onNode(
                hasText("Loading…") and hasAnyAncestor(hasTestTag("kora-credit-status")),
                useUnmergedTree = true,
            )
        loadingHeader.assertIsDisplayed()
        loadingStatus.assertIsDisplayed()
        compose.onNodeWithText("0 credits").assertDoesNotExist()
        compose.onNodeWithText("0 credits available").assertDoesNotExist()

        compose.runOnIdle { state.value = state.value.copy(creditsRemaining = 0) }
        compose.onNodeWithText("0 credits").assertIsDisplayed()
        compose.onNodeWithText("0 credits available").assertIsDisplayed()
        loadingHeader.assertDoesNotExist()
        loadingStatus.assertDoesNotExist()

        compose.runOnIdle { state.value = state.value.copy(creditsRemaining = 216) }
        compose.onNodeWithText("216 credits").assertIsDisplayed()
        compose.onNodeWithText("216 credits available").assertIsDisplayed()

        compose.runOnIdle { state.value = state.value.copy(creditsRemaining = null) }
        loadingHeader.assertIsDisplayed()
        loadingStatus.assertIsDisplayed()
        compose.onNodeWithText("216 credits").assertDoesNotExist()
        compose.onNodeWithText("216 credits available").assertDoesNotExist()
    }

    @Test
    fun acceptedOutgoingMessageShowsOnlyWorkingProgress() {
        compose.setContent {
            MaterialTheme {
                KoraConversationScreen(
                    state =
                        KoraUiState(
                            workspaceId = 1,
                            contextAvailable = true,
                            loading = false,
                            aiEnabled = true,
                            sending = true,
                            pendingOutgoing = KoraOutgoingMessage("client-1", "Accepted message"),
                        ),
                    actions = conversationActions(),
                    navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                )
            }
        }

        compose.onNodeWithText("Accepted message").assertIsDisplayed()
        compose.onNodeWithText("Kora is working…").assertIsDisplayed()
        compose.onNodeWithText("Estimating Kora credits…").assertDoesNotExist()
    }

    @Test
    fun contextDistinguishesSelectableNewChatFromLockedConversation() {
        compose.setContent {
            MaterialTheme {
                KoraConversationScreen(
                    state =
                        KoraUiState(
                            workspaceId = 1,
                            workspaceName = "Workspace 1",
                            workspaces = listOf(KoraWorkspaceSummary(1, "Workspace 1", 2, 1)),
                            workspaceSelectionAllowed = true,
                            contextAvailable = true,
                            loading = false,
                            aiEnabled = true,
                        ),
                    actions = conversationActions(),
                    navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                )
            }
        }

        compose.onNodeWithContentDescription("Choose workspace").assertIsDisplayed()
        compose.onNodeWithContentDescription("Conversation context locked").assertDoesNotExist()
    }

    @Test
    fun conversationTranscriptKeepsSpaceBelowContext() {
        val now = InstantValue(Instant.parse("2026-08-04T12:00:00Z"))
        compose.setContent {
            MaterialTheme {
                KoraConversationScreen(
                    state =
                        KoraUiState(
                            workspaceId = 1,
                            current =
                                AiConversationDetail(
                                    id = 11,
                                    workspaceId = 1,
                                    boardId = null,
                                    title = "Saved conversation",
                                    createdAt = now,
                                    updatedAt = now,
                                    lastMessageAt = now,
                                    messages = listOf(AiConversationMessage(21, 11, "user", "Hello", now)),
                                ),
                            contextAvailable = true,
                            loading = false,
                            aiEnabled = true,
                        ),
                    actions = conversationActions(),
                    navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                )
            }
        }

        val contextBottom =
            compose
                .onNodeWithTag("kora-context")
                .fetchSemanticsNode()
                .boundsInRoot.bottom
        val messageTop =
            compose
                .onNodeWithTag("kora-message-21")
                .fetchSemanticsNode()
                .boundsInRoot.top
        val expected = with(compose.density) { 16.dp.toPx() }
        assertTrue("Transcript content should retain 16dp below context", messageTop - contextBottom >= expected - 1f)
        compose.onNodeWithContentDescription("Conversation context locked").assertIsDisplayed()
    }

    @Test
    fun contextScrollsAwayWhileComposerRemainsVisible() {
        val now = InstantValue(Instant.parse("2026-08-04T12:00:00Z"))
        compose.setContent {
            MaterialTheme {
                KoraConversationScreen(
                    state =
                        KoraUiState(
                            workspaceId = 1,
                            workspaceName = "Workspace 1",
                            current =
                                AiConversationDetail(
                                    id = 11,
                                    workspaceId = 1,
                                    boardId = null,
                                    title = "Long conversation",
                                    createdAt = now,
                                    updatedAt = now,
                                    lastMessageAt = now,
                                    messages =
                                        List(20) { index ->
                                            AiConversationMessage((index + 1).toLong(), 11, "assistant", "Message $index", now)
                                        },
                                ),
                            contextAvailable = true,
                            loading = false,
                            aiEnabled = true,
                        ),
                    actions = conversationActions(),
                    navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                )
            }
        }

        compose.waitForIdle()
        compose.onNodeWithTag("kora-context").assertIsNotDisplayed()
        compose.onNodeWithText("Ask Kora").assertIsDisplayed()
    }

    @Test
    fun delayedTranscriptScrollsContextAwayWhileComposerRemainsVisible() {
        val now = InstantValue(Instant.parse("2026-08-04T12:00:00Z"))
        val state = mutableStateOf(KoraUiState(workspaceId = 1, loading = true))
        compose.setContent {
            MaterialTheme {
                KoraConversationScreen(
                    state = state.value,
                    actions = conversationActions(),
                    navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                )
            }
        }

        compose.waitForIdle()
        compose.onNodeWithTag("kora-context").assertIsDisplayed()
        compose.runOnIdle {
            state.value =
                state.value.copy(
                    current =
                        AiConversationDetail(
                            id = 11,
                            workspaceId = 1,
                            boardId = null,
                            title = "Delayed conversation",
                            createdAt = now,
                            updatedAt = now,
                            lastMessageAt = now,
                            messages =
                                List(20) { index ->
                                    AiConversationMessage((index + 1).toLong(), 11, "assistant", "Message $index", now)
                                },
                        ),
                    contextAvailable = true,
                    loading = false,
                    aiEnabled = true,
                )
        }
        compose.waitForIdle()
        compose.onNodeWithTag("kora-context").assertIsNotDisplayed()
        compose.onNodeWithText("Ask Kora").assertIsDisplayed()
    }

    private fun summary(): AiConversationSummary {
        val now = InstantValue(Instant.parse("2026-08-04T12:00:00Z"))
        return AiConversationSummary(11, 1, null, "Saved conversation", now, now, now)
    }

    private fun libraryActions() =
        KoraLibraryActions(
            refresh = {},
            open = {},
            newConversation = {},
            requestDelete = {},
            requestDeleteAll = {},
            dismissDelete = {},
            confirmDelete = {},
            dismissError = {},
        )

    private fun conversationActions() =
        KoraActions(
            newConversation = {},
            send = {},
            quote = {},
            clearQuote = {},
            executeAction = {},
            requestDeleteCurrent = {},
            retry = {},
            refresh = {},
        )
}
