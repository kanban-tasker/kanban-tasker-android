package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TagCatalogRepository
import com.johnsontech.kanbantasker.core.domain.TagRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.TagCatalogPage
import com.johnsontech.kanbantasker.core.model.TagCatalogQuery
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.model.TaskTagDraft
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TagCatalogViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `feature denial retains tag draft until a confirmed save succeeds`() =
        runTest(dispatcher) {
            val denial = AppError.FeatureDenied("Workspace is read only", "workspace_access", "required")
            val repository = FakeTagRepository(saveResults = ArrayDeque(listOf(Outcome.Failure(denial))))
            val viewModel = TagCatalogViewModel(repository, repository)
            viewModel.open(WORKSPACE_ID)
            advanceUntilIdle()

            viewModel.onAction(TagCatalogAction.BeginCreate)
            viewModel.onAction(TagCatalogAction.ChangeName("Customer"))
            viewModel.onAction(TagCatalogAction.Save)
            advanceUntilIdle()

            assertEquals(
                "Customer",
                viewModel.state.value.editor
                    ?.name,
            )
            assertSame(denial, viewModel.state.value.error)
            assertFalse(viewModel.state.value.mutating)

            viewModel.onAction(TagCatalogAction.ChangeName("Customer success"))
            viewModel.onAction(TagCatalogAction.ChangeColor("#16A34A"))

            assertEquals(
                "Customer success",
                viewModel.state.value.editor
                    ?.name,
            )
            assertEquals(
                "#16A34A",
                viewModel.state.value.editor
                    ?.colorHex,
            )
            assertSame(denial, viewModel.state.value.error)

            repository.saveResults.add(Outcome.Success(tag(4, "Customer success")))
            viewModel.onAction(TagCatalogAction.Save)
            advanceUntilIdle()

            assertEquals(2, repository.saveAttempts)
            assertNull(viewModel.state.value.editor)
            assertEquals(
                listOf("Customer success"),
                viewModel.state.value.tags
                    .map(TaskTag::name),
            )
        }

    @Test
    fun `save trims the name and sends a canonical color`() =
        runTest(dispatcher) {
            val repository = FakeTagRepository()
            val viewModel = TagCatalogViewModel(repository, repository)
            viewModel.open(WORKSPACE_ID)
            advanceUntilIdle()

            viewModel.onAction(TagCatalogAction.BeginCreate)
            viewModel.onAction(TagCatalogAction.ChangeName("  Customer  "))
            viewModel.onAction(TagCatalogAction.ChangeColor(" 16a34a "))
            viewModel.onAction(TagCatalogAction.Save)
            advanceUntilIdle()

            assertEquals(
                TaskTagDraft(name = "Customer", colorHex = "#16A34A"),
                repository.savedDrafts.single(),
            )
            assertNull(viewModel.state.value.editor)
        }

    @Test
    fun `invalid color keeps the tag draft and skips the mutation`() =
        runTest(dispatcher) {
            val repository = FakeTagRepository()
            val viewModel = TagCatalogViewModel(repository, repository)
            viewModel.open(WORKSPACE_ID)
            advanceUntilIdle()

            viewModel.onAction(TagCatalogAction.BeginCreate)
            viewModel.onAction(TagCatalogAction.ChangeName("Customer"))
            viewModel.onAction(TagCatalogAction.ChangeColor("#123"))
            viewModel.onAction(TagCatalogAction.Save)
            advanceUntilIdle()

            assertEquals(
                "#123",
                viewModel.state.value.editor
                    ?.colorHex,
            )
            assertFalse(viewModel.state.value.canSave)
            assertEquals(0, repository.saveAttempts)
            assertEquals(emptyList<TaskTagDraft>(), repository.savedDrafts)
        }

    @Test
    fun `delete failure retains confirmation and can be dismissed explicitly`() =
        runTest(dispatcher) {
            val denial = AppError.FeatureDenied("Workspace is read only", "workspace_access", "required")
            val existing = tag(9, "Blocked")
            val repository =
                FakeTagRepository(
                    initialTags = listOf(existing),
                    deleteResults = ArrayDeque(listOf(Outcome.Failure(denial))),
                )
            val viewModel = TagCatalogViewModel(repository, repository)
            viewModel.open(WORKSPACE_ID)
            advanceUntilIdle()

            viewModel.onAction(TagCatalogAction.RequestDelete(existing))
            viewModel.onAction(TagCatalogAction.ConfirmDelete)
            advanceUntilIdle()

            assertEquals(existing, viewModel.state.value.deleteCandidate)
            assertSame(denial, viewModel.state.value.error)
            assertFalse(viewModel.state.value.mutating)

            viewModel.onAction(TagCatalogAction.ClearError)
            assertNull(viewModel.state.value.error)
            assertEquals(existing, viewModel.state.value.deleteCandidate)
            viewModel.onAction(TagCatalogAction.DismissDelete)
            assertNull(viewModel.state.value.deleteCandidate)
        }

    @Test
    fun `acknowledged save closes draft even when bounded reconciliation fails and is not replayed`() =
        runTest(dispatcher) {
            val repository = FakeTagRepository()
            val viewModel = TagCatalogViewModel(repository, repository)
            viewModel.open(WORKSPACE_ID)
            advanceUntilIdle()
            viewModel.onAction(TagCatalogAction.BeginCreate)
            viewModel.onAction(TagCatalogAction.ChangeName("Customer"))
            repository.tagsHandler = { Outcome.Failure(AppError.Network("Offline")) }
            viewModel.onAction(TagCatalogAction.Save)
            advanceUntilIdle()
            assertNull(viewModel.state.value.editor)
            assertEquals(1, repository.saveAttempts)
            assertFalse(viewModel.state.value.mutating)
            viewModel.onAction(TagCatalogAction.Refresh)
            advanceUntilIdle()
            assertEquals(1, repository.saveAttempts)
        }

    @Test
    fun `catalog searches preserve editor draft but owner loss clears it`() =
        runTest(dispatcher) {
            val repository = FakeTagRepository(initialTags = listOf(tag(9, "Custom")))
            val viewModel = TagCatalogViewModel(repository, repository)
            viewModel.open(WORKSPACE_ID)
            advanceUntilIdle()
            viewModel.onAction(TagCatalogAction.BeginCreate)
            viewModel.onAction(TagCatalogAction.ChangeName("Unsaved"))
            viewModel.onAction(TagCatalogAction.ChangeColor("#123456"))
            viewModel.onAction(TagCatalogAction.Search("Custom"))
            advanceUntilIdle()
            assertEquals(
                "Unsaved",
                viewModel.state.value.editor
                    ?.name,
            )
            assertEquals(
                "#123456",
                viewModel.state.value.editor
                    ?.colorHex,
            )
            repository.collectionOwner.value = null
            advanceUntilIdle()
            assertNull(viewModel.state.value.editor)
            assertEquals(emptyList<TaskTag>(), viewModel.state.value.tags)
            assertEquals(0, repository.saveAttempts)
        }

    @Test
    fun `older tag refresh cannot replace a newer response`() =
        runTest(dispatcher) {
            val repository = FakeTagRepository()
            val viewModel = TagCatalogViewModel(repository, repository)
            viewModel.open(WORKSPACE_ID)
            advanceUntilIdle()
            val older = CompletableDeferred<Outcome<List<TaskTag>>>()
            val newer = CompletableDeferred<Outcome<List<TaskTag>>>()
            var request = 0
            repository.tagsHandler = {
                request += 1
                withContext(NonCancellable) {
                    if (request == 1) older.await() else newer.await()
                }
            }

            viewModel.onAction(TagCatalogAction.Refresh)
            runCurrent()
            viewModel.onAction(TagCatalogAction.Refresh)
            runCurrent()
            newer.complete(Outcome.Success(listOf(tag(2, "Newer"))))
            advanceUntilIdle()
            older.complete(Outcome.Success(listOf(tag(1, "Older"))))
            advanceUntilIdle()

            assertEquals(
                listOf("Newer"),
                viewModel.state.value.tags
                    .map(TaskTag::name),
            )
            assertFalse(viewModel.state.value.loading)
        }

    private class FakeTagRepository(
        initialTags: List<TaskTag> = emptyList(),
        val saveResults: ArrayDeque<Outcome<TaskTag>> = ArrayDeque(),
        private val deleteResults: ArrayDeque<Outcome<Unit>> = ArrayDeque(),
    ) : TagRepository,
        TagCatalogRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(CollectionOwner("development", 1, 1, 1))
        private var tags = initialTags
        var tagsHandler: suspend () -> Outcome<List<TaskTag>> = { Outcome.Success(tags) }
        var saveAttempts = 0
        val savedDrafts = mutableListOf<TaskTagDraft>()

        override suspend fun tags(workspaceId: Int): Outcome<List<TaskTag>> = tagsHandler()

        override suspend fun page(
            workspaceId: Int,
            query: TagCatalogQuery,
            expectedOwner: CollectionOwner,
        ): Outcome<TagCatalogPage> =
            when (val result = tagsHandler()) {
                is Outcome.Success ->
                    Outcome.Success(
                        TagCatalogPage(
                            CollectionPage(
                                result.value.sortedBy {
                                    it.name.lowercase()
                                },
                                null,
                                "1",
                                result.value.size,
                            ),
                            false,
                        ),
                    )
                is Outcome.Failure -> result
            }

        override suspend fun save(
            workspaceId: Int,
            draft: TaskTagDraft,
        ): Outcome<TaskTag> {
            saveAttempts += 1
            savedDrafts += draft
            val result = saveResults.removeFirstOrNull() ?: Outcome.Success(tag(saveAttempts, draft.name))
            if (result is Outcome.Success) tags = tags.filterNot { it.id == result.value.id } + result.value
            return result
        }

        override suspend fun delete(
            workspaceId: Int,
            tagId: Int,
            removeFromTasks: Boolean,
        ): Outcome<Unit> {
            val result = deleteResults.removeFirstOrNull() ?: Outcome.Success(Unit)
            if (result is Outcome.Success) tags = tags.filterNot { it.id == tagId }
            return result
        }
    }

    private companion object {
        const val WORKSPACE_ID = 7

        fun tag(
            id: Int,
            name: String,
        ) = TaskTag(id = id, workspaceId = WORKSPACE_ID, name = name, colorHex = "#2563EB")
    }
}
