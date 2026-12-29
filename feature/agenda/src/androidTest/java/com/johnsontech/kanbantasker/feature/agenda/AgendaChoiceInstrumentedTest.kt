package com.johnsontech.kanbantasker.feature.agenda

import android.graphics.Rect
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.BoardChoiceActions
import com.johnsontech.kanbantasker.core.ui.BoardChoiceState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AgendaChoiceInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun boardDestinationHasServerSearchAutomaticContinuationAndSelection() {
        var query = ""
        var more = 0
        var selected = 0
        val diagnostics = BoardChoiceTouchDiagnostics()
        var choices by mutableStateOf(
            BoardChoiceState(
                workspaceId = 7,
                items = listOf(BoardCatalogItem(800, 7, "Remote board", "Preview")),
                totalCount = 300,
                loaded = true,
                hasMore = true,
            ),
        )
        compose.setContent {
            KanbanTaskerTheme(dynamicColor = false) {
                AgendaQuickTaskBoardSheet(
                    state =
                        AgendaQuickTaskState(
                            picker = AgendaQuickTaskPicker.BOARD,
                            workspaceId = 7,
                            workspaceName = "Destination workspace",
                            boardChoices = choices,
                        ),
                    actions =
                        AgendaQuickTaskActions(
                            request = {},
                            selectWorkspace = {},
                            selectBoard = {
                                diagnostics.record("selection callback id=$it")
                                selected = it
                            },
                            retryBoards = {},
                            dismissPicker = {},
                            confirmOpenBoards = {},
                            dismissBoardRequirement = {},
                            boardChoices =
                                BoardChoiceActions(
                                    search = {
                                        diagnostics.record("search callback length=${it.length}")
                                        query = it
                                        choices = choices.copy(query = it, hasMore = false)
                                    },
                                    loadMore = { more++ },
                                ),
                        ),
                    viewPlans = {},
                )
            }
        }
        try {
            compose.onNodeWithText("Remote board").assertIsDisplayed()
            compose.waitUntil { more == 1 }
            val pickerWindow = pickerWindow()
            runCatching {
                diagnostics.observeRow(compose.onNodeWithText("Remote board").fetchSemanticsNode())
                compose.runOnIdle { diagnostics.attach(pickerWindow.decorView) }
            }.onFailure { diagnostics.record("observer unavailable=${it.javaClass.simpleName}") }
            compose.onNodeWithText("Search boards").performTextInput("Remote")
            compose.runOnIdle {
                WindowCompat
                    .getInsetsController(pickerWindow, pickerWindow.decorView)
                    .hide(WindowInsetsCompat.Type.ime())
            }
            compose.onNodeWithText("Search boards").assertIsDisplayed()
            compose
                .onNodeWithText("Remote board")
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()
            compose.runOnIdle {
                assertEquals("Remote", query)
                assertEquals(1, more)
                assertEquals(800, selected)
            }
        } catch (failure: Throwable) {
            runCatching { diagnostics.report() }
                .onFailure { println("BoardChoiceTouch report unavailable=${it.javaClass.simpleName}") }
            reportFixtureNode("Remote board")
            reportFixtureNode("Search boards")
            throw failure
        } finally {
            runCatching { compose.runOnIdle { diagnostics.detach() } }
                .onFailure { println("BoardChoiceTouch detach unavailable=${it.javaClass.simpleName}") }
        }
    }

    @Test fun allWorkspaceScopeExposesSelectedSemantics() {
        compose.setContent {
            KanbanTaskerTheme(dynamicColor = false) {
                AgendaWorkspaceSelectorSheet(
                    title = "Workspace scope",
                    allWorkspacesSupportingText = "View only",
                    state = AgendaWorkspaceSelectorState(listOf(Workspace(1, "Current")), 1, true, false, null),
                    actions = AgendaWorkspaceSelectorActions({}, {}, {}, {}),
                    viewPlans = {},
                )
            }
        }
        compose.onNodeWithText("All workspaces").assertIsSelected()
    }

    private fun reportFixtureNode(text: String) {
        runCatching {
            val node = compose.onNodeWithText(text).fetchSemanticsNode()
            println("BoardChoiceTouch node=$text root=${node.boundsInRoot} window=${node.boundsInWindow} config=${node.config}")
        }.onFailure { println("BoardChoiceTouch node=$text unavailable=${it.javaClass.simpleName}") }
    }

    private fun pickerWindow(): Window {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Newer platforms can expose an unfocused Activity as an Espresso dialog root.
            return compose.runOnIdle {
                WindowInspector.getGlobalWindowViews().mapNotNull(::findDialogWindow).single()
            }
        }

        var window: Window? = null
        onView(isRoot()).inRoot(isDialog()).check { view, error ->
            if (error != null) throw error
            window = findDialogWindow(requireNotNull(view))
        }
        return requireNotNull(window)
    }
}

/** Bounded fixture-only evidence; observes the real dialog touch without changing delivery. */
private class BoardChoiceTouchDiagnostics {
    private val entries = ArrayDeque<String>()
    private var window: Window? = null
    private var delegate: Window.Callback? = null
    private var observer: Window.Callback? = null
    private var decor: View? = null
    private var row: SemanticsNode? = null
    private val layoutListener = android.view.ViewTreeObserver.OnGlobalLayoutListener { recordGeometry() }

    @Synchronized fun record(value: String) {
        if (entries.size == 32) entries.removeFirst()
        entries.addLast("${android.os.SystemClock.uptimeMillis()} $value")
    }

    fun observeRow(node: SemanticsNode) {
        row = node
    }

    fun attach(root: View) {
        val ownedWindow = requireNotNull(findDialogWindow(root))
        val callback = requireNotNull(ownedWindow.callback)
        window = ownedWindow
        delegate = callback
        decor = ownedWindow.decorView
        observer =
            object : Window.Callback by callback {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    val boundary = event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_UP
                    if (boundary) {
                        record("touch action=${event.actionMasked} x=${event.x} y=${event.y}")
                        recordGeometry()
                    }
                    return callback.dispatchTouchEvent(event).also { handled ->
                        if (boundary) record("touch handled=$handled")
                    }
                }
            }
        ownedWindow.callback = observer
        decor?.viewTreeObserver?.addOnGlobalLayoutListener(layoutListener)
        recordGeometry()
    }

    private fun recordGeometry() {
        runCatching { snapshotGeometry() }
            .onFailure { record("layout unavailable=${it.javaClass.simpleName}") }
    }

    private fun snapshotGeometry() {
        val view = decor ?: return
        val visible = Rect()
        view.getWindowVisibleDisplayFrame(visible)
        val insets = ViewCompat.getRootWindowInsets(view)
        val rowBounds = row?.boundsInWindow
        record(
            "layout size=${view.width}x${view.height} visible=$visible focus=${view.hasWindowFocus()} " +
                "board800Window=$rowBounds " +
                "ime=${insets?.isVisible(
                    WindowInsetsCompat.Type.ime(),
                )} imeBottom=${insets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom}",
        )
    }

    @Synchronized fun report() {
        entries.forEach { println("BoardChoiceTouch $it") }
    }

    fun detach() {
        decor?.viewTreeObserver?.removeOnGlobalLayoutListener(layoutListener)
        window?.let { if (it.callback === observer) it.callback = delegate }
        row = null
    }
}

private fun findDialogWindow(view: View): Window? {
    if (view is DialogWindowProvider) return view.window
    val group = view as? ViewGroup ?: return null
    for (index in 0 until group.childCount) {
        findDialogWindow(group.getChildAt(index))?.let { return it }
    }
    return null
}
