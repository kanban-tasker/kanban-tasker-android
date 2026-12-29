package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.InstantValue
import java.time.Instant

/**
 * Persists only user-entered editor state. Authoritative tasks, provider data, tokens, attachments,
 * signed URLs, and in-flight operation state are deliberately reloaded instead of being saved.
 */
internal class TaskEditorSavedState(
    private val savedState: SavedStateHandle,
) {
    fun restore(
        workspaceId: Int,
        boardId: Int,
        requestedTaskId: Int?,
        authoritative: TaskEditorUiState,
        owner: CollectionOwner,
    ): TaskEditorUiState {
        if (!ownsRoute(workspaceId, boardId, requestedTaskId)) return authoritative
        if (savedState.get<Int>(RECEIPT_ACCOUNT_KEY) != owner.accountId ||
            savedState.get<String>(RECEIPT_ENVIRONMENT_KEY) != owner.environment
        ) {
            return authoritative
        }
        if (requestedTaskId != null && authoritative.taskId == null) return authoritative
        return restoreTransientDrafts(restoreSchedule(restoreUncertainty(restoreDetails(authoritative))))
    }

    private fun restoreDetails(authoritative: TaskEditorUiState): TaskEditorUiState =
        authoritative.copy(
            boardId = savedState[SELECTED_BOARD_ID_KEY] ?: authoritative.boardId,
            title = savedState[TITLE_KEY] ?: authoritative.title,
            description = savedState[DESCRIPTION_KEY] ?: authoritative.description,
            category = savedState[CATEGORY_KEY] ?: authoritative.category,
            priority = savedState.enumValue(PRIORITY_KEY, authoritative.priority),
            selectedTagNames = savedState.get<ArrayList<String>>(TAGS_KEY)?.toList() ?: authoritative.selectedTagNames,
            tagQuery = savedState[TAG_QUERY_KEY] ?: "",
            tagSelectorOpen = savedState[TAG_SELECTOR_OPEN_KEY] ?: false,
        )

    private fun restoreUncertainty(authoritative: TaskEditorUiState): TaskEditorUiState =
        authoritative.copy(
            saveUncertain = savedState[SAVE_UNCERTAIN_KEY] ?: false,
            childWriteUncertain = savedState[CHILD_WRITE_UNCERTAIN_KEY] ?: false,
        )

    private fun restoreSchedule(authoritative: TaskEditorUiState): TaskEditorUiState =
        authoritative.copy(
            startAt = savedState.restoredInstant(START_AT_DEFINED_KEY, START_AT_KEY, authoritative.startAt),
            dueAt = savedState.restoredInstant(DUE_AT_DEFINED_KEY, DUE_AT_KEY, authoritative.dueAt),
            dueIsAllDay = savedState[DUE_IS_ALL_DAY_KEY] ?: authoritative.dueIsAllDay,
            endAt = savedState.restoredInstant(END_AT_DEFINED_KEY, END_AT_KEY, authoritative.endAt),
            reminder =
                TaskReminderSelection(
                    option = savedState.enumValue(REMINDER_OPTION_KEY, authoritative.reminder.option),
                    customMinutes = savedState[REMINDER_CUSTOM_MINUTES_KEY] ?: authoritative.reminder.customMinutes,
                ),
            recurrenceKind = savedState.enumValue(RECURRENCE_KIND_KEY, authoritative.recurrenceKind),
            recurrenceBehavior = savedState[RECURRENCE_BEHAVIOR_KEY] ?: authoritative.recurrenceBehavior,
            recurrenceInterval = savedState[RECURRENCE_INTERVAL_KEY] ?: authoritative.recurrenceInterval,
            recurrenceTargetColumn =
                if (savedState.get<Boolean>(RECURRENCE_TARGET_DEFINED_KEY) == true) {
                    savedState.get<String>(RECURRENCE_TARGET_COLUMN_KEY)
                } else {
                    authoritative.recurrenceTargetColumn
                },
            archived = savedState[ARCHIVED_KEY] ?: authoritative.archived,
            exitConfirmationVisible = savedState[EXIT_CONFIRMATION_KEY] ?: false,
            allDayWorkBlockConfirmationVisible = savedState[ALL_DAY_CONFIRMATION_KEY] ?: false,
        )

    private fun restoreTransientDrafts(authoritative: TaskEditorUiState): TaskEditorUiState =
        authoritative.copy(
            newStepTitle = savedState[NEW_STEP_TITLE_KEY] ?: "",
            editingStepId = savedState[EDITING_STEP_ID_KEY],
            editingStepTitle = savedState[EDITING_STEP_TITLE_KEY] ?: "",
            editingStepOriginalTitle = savedState[EDITING_STEP_ORIGINAL_TITLE_KEY],
            checklistOrder = restoreChecklistOrder(authoritative),
            newComment = savedState[NEW_COMMENT_KEY] ?: "",
            editingActivityId = savedState[EDITING_ACTIVITY_ID_KEY],
            editingActivityBody = savedState[EDITING_ACTIVITY_BODY_KEY] ?: "",
        )

    fun persist(state: TaskEditorUiState) {
        if (state.initializing || state.initializationFailure != null) return
        val workspaceId = state.workspaceId ?: return
        val routeBoardId = state.routeBoardId ?: return
        savedState[ACTIVE_KEY] = true
        savedState[WORKSPACE_ID_KEY] = workspaceId
        savedState[BOARD_ID_KEY] = routeBoardId
        savedState[SELECTED_BOARD_ID_KEY] = state.boardId
        savedState[HAS_REQUESTED_TASK_ID_KEY] = state.requestedTaskId != null
        savedState[REQUESTED_TASK_ID_KEY] = state.requestedTaskId
        savedState[TITLE_KEY] = state.title
        savedState[DESCRIPTION_KEY] = state.description
        savedState[CATEGORY_KEY] = state.category
        savedState[SAVE_UNCERTAIN_KEY] = state.saveUncertain
        savedState[CHILD_WRITE_UNCERTAIN_KEY] = state.childWriteUncertain
        state.catalogs.owner?.let { owner ->
            savedState[RECEIPT_ACCOUNT_KEY] = owner.accountId
            savedState[RECEIPT_ENVIRONMENT_KEY] = owner.environment
            savedState[RECEIPT_TASK_KEY] = state.taskId
        }
        savedState[PRIORITY_KEY] = state.priority.name
        savedState[TAGS_KEY] = ArrayList(state.selectedTagNames)
        savedState[TAG_QUERY_KEY] = state.tagQuery
        savedState[TAG_SELECTOR_OPEN_KEY] = state.tagSelectorOpen
        savedState.setNullableInstant(START_AT_DEFINED_KEY, START_AT_KEY, state.startAt)
        savedState.setNullableInstant(DUE_AT_DEFINED_KEY, DUE_AT_KEY, state.dueAt)
        savedState[DUE_IS_ALL_DAY_KEY] = state.dueIsAllDay
        savedState.setNullableInstant(END_AT_DEFINED_KEY, END_AT_KEY, state.endAt)
        savedState[REMINDER_OPTION_KEY] = state.reminder.option.name
        savedState[REMINDER_CUSTOM_MINUTES_KEY] = state.reminder.customMinutes
        savedState[RECURRENCE_KIND_KEY] = state.recurrenceKind.name
        savedState[RECURRENCE_BEHAVIOR_KEY] = state.recurrenceBehavior
        savedState[RECURRENCE_INTERVAL_KEY] = state.recurrenceInterval
        savedState[RECURRENCE_TARGET_DEFINED_KEY] = true
        if (state.recurrenceTargetColumn == null) {
            savedState.remove<String>(RECURRENCE_TARGET_COLUMN_KEY)
        } else {
            savedState[RECURRENCE_TARGET_COLUMN_KEY] = state.recurrenceTargetColumn
        }
        savedState[ARCHIVED_KEY] = state.archived
        savedState[EXIT_CONFIRMATION_KEY] = state.exitConfirmationVisible
        savedState[ALL_DAY_CONFIRMATION_KEY] = state.allDayWorkBlockConfirmationVisible
        savedState[NEW_STEP_TITLE_KEY] = state.newStepTitle
        savedState[EDITING_STEP_ID_KEY] = state.editingStepId
        savedState[EDITING_STEP_TITLE_KEY] = state.editingStepTitle
        savedState[EDITING_STEP_ORIGINAL_TITLE_KEY] = state.editingStepOriginalTitle
        savedState[CHECKLIST_ORDER_VISIBLE_KEY] = state.checklistOrder.visible
        savedState[CHECKLIST_ORDER_AUTHORITATIVE_KEY] = ArrayList(state.checklistOrder.authoritativeIds)
        savedState[CHECKLIST_ORDER_DRAFT_KEY] = ArrayList(state.checklistOrder.draftIds)
        savedState[NEW_COMMENT_KEY] = state.newComment
        savedState[EDITING_ACTIVITY_ID_KEY] = state.editingActivityId
        savedState[EDITING_ACTIVITY_BODY_KEY] = state.editingActivityBody
    }

    fun clear() {
        KEYS.forEach { key -> savedState.remove<Any?>(key) }
    }

    fun acknowledgedTaskId(
        request: TaskEditorOpenRequest,
        owner: com.johnsontech.kanbantasker.core.model.CollectionOwner,
    ): Int? {
        if (!ownsRoute(request.workspaceId, request.boardId, request.taskId)) return request.taskId
        if (savedState.get<Int>(RECEIPT_ACCOUNT_KEY) != owner.accountId ||
            savedState.get<String>(RECEIPT_ENVIRONMENT_KEY) != owner.environment
        ) {
            return request.taskId
        }
        return savedState.get<Int>(RECEIPT_TASK_KEY)?.takeIf { it > 0 } ?: request.taskId
    }

    private fun ownsRoute(
        workspaceId: Int,
        boardId: Int,
        requestedTaskId: Int?,
    ): Boolean =
        savedState.get<Boolean>(ACTIVE_KEY) == true &&
            savedState.get<Int>(WORKSPACE_ID_KEY) == workspaceId &&
            savedState.get<Int>(BOARD_ID_KEY) == boardId &&
            savedState.get<Boolean>(HAS_REQUESTED_TASK_ID_KEY) == (requestedTaskId != null) &&
            savedState.get<Int>(REQUESTED_TASK_ID_KEY) == requestedTaskId

    private fun restoreChecklistOrder(authoritative: TaskEditorUiState): ChecklistOrderUiState {
        val authoritativeIds = authoritative.checklistOrder.authoritativeIds
        val savedDraftIds =
            savedState.get<ArrayList<Int>>(CHECKLIST_ORDER_DRAFT_KEY)?.toList()
                ?: authoritativeIds
        val currentIds = authoritativeIds.toSet()
        val normalizedDraft =
            savedDraftIds.filter(currentIds::contains) + authoritativeIds.filterNot(savedDraftIds::contains)
        return ChecklistOrderUiState(
            visible = savedState[CHECKLIST_ORDER_VISIBLE_KEY] ?: false,
            authoritativeIds = authoritativeIds,
            draftIds = normalizedDraft,
        )
    }
}

