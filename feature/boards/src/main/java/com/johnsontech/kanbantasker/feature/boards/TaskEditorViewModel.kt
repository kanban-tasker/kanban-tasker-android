package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.domain.TaskEditorRepository
import com.johnsontech.kanbantasker.core.model.AttachmentTransfer
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.DownloadedAttachment
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.QualifiedTaskIdentity
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskDraft
import com.johnsontech.kanbantasker.core.model.TaskEditorContent
import com.johnsontech.kanbantasker.core.model.TaskEditorContext
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.model.TaskTag
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate
import javax.inject.Inject

data class TaskEditorUiState(
    val workspaceId: Int? = null,
    val routeBoardId: Int? = null,
    val boardId: Int? = null,
    val originBoardId: Int? = null,
    val requestedTaskId: Int? = null,
    val taskId: Int? = null,
    val task: KanbanTask? = null,
    val initializing: Boolean = false,
    val initializationFailure: AppError? = null,
    val boardOptions: List<TaskBoardOption> = emptyList(),
    val columnOptions: List<TaskColumnOption> = emptyList(),
    val catalogs: TaskEditorCatalogState = TaskEditorCatalogState(),
    val checklistCatalog: TaskEditorChecklistWindowState = TaskEditorChecklistWindowState(),
    val activityCatalog: TaskEditorActivityWindowState = TaskEditorActivityWindowState(),
    val childWriteUncertain: Boolean = false,
    val locationBusy: Boolean = false,
    val listCopy: TaskEditorListCopyState = TaskEditorListCopyState(),
    val title: String = "",
    val description: String = "",
    val category: String = "",
    val priority: Priority = Priority.NONE,
    val availableTags: List<TaskTag> = emptyList(),
    val selectedTagNames: List<String> = emptyList(),
    val tagQuery: String = "",
    val tagSelectorOpen: Boolean = false,
    val startAt: InstantValue? = null,
    val dueAt: InstantValue? = null,
    val dueIsAllDay: Boolean = false,
    val allDayWorkBlockConfirmationVisible: Boolean = false,
    val endAt: InstantValue? = null,
    val reminder: TaskReminderSelection = TaskReminderSelection(),
    val recurrenceKind: TaskRecurrenceKind = TaskRecurrenceKind.NONE,
    val recurrenceBehavior: String = DEFAULT_RECURRENCE_BEHAVIOR,
    val recurrenceInterval: Int = 1,
    val recurrenceTargetColumn: String? = null,
    val archived: Boolean = false,
    val newStepTitle: String = "",
    val editingStepId: Int? = null,
    val editingStepTitle: String = "",
    val editingStepOriginalTitle: String? = null,
    val checklistOrder: ChecklistOrderUiState = ChecklistOrderUiState(),
    val newComment: String = "",
    val currentUserId: Int? = null,
    val editingActivityId: Int? = null,
    val editingActivityBody: String = "",
    val attachmentCatalog: TaskAttachmentWindowState = TaskAttachmentWindowState(),
    val attachmentTransfers: List<AttachmentTransfer> = emptyList(),
    val attachmentBusy: Boolean = false,
    val downloadedAttachment: DownloadedAttachment? = null,
    val downloadedAttachmentDisposition: DownloadedAttachmentDisposition? = null,
    val saving: Boolean = false,
    val saveUncertain: Boolean = false,
    val auxiliaryBusy: Boolean = false,
    val lifecycleBusy: Boolean = false,
    val exitConfirmationVisible: Boolean = false,
    val closeRequested: Boolean = false,
    val operationMessage: String? = null,
    val saved: Boolean = false,
    val savedTaskIdentity: QualifiedTaskIdentity? = null,
    val failure: AppError? = null,
    val retryAction: TaskEditorAction? = null,
    internal val baseline: TaskEditorDraftValues? = null,
) {
    val isExisting: Boolean get() = taskId != null
    val boardIsValid: Boolean get() = boardId != null && boardOptions.any { it.id == boardId }
    val categoryIsValid: Boolean get() =
        catalogs.categoryProof?.selected?.columnName == category ||
            columnOptions.any { it.name == category }
    val recurrenceTargetIsValid: Boolean
        get() =
            recurrenceKind == TaskRecurrenceKind.NONE ||
                recurrenceTargetColumn == null ||
                catalogs.recurrenceProof?.selected?.columnName == recurrenceTargetColumn ||
                columnOptions.any { it.name == recurrenceTargetColumn }
    val canSave: Boolean
        get() =
            title.isNotBlank() &&
                boardIsValid &&
                categoryIsValid &&
                recurrenceTargetIsValid &&
                reminder.isValid &&
                recurrenceInterval in MIN_RECURRENCE_INTERVAL..MAX_RECURRENCE_INTERVAL &&
                !saving &&
                !saveUncertain &&
                !catalogs.loading &&
                !lifecycleBusy &&
                !initializing &&
                initializationFailure == null &&
                !locationBusy
    val hasUnsavedTaskChanges: Boolean get() = baseline?.let { currentDraftValues() != it } == true
    val hasUnsubmittedAuxiliaryDraft: Boolean
        get() =
            newStepTitle.isNotBlank() ||
                editingStepIsDirty() ||
                checklistOrder.dirty ||
                newComment.isNotBlank() ||
                editingActivityIsDirty()
    val isDirty: Boolean get() = hasUnsavedTaskChanges || hasUnsubmittedAuxiliaryDraft
    val canSaveFromExitConfirmation: Boolean
        get() = hasUnsavedTaskChanges && !hasUnsubmittedAuxiliaryDraft && canSave
    val tags: String get() = selectedTagNames.joinToString(", ")
    internal val filteredAvailableTags: List<TaskTag>
        get() = TaskEditorTagSelectionPolicy.filterCatalog(availableTags, tagQuery)

    private fun editingActivityIsDirty(): Boolean {
        val activityId = editingActivityId ?: return false
        val original = task?.activityEntries?.firstOrNull { it.id == activityId }?.body ?: return editingActivityBody.isNotBlank()
        return editingActivityBody != original
    }

    private fun editingStepIsDirty(): Boolean {
        if (editingStepId == null) return false
        val original = editingStepOriginalTitle ?: return editingStepTitle.isNotBlank()
        return editingStepTitle != original
    }
}

