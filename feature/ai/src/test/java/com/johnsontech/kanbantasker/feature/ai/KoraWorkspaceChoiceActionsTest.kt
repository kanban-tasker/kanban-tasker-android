package com.johnsontech.kanbantasker.feature.ai

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogQuery
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceViewport
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class KoraWorkspaceChoiceActionsTest {
    @Test fun `workspace actions preserve current context and draft across Next Previous and Start`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
                val repository = FakeAiRepository()
                val catalog = mockk<WorkspaceCatalogRepository>()
                every { catalog.collectionOwner } returns repository.collectionOwner
                coEvery { catalog.page(any(), any()) } coAnswers {
                    workspaceNavigationPage(firstArg())
                }
                val model = newViewModel(repository, catalog)
                runCurrent()
                model.configureWorkspaceSelection(true)
                model.updateDraft("Keep draft")
                model.openWorkspaceSelector()
                runCurrent()
                val actions = model.workspaceChoiceActions()
                actions.loadMore()
                runCurrent()
                assertEquals(
                    100,
                    model.state.value.workspaceChoices!!
                        .items.size,
                )
                val window = model.state.value.workspaceChoices!!
                actions.observe(WorkspaceChoiceViewport(1010, 7, window.readerGeneration, window.publication))
                actions.retry()
                runCurrent()
                assertTrue(
                    model.state.value.workspaceChoices!!
                        .hasEarlier,
                )
                actions.loadEarlier()
                runCurrent()
                assertEquals(
                    1000,
                    model.state.value.workspaceChoices!!
                        .items
                        .first()
                        .id,
                )
                actions.startOfList()
                runCurrent()
                assertEquals(
                    50,
                    model.state.value.workspaceChoices!!
                        .items.size,
                )
                assertEquals(1, model.state.value.workspaceId)
                assertEquals("Keep draft", model.state.value.draft)
                coVerify(exactly = 2) {
                    catalog.page(
                        match { it.query == "" && it.cursor == null && it.anchorWorkspaceId == null && it.beforeWorkspaceId == 1010 },
                        any(),
                    )
                }
            } finally {
                Dispatchers.resetMain()
            }
        }

    private fun newViewModel(
        repository: FakeAiRepository,
        catalog: WorkspaceCatalogRepository,
    ) = KoraConversationViewModel(
        repository,
        FakeBillingRepository(),
        FakeWorkspaceRepository(1),
        FakeAiWorkspaceContextRepository(),
        SavedStateHandle(),
        FakeKoraTaskRepository(),
        catalog,
    )

    private fun workspaceNavigationPage(query: WorkspaceCatalogQuery): Outcome<WorkspaceCatalogPage> {
        val anchor = query.anchorWorkspaceId
        val before = query.beforeWorkspaceId
        val start = (anchor ?: 1000) + if (query.cursor == null) 0 else 50
        val rows = if (before != null) (1000 until before).toList().takeLast(50) else (start until (start + 50).coerceAtMost(1100)).toList()
        val next = if (before == null && start + 50 < 1100) "next" else null
        return Outcome.Success(
            WorkspaceCatalogPage(
                CollectionPage(rows.map { Workspace(it, "Choice $it") }, next, "v1", 100),
                100,
                0,
                anchor != null || before != null,
            ),
        )
    }
}
