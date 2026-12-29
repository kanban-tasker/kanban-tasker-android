package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.model.Board

/** Persists only the route-owned board draft; transient operation state is rebuilt. */
internal class BoardEditorSavedState(
    private val state: SavedStateHandle,
) {
    fun bindOwner(owner: String) {
        if (state.get<String>(OWNER_KEY) != owner) clear()
        state[OWNER_KEY] = owner
    }

    fun retainForWorkspace(workspaceId: Int): Boolean {
        val ownsWorkspace =
            state.get<Boolean>(ACTIVE_KEY) == true &&
                state.get<Int>(WORKSPACE_ID_KEY) == workspaceId
        if (!ownsWorkspace) clear()
        return ownsWorkspace
    }

    fun restore(
        workspaceId: Int,
        boards: List<Board>,
        clearMissingEdit: Boolean = false,
    ): BoardEditorState? {
        if (!retainForWorkspace(workspaceId)) return null
        val boardId = state.get<Int>(BOARD_ID_KEY) ?: 0
        val original =
            if (boardId == 0) {
                null
            } else {
                boards.firstOrNull { it.id == boardId }
                    ?: if (clearMissingEdit) {
                        clear()
                        return null
                    } else {
                        Board(
                            id = boardId,
                            workspaceId = workspaceId,
                            name = state.get<String>(ORIGINAL_NAME_KEY).orEmpty(),
                            notes = state[ORIGINAL_NOTES_KEY],
                            description = state[ORIGINAL_DESCRIPTION_KEY],
                        )
                    }
            }
        return BoardEditorState(
            visible = true,
            original = original,
            name = state.get<String>(NAME_KEY).orEmpty(),
            description = state.get<String>(DESCRIPTION_KEY).orEmpty(),
            uncertainCreate = state.get<Boolean>(UNCERTAIN_CREATE_KEY) == true,
        )
    }

    fun persist(
        workspaceId: Int,
        editor: BoardEditorState,
    ) {
        if (!editor.visible) {
            clear()
            return
        }
        state[ACTIVE_KEY] = true
        state[WORKSPACE_ID_KEY] = workspaceId
        state[BOARD_ID_KEY] = editor.original?.id ?: 0
        state[ORIGINAL_NAME_KEY] = editor.original?.name
        state[ORIGINAL_NOTES_KEY] = editor.original?.notes
        state[ORIGINAL_DESCRIPTION_KEY] = editor.original?.description
        state[NAME_KEY] = editor.name
        state[DESCRIPTION_KEY] = editor.description
        state[UNCERTAIN_CREATE_KEY] = editor.uncertainCreate
    }

    fun clear() = KEYS.forEach { state.remove<Any?>(it) }
}

private const val ACTIVE_KEY = "board_editor_active"
private const val OWNER_KEY = "board_editor_owner"
private const val WORKSPACE_ID_KEY = "board_editor_workspace_id"
private const val BOARD_ID_KEY = "board_editor_id"
private const val ORIGINAL_NAME_KEY = "board_editor_original_name"
private const val ORIGINAL_NOTES_KEY = "board_editor_original_notes"
private const val ORIGINAL_DESCRIPTION_KEY = "board_editor_original_description"
private const val NAME_KEY = "board_editor_name"
private const val DESCRIPTION_KEY = "board_editor_description"
private const val UNCERTAIN_CREATE_KEY = "board_editor_uncertain_create"
private val KEYS =
    listOf(
        ACTIVE_KEY,
        WORKSPACE_ID_KEY,
        BOARD_ID_KEY,
        ORIGINAL_NAME_KEY,
        ORIGINAL_NOTES_KEY,
        ORIGINAL_DESCRIPTION_KEY,
        NAME_KEY,
        DESCRIPTION_KEY,
        UNCERTAIN_CREATE_KEY,
    )