sealed interface TaskEditorAction {
    data class Catalog(
        val action: TaskEditorCatalogAction,
    ) : TaskEditorAction

    data class Tags(
        val action: TaskEditorTagAction,
    ) : TaskEditorAction

    sealed interface Details : TaskEditorAction

    sealed interface Schedule : TaskEditorAction

    sealed interface Checklist : TaskEditorAction

    sealed interface ChecklistRow : Checklist {
        val identity: Long
        val publication: Long
    }

    sealed interface Activity : TaskEditorAction

    sealed interface Attachments : TaskEditorAction

    sealed interface Lifecycle : TaskEditorAction

    data object RetryFailure : TaskEditorAction

    data class ChangeTitle(
        val value: String,
    ) : Details

    data class ChangeDescription(
        val value: String,
    ) : Details

    data class SelectCategory(
        val option: TaskColumnOption,
    ) : Details

    data class SelectBoard(
        val option: TaskBoardOption,
    ) : Details

    data object RetryLocation : Details

    data class SelectPriority(
        val value: Priority,
    ) : Details

    data class ChangeTags(
        val value: String,
    ) : Details

    data object ShowTagSelector : Details

    data object HideTagSelector : Details

    data class ChangeTagQuery(
        val value: String,
    ) : Details

    data class ToggleTagSelection(
        val name: String,
    ) : Details

    data class RemoveTag(
        val name: String,
    ) : Details

    data class ChangeArchived(
        val value: Boolean,
    ) : Details

    data class ChangeStart(
        val value: InstantValue?,
    ) : Schedule

    data class ChangeDue(
        val value: InstantValue?,
    ) : Schedule

    data class ChangeAllDayDueDate(
        val value: LocalDate?,
    ) : Schedule

    data class ChangeDueAllDay(
        val value: Boolean,
    ) : Schedule

    data object ConfirmDueAllDay : Schedule

    data object CancelDueAllDay : Schedule

    data class ChangeEnd(
        val value: InstantValue?,
    ) : Schedule

    data class SelectReminder(
        val option: TaskReminderOption,
    ) : Schedule

    data class ChangeCustomReminderMinutes(
        val value: String,
    ) : Schedule

    data class SelectRecurrenceKind(
        val value: TaskRecurrenceKind,
    ) : Schedule

    data class ChangeRecurrenceInterval(
        val value: Int,
    ) : Schedule

    data class ChangeRecurrenceTargetColumn(
        val option: TaskColumnOption?,
    ) : Schedule

    data class ChangeNewStepTitle(
        val value: String,
    ) : Checklist