private fun SavedStateHandle.instant(key: String): InstantValue? =
    get<String>(key)?.let { value -> runCatching { InstantValue(Instant.parse(value)) }.getOrNull() }

private fun SavedStateHandle.restoredInstant(
    definedKey: String,
    valueKey: String,
    fallback: InstantValue?,
): InstantValue? = if (get<Boolean>(definedKey) == true) instant(valueKey) else fallback

private fun SavedStateHandle.setNullableInstant(
    definedKey: String,
    valueKey: String,
    value: InstantValue?,
) {
    set(definedKey, true)
    if (value == null) {
        remove<String>(valueKey)
    } else {
        set(valueKey, value.value.toString())
    }
}

private inline fun <reified T : Enum<T>> SavedStateHandle.enumValue(
    key: String,
    fallback: T,
): T =
    get<String>(key)
        ?.let { stored -> enumValues<T>().firstOrNull { it.name == stored } }
        ?: fallback

private const val ACTIVE_KEY = "task_editor_active"
private const val WORKSPACE_ID_KEY = "task_editor_workspace_id"
private const val BOARD_ID_KEY = "task_editor_board_id"
private const val SELECTED_BOARD_ID_KEY = "task_editor_selected_board_id"
private const val HAS_REQUESTED_TASK_ID_KEY = "task_editor_has_requested_task_id"
private const val REQUESTED_TASK_ID_KEY = "task_editor_requested_task_id"
private const val TITLE_KEY = "task_editor_title"
private const val DESCRIPTION_KEY = "task_editor_description"
private const val CATEGORY_KEY = "task_editor_category"
private const val SAVE_UNCERTAIN_KEY = "task_editor_save_uncertain"
private const val CHILD_WRITE_UNCERTAIN_KEY = "task_editor_child_write_uncertain"
private const val RECEIPT_TASK_KEY = "task_editor_receipt_task_id"
private const val RECEIPT_ACCOUNT_KEY = "task_editor_receipt_account_id"
private const val RECEIPT_ENVIRONMENT_KEY = "task_editor_receipt_environment"
private const val PRIORITY_KEY = "task_editor_priority"
private const val TAGS_KEY = "task_editor_tags"
private const val TAG_QUERY_KEY = "task_editor_tag_query"
private const val TAG_SELECTOR_OPEN_KEY = "task_editor_tag_selector_open"
private const val START_AT_KEY = "task_editor_start_at"
private const val START_AT_DEFINED_KEY = "task_editor_start_at_defined"
private const val DUE_AT_KEY = "task_editor_due_at"
private const val DUE_AT_DEFINED_KEY = "task_editor_due_at_defined"
private const val DUE_IS_ALL_DAY_KEY = "task_editor_due_is_all_day"
private const val END_AT_KEY = "task_editor_end_at"
private const val END_AT_DEFINED_KEY = "task_editor_end_at_defined"
private const val REMINDER_OPTION_KEY = "task_editor_reminder_option"
private const val REMINDER_CUSTOM_MINUTES_KEY = "task_editor_reminder_custom_minutes"
private const val RECURRENCE_KIND_KEY = "task_editor_recurrence_kind"
private const val RECURRENCE_BEHAVIOR_KEY = "task_editor_recurrence_behavior"
private const val RECURRENCE_INTERVAL_KEY = "task_editor_recurrence_interval"
private const val RECURRENCE_TARGET_COLUMN_KEY = "task_editor_recurrence_target_column"
private const val RECURRENCE_TARGET_DEFINED_KEY = "task_editor_recurrence_target_defined"
private const val ARCHIVED_KEY = "task_editor_archived"
private const val EXIT_CONFIRMATION_KEY = "task_editor_exit_confirmation"
private const val ALL_DAY_CONFIRMATION_KEY = "task_editor_all_day_confirmation"
private const val NEW_STEP_TITLE_KEY = "task_editor_new_step_title"
private const val EDITING_STEP_ID_KEY = "task_editor_editing_step_id"
private const val EDITING_STEP_TITLE_KEY = "task_editor_editing_step_title"
private const val EDITING_STEP_ORIGINAL_TITLE_KEY = "task_editor_editing_step_original_title"
private const val CHECKLIST_ORDER_VISIBLE_KEY = "task_editor_checklist_order_visible"
private const val CHECKLIST_ORDER_AUTHORITATIVE_KEY = "task_editor_checklist_order_authoritative"
private const val CHECKLIST_ORDER_DRAFT_KEY = "task_editor_checklist_order_draft"
private const val NEW_COMMENT_KEY = "task_editor_new_comment"
private const val EDITING_ACTIVITY_ID_KEY = "task_editor_editing_activity_id"
private const val EDITING_ACTIVITY_BODY_KEY = "task_editor_editing_activity_body"

