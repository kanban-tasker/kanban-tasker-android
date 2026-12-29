package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BoardColumnSavedStateOwnerTest {
    @Test
    fun `same account and environment restores primitives across process generation changes`() {
        val saved = savedDraft()
        val restored = BoardColumnSavedState(saved)
        restored.bindOwner(OWNER.copy(sessionGeneration = 2, accessGeneration = 3))
        assertEquals("Private column draft", restored.restore(1, 10).editor.name)
    }

    @Test
    fun `another account sharing a route cannot restore private editor input`() {
        val restored = BoardColumnSavedState(savedDraft())
        restored.bindOwner(OWNER.copy(accountId = 6))
        assertFalse(restored.restore(1, 10).editor.visible)
    }

    @Test
    fun `another environment sharing account and route IDs cannot restore input`() {
        val restored = BoardColumnSavedState(savedDraft())
        restored.bindOwner(OWNER.copy(environment = "other-isolated-environment"))
        assertFalse(restored.restore(1, 10).editor.visible)
    }

    @Test
    fun `sign out removes stored route primitives`() {
        val restored = BoardColumnSavedState(savedDraft())
        restored.bindOwner(null)
        assertFalse(restored.restore(1, 10).editor.visible)
    }

    @Test
    fun `unattributed legacy draft is not assigned to the next signed in account`() {
        val saved = SavedStateHandle()
        val previous = BoardColumnSavedState(saved)
        persistDraft(previous)
        val restored = BoardColumnSavedState(saved)
        restored.bindOwner(OWNER)
        assertFalse(restored.restore(1, 10).editor.visible)
    }

    private fun savedDraft(): SavedStateHandle {
        val saved = SavedStateHandle()
        val previous = BoardColumnSavedState(saved)
        previous.bindOwner(OWNER)
        persistDraft(previous)
        return saved
    }

    private fun persistDraft(state: BoardColumnSavedState) {
        state.persist(
            workspaceId = 1,
            boardId = 10,
            managerVisible = false,
            editor = BoardColumnEditorState(visible = true, name = "Private column draft"),
            manager = ColumnManagerUiState(),
            taskReorder = TaskReorderUiState(),
        )
    }

    private companion object {
        val OWNER = CollectionOwner("isolated-local", 5, 1, 1)
    }
}