    data class ToggleStep(
        val step: TaskStep,
        override val identity: Long,
        override val publication: Long,
    ) : ChecklistRow

    data class BeginStepEdit(
        val step: TaskStep,
        override val identity: Long,
        override val publication: Long,
    ) : ChecklistRow

    data class ChangeStepEditTitle(
        val value: String,
    ) : Checklist

    data object SaveStepEdit : Checklist

    data object ReviewStepEdit : Checklist

    data object CancelStepEdit : Checklist

    data class DeleteStep(
        val stepId: Int,
        override val identity: Long,
        override val publication: Long,
    ) : ChecklistRow

    data object AddStep : Checklist

    data class ContinueChecklist(
        val identity: Long,
        val preceding: Boolean,
    ) : Checklist

    data class ChecklistViewport(
        val viewport: EditorCatalogViewport,
    ) : Checklist

    data object RefreshChecklist : Checklist

    data object ShowChecklistOrder : Checklist

    data object CancelChecklistOrder : Checklist

    data class MoveChecklistStep(
        val stepId: Int,
        val offset: Int,
        override val identity: Long,
        override val publication: Long,
    ) : ChecklistRow

    data object SaveChecklistOrder : Checklist

    data class ChangeNewComment(
        val value: String,
    ) : Activity

    data class ContinueActivity(
        val identity: Long,
        val preceding: Boolean,
    ) : Activity

    data class ActivityViewport(
        val viewport: EditorCatalogViewport,
    ) : Activity

    data object RefreshActivity : Activity

    data class BeginActivityEdit(
        val entry: TaskActivityEntry,
        val identity: Long,
        val publication: Long,
    ) : Activity

    data class ChangeActivityEditBody(
        val value: String,
    ) : Activity

    data class DeleteActivity(
        val activityId: Int,
        val identity: Long,
        val publication: Long,
    ) : Activity

    data object AddComment : Activity

    data object SaveActivityEdit : Activity

    data object CancelActivityEdit : Activity

    data class SelectAttachments(
        val contentUris: List<String>,
    ) : Attachments

    data class RetryAttachment(
        val clientUploadId: String,
    ) : Attachments

    data class CancelAttachment(
        val clientUploadId: String,
    ) : Attachments

    data class DeleteAttachment(
        val attachmentId: Int,
        val windowIdentity: Long? = null,
    ) : Attachments

    data class DownloadAttachment(
        val attachmentId: Int,
        val disposition: DownloadedAttachmentDisposition = DownloadedAttachmentDisposition.OPEN,
        val windowIdentity: Long? = null,
    ) : Attachments

    data object RefreshAttachments : Attachments

    data class ContinueAttachments(
        val identity: Long,
        val preceding: Boolean,
    ) : Attachments

    data class AttachmentViewport(
        val identity: Long,
        val visibleIds: List<Int>,
    ) : Attachments

    data object DownloadHandled : Attachments

    data object Save : Lifecycle

    data object RequestClose : Lifecycle

    data object KeepEditing : Lifecycle

    data object DiscardAndClose : Lifecycle

    data class ListCopy(
        val action: TaskEditorListCopyAction,
    ) : Lifecycle

    data object DeleteTask : Lifecycle

    data object CloseHandled : Lifecycle

    data object SavedHandled : Lifecycle

    data object ClearError : Lifecycle
}