private val KEYS =
    listOf(
        ACTIVE_KEY,
        WORKSPACE_ID_KEY,
        BOARD_ID_KEY,
        SELECTED_BOARD_ID_KEY,
        HAS_REQUESTED_TASK_ID_KEY,
        REQUESTED_TASK_ID_KEY,
        TITLE_KEY,
        DESCRIPTION_KEY,
        CATEGORY_KEY,
        SAVE_UNCERTAIN_KEY,
        CHILD_WRITE_UNCERTAIN_KEY,
        RECEIPT_TASK_KEY,
        RECEIPT_ACCOUNT_KEY,
        RECEIPT_ENVIRONMENT_KEY,
        PRIORITY_KEY,
        TAGS_KEY,
        TAG_QUERY_KEY,
        TAG_SELECTOR_OPEN_KEY,
        START_AT_KEY,
        START_AT_DEFINED_KEY,
        DUE_AT_KEY,
        DUE_AT_DEFINED_KEY,
        DUE_IS_ALL_DAY_KEY,
        END_AT_KEY,
        END_AT_DEFINED_KEY,
        REMINDER_OPTION_KEY,
        REMINDER_CUSTOM_MINUTES_KEY,
        RECURRENCE_KIND_KEY,
        RECURRENCE_BEHAVIOR_KEY,
        RECURRENCE_INTERVAL_KEY,
        RECURRENCE_TARGET_COLUMN_KEY,
        RECURRENCE_TARGET_DEFINED_KEY,
        ARCHIVED_KEY,
        EXIT_CONFIRMATION_KEY,
        ALL_DAY_CONFIRMATION_KEY,
        NEW_STEP_TITLE_KEY,
        EDITING_STEP_ID_KEY,
        EDITING_STEP_TITLE_KEY,
        EDITING_STEP_ORIGINAL_TITLE_KEY,
        CHECKLIST_ORDER_VISIBLE_KEY,
        CHECKLIST_ORDER_AUTHORITATIVE_KEY,
        CHECKLIST_ORDER_DRAFT_KEY,
        NEW_COMMENT_KEY,
        EDITING_ACTIVITY_ID_KEY,
        EDITING_ACTIVITY_BODY_KEY,
    )
