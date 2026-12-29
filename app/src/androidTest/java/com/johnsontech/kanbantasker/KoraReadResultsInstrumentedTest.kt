package com.johnsontech.kanbantasker

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.feature.ai.KoraActions
import com.johnsontech.kanbantasker.feature.ai.KoraConversationNavigation
import com.johnsontech.kanbantasker.feature.ai.KoraConversationScreen
import com.johnsontech.kanbantasker.feature.ai.KoraUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant

/** Synthetic real-screen acceptance; does not access a signed-in account or call Kora. */
class KoraReadResultsInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightResultsAndReopen() = verify(dark = false, fontScale = 1f)

    @Test fun darkResultsAndReopen() = verify(dark = true, fontScale = 1f)

    @Test fun lightLargeTextResultsAndReopen() = verify(dark = false, fontScale = 1.5f)

    @Test fun darkLargeTextResultsAndReopen() = verify(dark = true, fontScale = 1.5f)

    private fun verify(
        dark: Boolean,
        fontScale: Float,
    ) {
        val reopened = mutableStateOf(false)
        val title = if (fontScale > 1f) "A deliberately long task title that wraps on a phone without hiding its link" else "Check results"
        val result = "Found 1 task.\n\n- [$title]($TARGET) — Release · Open"
        var openedLink: String? = null
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                    KoraConversationScreen(
                        state = state(reopened.value, result),
                        actions = actions { openedLink = it },
                        navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                    )
                }
            }
        }

        assertResult(title)
        compose.runOnIdle { reopened.value = true }
        assertResult(title)
        compose.onAllNodesWithText("I will look.").assertCountEquals(0)
        val link = compose.onNodeWithText("$title — Release · Open")
        val layouts = mutableListOf<TextLayoutResult>()
        link.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse("Task text must wrap rather than clip", layouts.single().hasVisualOverflow)
        link.performTouchInput { click(layouts.single().getBoundingBox(2).center) }
        compose.runOnIdle { assertEquals(TARGET, openedLink) }

        // Keep optional visual evidence separate from the mandatory result/link assertions above.
        if (InstrumentationRegistry.getArguments().getString("captureKoraScreenshots") != "true") return
        val directory =
            requireNotNull(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("kora-result-acceptance")) {
                "External app storage is required for acceptance screenshots"
            }
        check(directory.isDirectory || directory.mkdirs()) { "Could not create acceptance screenshot directory" }
        val file = File(directory, "${if (dark) "dark" else "light"}-$fontScale.png")
        file.outputStream().use { output ->
            compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, output)
        }
    }

    private fun assertResult(title: String) {
        compose.onNodeWithText("Found 1 task.").assertIsDisplayed()
        compose.onAllNodesWithText("$title — Release · Open").assertCountEquals(1)
        compose.onNodeWithText("$title — Release · Open").assertIsDisplayed()
    }

    private fun actions(open: (String) -> Unit) =
        KoraActions(
            newConversation = {},
            send = {},
            quote = {},
            clearQuote = {},
            executeAction = {},
            requestDeleteCurrent = {},
            retry = {},
            refresh = {},
            openLink = { uri, _ -> open(uri) },
        )

    private fun state(
        reopened: Boolean,
        result: String,
    ): KoraUiState {
        val now = InstantValue(Instant.parse("2026-09-07T00:00:00Z"))
        val action =
            AiConversationAction(
                id = 31,
                conversationMessageId = 21,
                name = "search_tasks",
                description = "Search tasks",
                status = "applied",
                resultContent = result,
                success = true,
                isAutoApplied = true,
                createdAt = now,
            )
        val message =
            AiConversationMessage(
                id = 21,
                conversationId = 11,
                role = "assistant",
                content = if (reopened) "I will look." else result,
                createdAt = now,
                chargedCredits = 9,
                actions = listOf(action),
            )
        return KoraUiState(
            workspaceId = 42,
            workspaceName = "Release",
            contextAvailable = true,
            loading = false,
            aiEnabled = true,
            creditsRemaining = 225,
            current =
                AiConversationDetail(
                    11,
                    42,
                    title = "Search acceptance",
                    createdAt = now,
                    updatedAt = now,
                    lastMessageAt = now,
                    messages = listOf(message),
                ),
        )
    }

    private companion object {
        const val TARGET = "/boards?workspaceId=42&taskId=61&boardId=7"
    }
}
