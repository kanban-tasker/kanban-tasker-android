package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChecklistEditSavedStateTest {
    private val owner = CollectionOwner("development", 7, 2, 3)
    private val authoritative =
        TaskEditorUiState(
            initializing = false,
            workspaceId = 9,
            boardId = 3,
            routeBoardId = 3,
            requestedTaskId = 41,
            taskId = 41,
            task = KanbanTask(41, 3, "Task", category = "Backlog"),
            catalogs = TaskEditorCatalogState(owner = owner),
        )

    @Test
    fun `original title and unsaved rename survive recreation without adopting server rename`() {
        val saved = TaskEditorSavedState(SavedStateHandle())
        saved.persist(authoritative.copy(editingStepId = 8, editingStepTitle = "My draft", editingStepOriginalTitle = "Original"))
        val restored = saved.restore(9, 3, 41, authoritative, owner)
        assertEquals("My draft", restored.editingStepTitle)
        assertEquals("Original", restored.editingStepOriginalTitle)
        val switched = saved.restore(9, 3, 41, authoritative, owner.copy(accountId = 8))
        assertNull(switched.editingStepOriginalTitle)
        assertNull(switched.editingStepId)
    }
}