@HiltViewModel
class TaskEditorViewModel
    @Inject
    constructor(
        private val dependencies: TaskEditorDependencies,
        editorRepository: TaskEditorRepository,
        savedStateHandle: SavedStateHandle,
    ) : ViewModel() {
        private val savedState = TaskEditorSavedState(savedStateHandle)
        private val store = TaskEditorStateStore(savedState::persist)
        private val locationController: TaskEditorLocationController =
            TaskEditorLocationController(editorRepository, store, viewModelScope, ::rejectAuthority, ::bindCatalogs)
        private val catalogs = TaskEditorCatalogController(dependencies, store, locationController, viewModelScope, ::rejectAuthority)
        private val loader =
            TaskEditorLoader(editorRepository, store, viewModelScope, ::publishLoaded, ::clearAuthority, savedState::acknowledgedTaskId)
        private val draftController = TaskEditorDraftController(store, locationController)
        private val listCopyController =
            TaskEditorListCopyController(dependencies.listReads, dependencies.repository, store, viewModelScope)
        private val lifecycleController: TaskEditorLifecycleController =
            TaskEditorLifecycleController(
                dependencies.repository,
                listCopyController,
                dependencies.taskMutationSignals,
                store,
                viewModelScope,
                ::bindSavedTaskCollections,
            )
        private val checklistController =
            TaskEditorChecklistController(
                dependencies.checklist,
                dependencies.taskMutationSignals,
                store,
                viewModelScope,
            )
        private val activityController =
            TaskEditorActivityController(
                dependencies.activity,
                dependencies.sessionRepository,
                store,
                viewModelScope,
            )
        private val attachmentController =
            TaskEditorAttachmentController(
                dependencies.repository,
                dependencies.attachmentTransfers,
                store,
                viewModelScope,
            )

        val state: StateFlow<TaskEditorUiState> = store.state

        init {
            attachmentController.observe()
        }

        fun open(request: TaskEditorOpenRequest) = loader.open(request)

        fun retryLoading() = loader.retry()

        private fun publishLoaded(
            request: TaskEditorOpenRequest,
            content: TaskEditorContent,
            token: Long,
            owner: CollectionOwner,
        ) {
            val authoritative = content.task.toEditorState(request, content.context, currentUserId())
            store.replace(savedState.restore(request.workspaceId, request.boardId, request.taskId, authoritative, owner))
            locationController.refresh(request.workspaceId, content.context, token, owner)
            attachmentController.bind(owner, token)
            attachmentController.synchronizeVisibleTransfers()
            if (request.taskId != null) attachmentController.refresh()
            listCopyController.bind(owner, token)
        }

        fun onAction(action: TaskEditorAction) {
            if (!store.value.acceptsActions) return
            when (action) {
                is TaskEditorAction.Details -> draftController.handle(action)
                is TaskEditorAction.Schedule -> draftController.handle(action)
                is TaskEditorAction.Checklist -> checklistController.handle(action)
                is TaskEditorAction.Activity -> activityController.handle(action)
                is TaskEditorAction.Attachments -> attachmentController.handle(action)
                is TaskEditorAction.Lifecycle -> lifecycleController.handle(action)
                else -> handleCatalog(action)
            }
        }

        private fun handleCatalog(action: TaskEditorAction) {
            when (action) {
                TaskEditorAction.RetryFailure -> retryFailure()
                is TaskEditorAction.Catalog -> catalogs.handle(action.action)
                is TaskEditorAction.Tags -> catalogs.handle(action.action)
                else -> Unit
            }
        }

        fun close() {
            checklistController.clear()
            activityController.clear()
            catalogs.clear()
            attachmentController.close()
            listCopyController.clear()
            loader.close()
            locationController.clear()
            store.generation.advance()
            savedState.clear()
            store.replace(TaskEditorUiState())
        }

        private fun clearAuthority() {
            checklistController.clear()
            activityController.clear()
            catalogs.clear()
            attachmentController.close()
            listCopyController.clear()
            locationController.clear()
            savedState.clear()
        }

        private fun rejectAuthority(error: AppError) = loader.rejectAuthority(error)

        private fun bindCatalogs(
            owner: CollectionOwner,
            token: Long,
        ) {
            catalogs.bind(owner, token)
            checklistController.bind(owner, token)
            activityController.bind(owner, token)
        }

        private fun bindSavedTaskCollections(
            owner: CollectionOwner,
            token: Long,
        ) {
            checklistController.bind(owner, token)
            activityController.bind(owner, token)
            attachmentController.bind(owner, token)
            attachmentController.refresh()
            listCopyController.bind(owner, token)
        }

        private fun currentUserId(): Int? =
            when (val session = dependencies.sessionRepository.state.value) {
                is SessionState.Authenticated -> session.user.id
                is SessionState.Locked -> session.user?.id
                else -> null
            }

        private fun retryFailure() {
            val retry = store.value.retryAction ?: return
            store.update { copy(failure = null, retryAction = null) }
            onAction(retry)
        }
    }

private val TaskEditorUiState.acceptsActions: Boolean
    get() = boardId != null && !initializing && initializationFailure == null

