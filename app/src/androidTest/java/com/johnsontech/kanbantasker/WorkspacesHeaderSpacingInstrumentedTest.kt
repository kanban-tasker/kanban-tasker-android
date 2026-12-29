package com.johnsontech.kanbantasker

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceExportJob
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceState
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceViewport
import com.johnsontech.kanbantasker.feature.workspaces.WorkspaceActions
import com.johnsontech.kanbantasker.feature.workspaces.WorkspaceCatalogState
import com.johnsontech.kanbantasker.feature.workspaces.WorkspaceEditorActions
import com.johnsontech.kanbantasker.feature.workspaces.WorkspacesScreen
import com.johnsontech.kanbantasker.feature.workspaces.WorkspacesUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant

class WorkspacesHeaderSpacingInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun ownerCanExportAnActiveWorkspaceAndMembersCannot() {
        val owner = Workspace(1, "Studio Planning", description = "Sample workspace for the export preview.", role = "Owner")
        val member = Workspace(2, "Shared workspace", role = "Member")
        val date = InstantValue(Instant.EPOCH)
        val export = WorkspaceExportJob("fixture-export", owner.id, "completed", 14875, createdAt = date, expiresAt = date)
        var downloadRequested = false
        compose.setContent {
            var job by remember { mutableStateOf<WorkspaceExportJob?>(null) }
            KanbanTaskerTheme(dynamicColor = false) {
                WorkspacesScreen(
                    state = WorkspacesUiState(items = listOf(owner, member), selectedId = owner.id, loading = false, exportJob = job),
                    actions =
                        workspaceActions({}, {}).copy(
                            export = { id -> if (id == owner.id) job = export },
                            requestExportDownload = { downloadRequested = true },
                        ),
                    onBack = {},
                )
            }
        }
        assertEquals(1, compose.onAllNodesWithText("Download ZIP").fetchSemanticsNodes().size)
        compose.onNodeWithText("Download ZIP").performClick()
        compose.onNodeWithText("Start here.html", substring = true).assertIsDisplayed()

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (InstrumentationRegistry.getArguments().getString("captureWorkspaceExport") == "true") {
            val directory = requireNotNull(instrumentation.targetContext.getExternalFilesDir(null))
            val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
            File(directory, "workspace-export.png").outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.onNode(hasText("Download ZIP") and hasAnyAncestor(isDialog())).performClick()
        compose.runOnIdle { assertEquals(true, downloadRequested) }
    }

    @Test
    fun refreshedDeepWindowRestoresVisibleRowWithoutChangingSelection() {
        val all = (1..100).map { Workspace(it, "Workspace $it") }
        val state =
            mutableStateOf(
                WorkspacesUiState(
                    items = all,
                    selectedId = 75,
                    loading = false,
                    catalog =
                        WorkspaceCatalogState(
                            items = all,
                            loading = false,
                            totalCount = 100,
                            window =
                                WorkspaceChoiceState(
                                    items = all,
                                    totalCount = 100,
                                    collectionVersion = "fixture-v1",
                                    publication = 1,
                                ),
                        ),
                ),
            )
        var viewport: WorkspaceChoiceViewport? = null
        compose.setContent {
            MaterialTheme {
                WorkspacesScreen(
                    state = state.value,
                    actions = workspaceActions({}, {}).copy(observe = { viewport = it }),
                    onBack = {},
                )
            }
        }
        compose.onNodeWithTag("workspaces-list").performScrollToIndex(76)
        // Compose includes a partially visible predecessor in its top content
        // padding. Restore the reported real viewport, not a guessed row index.
        compose.waitUntil { viewport?.workspaceId in 74..75 }
        val before =
            compose
                .onNodeWithTag("workspace-75")
                .assertIsDisplayed()
                .assertIsSelected()
                .fetchSemanticsNode()
                .boundsInRoot.top
        compose.runOnIdle {
            val capturedViewport = requireNotNull(viewport)
            val items = all.dropWhile { it.id < capturedViewport.workspaceId }.take(20)
            state.value =
                state.value.copy(
                    items = items,
                    catalog =
                        state.value.catalog.copy(
                            items = items,
                            isAnchoredWindow = true,
                            window =
                                state.value.catalog.window.copy(
                                    items = items,
                                    isAnchoredWindow = true,
                                    viewport = capturedViewport.copy(publication = 2),
                                    publication = 2,
                                ),
                        ),
                )
        }
        compose.onNodeWithTag("workspace-75").assertIsDisplayed().assertIsSelected()
        val after =
            compose
                .onNodeWithTag("workspace-75")
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertEquals(before, after, 1f)
    }

    @Test
    fun firstWorkspaceKeepsHeaderGapAndSelection() = verifyHeaderGapAndSelection(1f)

