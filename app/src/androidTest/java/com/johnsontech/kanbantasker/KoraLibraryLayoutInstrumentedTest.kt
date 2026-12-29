package com.johnsontech.kanbantasker

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.feature.ai.KoraLibraryActions
import com.johnsontech.kanbantasker.feature.ai.KoraLibraryScreen
import com.johnsontech.kanbantasker.feature.ai.KoraLibraryUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant

class KoraLibraryLayoutInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun emptyStateIsCenteredWithOneBottomEndAction() {
        var created = 0
        show(actions = actions(newChat = { created++ }))

        val root = compose.onNodeWithTag("kora-library-test").fetchSemanticsNode().boundsInRoot
        val empty =
            compose
                .onNodeWithText("No chats yet")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        val action =
            compose
                .onNodeWithTag("kora-new-chat")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        assertEquals(root.center.x, empty.center.x, 2f)
        assertTrue(empty.center.y > root.height * 0.3f && empty.center.y < root.height * 0.7f)
        assertTrue(action.center.x > root.center.x && action.top > empty.bottom)
        assertTrue("The floating action must not span the screen", action.width < root.width * 0.8f)
        compose.onNodeWithText("New chat", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("New chat").performClick()
        compose.runOnIdle { assertEquals(1, created) }
        capture("empty-dark")
    }

    @Test
    fun actionStaysInPlaceWhenHistoryArrives() {
        val state = mutableStateOf(KoraLibraryUiState(loading = false))
        show(state = { state.value })
        val before = compose.onNodeWithTag("kora-new-chat").fetchSemanticsNode().boundsInRoot

        compose.runOnIdle { state.value = state.value.copy(conversations = listOf(summary(1))) }

        compose.onNodeWithText("No chats yet").assertDoesNotExist()
        compose.onNodeWithText("Chat 1").assertIsDisplayed()
        assertEquals(before, compose.onNodeWithTag("kora-new-chat").fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun lastChatClearsFloatingAction() = verifyLastChatClearance(1f)

    @Test
    fun enlargedTextLastChatClearsFloatingAction() = verifyLastChatClearance(1.5f)

    @Test
    fun loadingAndDeletionDoNotExposeNewChat() {
        val state = mutableStateOf(KoraLibraryUiState())
        show(state = { state.value })
        compose.onNodeWithText("Loading Kora chats").assertIsDisplayed()
        compose.onNodeWithTag("kora-new-chat").assertDoesNotExist()

        compose.runOnIdle { state.value = KoraLibraryUiState(loading = false, deleting = true) }
        compose.onNodeWithTag("kora-new-chat").assertDoesNotExist()

        compose.runOnIdle { state.value = state.value.copy(deleting = false) }
        compose.onNodeWithTag("kora-new-chat").assertIsDisplayed()
    }

    @Test
    fun loadFailureKeepsRecoveryInsteadOfClaimingNoChats() {
        var dismissed = 0
        show(
            state = { KoraLibraryUiState(loading = false, error = AppError.Network("Unable to load chats")) },
            actions = actions(dismissError = { dismissed++ }),
        )
        compose.onNodeWithText("Unable to load chats").assertIsDisplayed()
        compose.onNodeWithText("No chats yet").assertDoesNotExist()
        compose.onNodeWithText("Dismiss").performClick()
        compose.runOnIdle { assertEquals(1, dismissed) }
    }

    @Test
    fun openAndDeleteRemainIndependent() {
        var opened: Long? = null
        var deleted: Long? = null
        show(
            state = { KoraLibraryUiState(loading = false, conversations = listOf(summary(1))) },
            actions = actions(open = { opened = it }, delete = { deleted = it.id }),
        )
        compose.onNodeWithContentDescription("Delete Chat 1").performClick()
        compose.runOnIdle {
            assertEquals(1L, deleted)
            assertEquals(null, opened)
        }
        compose.onNodeWithText("Chat 1").performClick()
        compose.runOnIdle { assertEquals(1L, opened) }
    }

    private fun verifyLastChatClearance(fontScale: Float) {
        show(
            state = { KoraLibraryUiState(loading = false, conversations = (1..20).map(::summary)) },
            fontScale = fontScale,
        )
        compose.onNodeWithTag("kora-chat-list").performScrollToIndex(20).performTouchInput { swipeUp() }
        val last =
            compose
                .onNodeWithTag("kora-chat-20")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        val action =
            compose
                .onNodeWithTag("kora-new-chat")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        assertTrue("Last chat must scroll completely above New chat", last.bottom < action.top)
        capture("history-$fontScale")
    }

    private fun show(
        state: () -> KoraLibraryUiState = { KoraLibraryUiState(loading = false) },
        actions: KoraLibraryActions = actions(),
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                KanbanTaskerTheme(darkTheme = true, dynamicColor = false) {
                    KoraLibraryScreen(state(), actions, {}, {}, Modifier.testTag("kora-library-test"))
                }
            }
        }
    }

    private fun capture(name: String) {
        // Diagnostic images are for local visual inspection, not layout assertions.
        // WindowCapture can time out on headless AVDs after all geometry checks pass.
        if (InstrumentationRegistry.getArguments().getString("captureKoraScreenshots") != "true") return
        val directory =
            requireNotNull(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("kora-library-layout"))
        check(directory.isDirectory || directory.mkdirs())
        File(directory, "$name.png").outputStream().use {
            compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun summary(id: Int): AiConversationSummary {
        val now = InstantValue(Instant.parse("2026-09-18T12:00:00Z"))
        return AiConversationSummary(id.toLong(), 1, null, "Chat $id", now, now, now)
    }

    private fun actions(
        newChat: () -> Unit = {},
        open: (Long) -> Unit = {},
        delete: (AiConversationSummary) -> Unit = {},
        dismissError: () -> Unit = {},
    ) = KoraLibraryActions({}, open, newChat, delete, {}, {}, {}, dismissError)
}