private fun KanbanTask?.toEditorState(
    request: TaskEditorOpenRequest,
    context: TaskEditorContext,
    currentUserId: Int?,
): TaskEditorUiState {
    val columnOptions = context.editorColumnOptions()
    val category = editorCategory(columnOptions, request.initialCategory)
    val recurrenceTarget = editorRecurrenceTarget(columnOptions)
    val state =
        TaskEditorUiState(
            workspaceId = request.workspaceId,
            routeBoardId = request.boardId,
            boardId = context.board.id,
            originBoardId = this?.boardId,
            requestedTaskId = request.taskId,
            taskId = this?.id,
            task = this,
            boardOptions = listOf(TaskBoardOption(context.board.id, context.board.name)),
            columnOptions = columnOptions,
            title = this?.title.orEmpty(),
            description = this?.description.orEmpty(),
            category = category,
            priority = this?.effectivePriority ?: Priority.NONE,
            availableTags = context.tags.sortedBy { it.name.lowercase() },
            selectedTagNames = TaskEditorTagSelectionPolicy.fromLegacyValue(this?.tags),
            startAt = this?.startAt ?: request.initialStartAt.takeIf { this == null },
            dueAt = this?.dueAt,
            dueIsAllDay = this?.let(TaskDueDatePolicy::isAllDay) == true,
            endAt = this?.endAt ?: request.initialEndAt.takeIf { this == null },
            reminder = TaskReminderSelection.fromMinutes(this?.reminderOffsetMinutes),
            recurrenceKind = TaskRecurrenceKind.fromWire(this?.recurrenceKind),
            recurrenceBehavior = this?.recurrenceBehavior ?: DEFAULT_RECURRENCE_BEHAVIOR,
            recurrenceInterval = editorRecurrenceInterval(),
            recurrenceTargetColumn = recurrenceTarget,
            archived = this?.isArchived ?: false,
            currentUserId = currentUserId,
            checklistOrder =
                ChecklistOrderUiState(
                    authoritativeIds =
                        this
                            ?.steps
                            ?.sortedBy(TaskStep::position)
                            ?.map(TaskStep::id)
                            .orEmpty(),
                    draftIds =
                        this
                            ?.steps
                            ?.sortedBy(TaskStep::position)
                            ?.map(TaskStep::id)
                            .orEmpty(),
                ),
        )
    return state.copy(baseline = state.currentDraftValues())
}

internal fun TaskEditorContext.editorColumnOptions(): List<TaskColumnOption> =
    columns
        .sortedBy { it.position }
        .map { TaskColumnOption(it.id, it.columnName) }

private fun KanbanTask?.editorCategory(
    columnOptions: List<TaskColumnOption>,
    initialCategory: String?,
): String =
    if (this == null) {
        columnOptions.canonical(initialCategory) ?: columnOptions.firstOrNull()?.name.orEmpty()
    } else {
        columnOptions.canonical(category) ?: category
    }

private fun KanbanTask?.editorRecurrenceTarget(columnOptions: List<TaskColumnOption>): String? {
    val target = this?.recurrenceTargetColumn?.takeIf(String::isNotBlank)
    return columnOptions.canonical(target) ?: target
}

private fun KanbanTask?.editorRecurrenceInterval(): Int =
    this?.recurrenceInterval?.coerceIn(MIN_RECURRENCE_INTERVAL, MAX_RECURRENCE_INTERVAL) ?: 1

private fun List<TaskColumnOption>.canonical(value: String?): String? = find { it.name.equals(value, true) }?.name

internal fun TaskEditorUiState.toDraft(): TaskDraft =
    TaskDraft(
        id = taskId ?: 0,
        boardId = requireNotNull(boardId),
        title = title.trim(),
        description = description.trim().takeIf(String::isNotEmpty),
        category = category,
        positionKey = task?.positionKey ?: 0,
        priority = priority.wireValue,
        colorKey = priority.wireValue,
        tags = selectedTagNames.joinToString(", "),
        startAt = startAt,
        dueAt = dueAt,
        endAt = endAt,
        finishedAt = task?.finishedAt,
        archivedAt = task?.archivedAt,
        reminderOffsetMinutes = reminder.effectiveMinutes,
        recurrenceKind = recurrenceKind.wireValue.takeUnless { recurrenceKind == TaskRecurrenceKind.NONE },
        recurrenceBehavior = recurrenceBehavior.takeUnless { recurrenceKind == TaskRecurrenceKind.NONE },
        recurrenceInterval = recurrenceInterval.takeUnless { recurrenceKind == TaskRecurrenceKind.NONE },
        recurrenceTargetColumn = recurrenceTargetColumn?.takeUnless { recurrenceKind == TaskRecurrenceKind.NONE },
        recurrenceSourceTaskId = task?.recurrenceSourceTaskId,
        isArchived = archived,
        updatedAt = task?.updatedAt,
    )