    @Test
    fun largeTextKeepsHeaderGapAndSelection() = verifyHeaderGapAndSelection(1.5f)

    @Test
    fun currentWorkspaceLabelKeepsMembershipRole() {
        show(workspaces = listOf(Workspace(1, "Shared workspace", role = "Member")))

        compose.onNodeWithText("Current · Member").assertIsDisplayed()
        compose.onNodeWithText("Current · Owner").assertDoesNotExist()
    }

    @Test
    fun tappingAnotherCardMovesCurrentSelection() {
        var selectedId: Int? = null
        show(onSelect = { selectedId = it })

        compose.onNodeWithTag("workspace-1").assertIsSelected()
        compose.onNodeWithTag("workspace-2").assertIsNotSelected().performClick()

        compose.onNodeWithTag("workspace-1").assertIsNotSelected()
        compose.onNodeWithTag("workspace-2").assertIsSelected()
        compose.runOnIdle { assertEquals(2, selectedId) }
    }

    @Test
    fun editingAnotherWorkspaceDoesNotSelectItsCard() {
        var editedId: Int? = null
        var selectedId: Int? = null
        show(onSelect = { selectedId = it }, onEdit = { editedId = it.id })

        compose.onAllNodesWithText("Edit")[1].performClick()

        compose.onNodeWithTag("workspace-1").assertIsSelected()
        compose.onNodeWithTag("workspace-2").assertIsNotSelected()
        compose.runOnIdle {
            assertEquals(2, editedId)
            assertEquals(null, selectedId)
        }
    }

    @Test
    fun returningToStartRestoresHeaderGapWithoutChangingRowSpacing() {
        show(workspaces = (1..20).map { Workspace(it, "Workspace $it") })

        compose.onNodeWithTag("workspaces-list").performScrollToIndex(21)
        compose.onNodeWithTag("workspace-20").assertIsDisplayed()
        compose.onNodeWithTag("workspaces-list").performScrollToIndex(0)

        assertHeaderGap()
        val first = compose.onNodeWithTag("workspace-1").fetchSemanticsNode().boundsInRoot
        val second = compose.onNodeWithTag("workspace-2").fetchSemanticsNode().boundsInRoot
        assertEquals(with(compose.density) { 10.dp.toPx() }, second.top - first.bottom, 1f)
    }

    private fun verifyHeaderGapAndSelection(fontScale: Float) {
        var selectedId: Int? = null
        show(fontScale = fontScale, onSelect = { selectedId = it })

        assertHeaderGap()
        compose.onNodeWithText("Current · Owner").assertIsDisplayed()
        compose.onNodeWithText("Owner").assertIsDisplayed()
        compose.onNodeWithText("Selected · Owner").assertDoesNotExist()
        compose.onNodeWithTag("workspace-1").performClick()
        compose.runOnIdle { assertEquals(1, selectedId) }
    }

    private fun assertHeaderGap() {
        val header = compose.onNodeWithTag("workspaces-header").fetchSemanticsNode().boundsInRoot
        val first =
            compose
                .onNodeWithTag("workspaces-search")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        assertEquals(with(compose.density) { 8.dp.toPx() }, first.top - header.bottom, 1f)
    }

    private fun show(
        fontScale: Float = 1f,
        workspaces: List<Workspace> = listOf(Workspace(1, "First workspace"), Workspace(2, "Second workspace")),
        onSelect: (Int) -> Unit = {},
        onEdit: (Workspace) -> Unit = {},
    ) {
        compose.setContent {
            var selectedId by remember { mutableIntStateOf(1) }
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                MaterialTheme {
                    WorkspacesScreen(
                        state = WorkspacesUiState(items = workspaces, selectedId = selectedId, loading = false),
                        actions =
                            workspaceActions(
                                onSelect = {
                                    selectedId = it
                                    onSelect(it)
                                },
                                onEdit = onEdit,
                            ),
                        onBack = {},
                    )
                }
            }
        }
    }

    private fun workspaceActions(
        onSelect: (Int) -> Unit,
        onEdit: (Workspace) -> Unit,
    ) = WorkspaceActions(
        refresh = {},
        select = onSelect,
        editor =
            WorkspaceEditorActions(
                openCreate = {},
                openEdit = onEdit,
                setName = {},
                setDescription = {},
                save = {},
                retry = {},
                dismiss = {},
            ),
        archive = {},
        restore = {},
        export = {},
        requestExportDownload = {},
        cancelExport = {},
        dismissExport = {},
        openExportDownload = {},
        consumeExportDownload = {},
        requestPermanentDeletion = {},
        setDeletionConfirmation = {},
        confirmPermanentDeletion = {},
        dismissPermanentDeletion = {},
        clearError = {},
    )
}
