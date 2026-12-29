package com.johnsontech.kanbantasker.feature.integrations

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.MicrosoftTodoRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoImportOptions
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoSnapshot
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoStatus
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoTask
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.SessionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MicrosoftTodoUiState(
    val status: MicrosoftTodoStatus? = null,
    val snapshot: MicrosoftTodoSnapshot? = null,
    val selected: Set<MicrosoftTodoTaskKey> = emptySet(),
    val loading: Boolean = true,
    val error: AppError? = null,
    val connectUrl: String? = null,
    val importing: Set<Pair<String, String>> = emptySet(),
    val bulkImporting: Boolean = false,
    val validatingImport: Boolean = false,
    val importDestination: MicrosoftTodoImportDestination = MicrosoftTodoImportDestination(),
    val message: String? = null,
    val filters: MicrosoftTodoFilters = MicrosoftTodoFilters(),
    val completionOverrides: Map<MicrosoftTodoTaskKey, Boolean> = emptyMap(),
    val completionGrace: Set<MicrosoftTodoTaskKey> = emptySet(),
    val detailKey: MicrosoftTodoTaskKey? = null,
    val selectionMode: Boolean = false,
    val listPickerVisible: Boolean = false,
    val listPickerSearch: String = "",
    val filterSheetVisible: Boolean = false,
    val connectionSheetVisible: Boolean = false,
    val importRequest: MicrosoftTodoImportRequest? = null,
) {
    val visibleTasks: List<MicrosoftTodoTask>
        get() =
            MicrosoftTodoPresentationPolicy.tasks(
                snapshot = snapshot,
                projection =
                    MicrosoftTodoTaskProjection(
                        filters = filters,
                        completionOverrides = completionOverrides,
                        completionGrace = completionGrace,
                    ),
            )
    val detailTask: MicrosoftTodoTask?
        get() = MicrosoftTodoPresentationPolicy.detailTask(snapshot, detailKey)
    val activeFilterCount: Int
        get() = MicrosoftTodoFilterPresentationPolicy.activeCount(filters)
    val selectedListName: String
        get() = snapshot?.lists?.firstOrNull { it.externalListId == filters.listId }?.displayName ?: "All lists"
    val importInProgress: Boolean
        get() = validatingImport || bulkImporting || importing.isNotEmpty()
}

private sealed interface MicrosoftTodoRetryOperation {
    data object RefreshStatus : MicrosoftTodoRetryOperation

    data object RequestConnect : MicrosoftTodoRetryOperation

    data object Disconnect : MicrosoftTodoRetryOperation

    data object RefreshTasks : MicrosoftTodoRetryOperation

    data class SetCompletion(
        val listId: String,
        val taskId: String,
        val completed: Boolean,
    ) : MicrosoftTodoRetryOperation

    data class ImportSelected(
        val selected: List<Pair<String, String>>,
        val options: MicrosoftTodoImportOptions,
    ) : MicrosoftTodoRetryOperation

    data class ImportOne(
        val listId: String,
        val taskId: String,
        val options: MicrosoftTodoImportOptions,
    ) : MicrosoftTodoRetryOperation
}

@HiltViewModel
@Suppress("TooManyFunctions")
class MicrosoftTodoViewModel
    @Inject
    constructor(
        private val repository: MicrosoftTodoRepository,
        private val destinationController: MicrosoftTodoImportDestinationController,
        private val sessionRepository: SessionRepository,
        private val environment: EnvironmentConfig,
        private val savedStateHandle: SavedStateHandle,
    ) : ViewModel() {
        private val ownerKey = currentOwnerKey()
        private val mutableState = MutableStateFlow(restoredState())
        private var retryOperation: MicrosoftTodoRetryOperation? = null
        private val completionTransactions = mutableMapOf<MicrosoftTodoTaskKey, Long>()
        private var completionTransactionSequence = 0L
        val state: StateFlow<MicrosoftTodoUiState> = mutableState.asStateFlow()

        init {
            destinationController.attach(viewModelScope)
            clearSavedStateIfOwnerChanged()
            refreshStatus()
            viewModelScope.launch {
                destinationController.state.collect { destination ->
                    mutableState.value = mutableState.value.copy(importDestination = destination)
                    persistDestination(destination)
                }
            }
            if (mutableState.value.importRequest != null) openImportDestination()
        }

        fun refreshStatus() =
            launch {
                clearFailure()
                when (val result = repository.refreshStatus()) {
                    is Outcome.Success -> {
                        mutableState.value = mutableState.value.copy(status = result.value, loading = false)
                        if (result.value.isConnected == true) refreshTasks()
                    }
                    is Outcome.Failure -> fail(result.error, MicrosoftTodoRetryOperation.RefreshStatus)
                }
            }

        fun requestConnect() =
            launch {
                clearFailure()
                when (val result = repository.authorizationUrl(environment.mobileCallbackUrl)) {
                    is Outcome.Success -> mutableState.value = mutableState.value.copy(connectUrl = result.value)
                    is Outcome.Failure -> fail(result.error, MicrosoftTodoRetryOperation.RequestConnect)
                }
            }

        fun consumeConnectUrl() {
            mutableState.value = mutableState.value.copy(connectUrl = null)
        }

        fun disconnect() =
            launch {
                clearFailure()
                when (val result = repository.disconnect()) {
                    is Outcome.Success -> {
                        publishDisconnected()
                        dismissConnectionSheet()
                    }
                    is Outcome.Failure -> fail(result.error, MicrosoftTodoRetryOperation.Disconnect)
                }
            }

        fun refreshTasks() =
            launch {
                clearFailure()
                when (val result = repository.refresh()) {
                    is Outcome.Success ->
                        mutableState.value =
                            mutableState.value.copy(
                                snapshot = result.value,
                                loading = false,
                            )
                    is Outcome.Failure -> fail(result.error, MicrosoftTodoRetryOperation.RefreshTasks)
                }
            }

        fun onImportDestinationAction(action: MicrosoftTodoImportDestinationAction) {
            if (action is MicrosoftTodoImportDestinationAction.Catalog) {
                destinationController.catalogAction(action.action)
            } else {
                onDestinationFormAction(action)
            }
        }

        private fun onDestinationFormAction(action: MicrosoftTodoImportDestinationAction) {
            when (action) {
                is MicrosoftTodoImportDestinationAction.Columns -> destinationController.columnAction(action.action)
                MicrosoftTodoImportDestinationAction.Refresh -> launch { destinationController.refresh() }
                is MicrosoftTodoImportDestinationAction.SelectWorkspace ->
                    launch { destinationController.selectWorkspace(action.workspaceId) }
                is MicrosoftTodoImportDestinationAction.SelectBoard ->
                    launch { destinationController.selectBoard(action.boardId, action.expectedWindow) }
                is MicrosoftTodoImportDestinationAction.SelectColumn -> destinationController.selectColumn(action.columnName)
                else -> onDestinationOptionAction(action)
            }
        }

        private fun onDestinationOptionAction(action: MicrosoftTodoImportDestinationAction) {
            when (action) {
                is MicrosoftTodoImportDestinationAction.SelectPriority -> destinationController.selectPriority(action.priority)
                is MicrosoftTodoImportDestinationAction.SetMapImportantToHigh -> destinationController.setMapImportantToHigh(action.enabled)
                is MicrosoftTodoImportDestinationAction.SetPreserveDates -> destinationController.setPreserveDates(action.enabled)
                else -> Unit
            }
        }

        fun retryImportDestination() = launch { destinationController.retry() }

        fun dismissImportDestinationError() = destinationController.dismissError()

        fun toggleSelection(
            listId: String,
            taskId: String,
        ) {
            val key = MicrosoftTodoTaskKey(listId, taskId)
            val selected = mutableState.value.selected
            mutableState.value = mutableState.value.copy(selected = if (key in selected) selected - key else selected + key)
            persistUiState()
        }

        fun selectList(listId: String?) {
            mutableState.value =
                mutableState.value.copy(
                    filters = mutableState.value.filters.copy(listId = listId),
                    listPickerVisible = false,
                    listPickerSearch = "",
                )
            persistUiState()
        }

        fun updateSearch(value: String) {
            mutableState.value = mutableState.value.copy(filters = mutableState.value.filters.copy(search = value))
            persistUiState()
        }

        fun toggleToday() = updateFilters { copy(today = !today) }

        fun toggleImportant() = updateFilters { copy(important = !important) }

        fun togglePlanned() = updateFilters { copy(planned = !planned) }

        fun toggleShowCompleted() = updateFilters { copy(showCompleted = !showCompleted) }

        fun resetFilters() {
            mutableState.value = mutableState.value.copy(filters = MicrosoftTodoFilters(search = mutableState.value.filters.search))
            persistUiState()
        }

        fun openListPicker() {
            mutableState.value = mutableState.value.copy(listPickerVisible = true)
            persistUiState()
        }

        fun dismissListPicker() {
            mutableState.value = mutableState.value.copy(listPickerVisible = false, listPickerSearch = "")
            persistUiState()
        }

        fun updateListPickerSearch(value: String) {
            mutableState.value = mutableState.value.copy(listPickerSearch = value)
        }

        fun openFilterSheet() {
            mutableState.value = mutableState.value.copy(filterSheetVisible = true)
            persistUiState()
        }

        fun dismissFilterSheet() {
            mutableState.value = mutableState.value.copy(filterSheetVisible = false)
            persistUiState()
        }

        fun openConnectionSheet() {
            mutableState.value = mutableState.value.copy(connectionSheetVisible = true)
            persistUiState()
        }

        fun dismissConnectionSheet() {
            if (mutableState.value.importInProgress) return
            mutableState.value = mutableState.value.copy(connectionSheetVisible = false)
            persistUiState()
        }

        fun enterSelectionMode() {
            mutableState.value = mutableState.value.copy(selectionMode = true, selected = emptySet())
            persistUiState()
        }

        fun exitSelectionMode() {
            if (mutableState.value.importInProgress) return
            mutableState.value = mutableState.value.copy(selectionMode = false, selected = emptySet())
            persistUiState()
        }

        fun selectAllVisible() {
            if (!mutableState.value.selectionMode) return
            mutableState.value =
                mutableState.value.copy(
                    selected =
                        mutableState.value.selected +
                            mutableState.value.visibleTasks.map {
                                MicrosoftTodoTaskKey(it.externalListId, it.externalTaskId)
                            },
                )
            persistUiState()
        }

        fun clearSelection() {
            mutableState.value = mutableState.value.copy(selected = emptySet())
            persistUiState()
        }

        fun showDetails(
            listId: String,
            taskId: String,
        ) {
            mutableState.value = mutableState.value.copy(detailKey = MicrosoftTodoTaskKey(listId, taskId))
        }

        fun dismissDetails() {
            mutableState.value = mutableState.value.copy(detailKey = null)
        }

        fun setCompletion(
            listId: String,
            taskId: String,
            completed: Boolean,
        ) = launch { performSetCompletion(listId, taskId, completed) }

        fun requestSelectedImport() {
            val selected = mutableState.value.selected
            if (selected.isEmpty() || mutableState.value.importInProgress) return
            mutableState.value = mutableState.value.copy(importRequest = MicrosoftTodoImportRequest.bulk(selected))
            persistUiState()
            openImportDestination()
        }

        fun requestSingleImport(
            listId: String,
            taskId: String,
        ) {
            if (mutableState.value.importInProgress) return
            mutableState.value =
                mutableState.value.copy(
                    importRequest = MicrosoftTodoImportRequest.single(MicrosoftTodoTaskKey(listId, taskId)),
                    detailKey = null,
                )
            persistUiState()
            openImportDestination()
        }

        fun dismissImportSheet() {
            if (mutableState.value.importInProgress) return
            destinationController.close()
            mutableState.value = mutableState.value.copy(importRequest = null)
            persistUiState()
        }

        fun confirmImport() {
            val request = mutableState.value.importRequest ?: return
            val tasks = request.tasks.map { it.listId to it.taskId }
            if (tasks.isEmpty() || mutableState.value.importInProgress) return
            mutableState.value = mutableState.value.copy(validatingImport = true)
            launch {
                try {
                    val options = destinationController.validatedOptions() ?: return@launch
                    if (mutableState.value.importRequest != request) return@launch
                    if (request.mode == MicrosoftTodoImportMode.SINGLE && tasks.size == 1) {
                        performSingleImport(tasks.single().first, tasks.single().second, options)
                    } else {
                        performBulkImport(tasks, options)
                    }
                } finally {
                    mutableState.value = mutableState.value.copy(validatingImport = false)
                }
            }
        }

        fun retry() {
            val operation = retryOperation ?: return
            clearFailure()
            when (operation) {
                MicrosoftTodoRetryOperation.RefreshStatus -> refreshStatus()
                MicrosoftTodoRetryOperation.RequestConnect -> requestConnect()
                MicrosoftTodoRetryOperation.Disconnect -> disconnect()
                MicrosoftTodoRetryOperation.RefreshTasks -> refreshTasks()
                is MicrosoftTodoRetryOperation.SetCompletion ->
                    setCompletion(operation.listId, operation.taskId, operation.completed)
                is MicrosoftTodoRetryOperation.ImportSelected ->
                    launch { performBulkImport(operation.selected, operation.options) }
                is MicrosoftTodoRetryOperation.ImportOne ->
                    launch { performSingleImport(operation.listId, operation.taskId, operation.options) }
            }
        }

        fun dismissError() {
            clearFailure()
        }

        private suspend fun performSetCompletion(
            listId: String,
            taskId: String,
            completed: Boolean,
        ) {
            val key = MicrosoftTodoTaskKey(listId, taskId)
            if (completionTransactions.containsKey(key)) return
            val transaction = ++completionTransactionSequence
            completionTransactions[key] = transaction
            clearFailure()
            mutableState.value =
                mutableState.value.copy(
                    completionOverrides = mutableState.value.completionOverrides + (key to completed),
                    completionGrace =
                        if (completed && !mutableState.value.filters.showCompleted) {
                            mutableState.value.completionGrace + key
                        } else {
                            mutableState.value.completionGrace
                        },
                )
            val graceJob = scheduleCompletionGraceRemoval(key, transaction, completed)
            when (val result = repository.setCompletion(listId, taskId, completed)) {
                is Outcome.Success ->
                    if (ownsCompletion(key, transaction)) {
                        settleSuccessfulCompletion(key, transaction, completed, graceJob)
                    }
                is Outcome.Failure ->
                    if (ownsCompletion(key, transaction)) {
                        graceJob?.cancel()
                        completionTransactions.remove(key)
                        mutableState.value =
                            mutableState.value.copy(
                                completionOverrides = mutableState.value.completionOverrides - key,
                                completionGrace = mutableState.value.completionGrace - key,
                            )
                        fail(
                            result.error,
                            MicrosoftTodoRetryOperation.SetCompletion(listId, taskId, completed),
                        )
                    }
            }
        }

        private suspend fun settleSuccessfulCompletion(
            key: MicrosoftTodoTaskKey,
            transaction: Long,
            completed: Boolean,
            graceJob: Job?,
        ) {
            when (val refresh = repository.refresh()) {
                is Outcome.Success ->
                    if (ownsCompletion(key, transaction)) {
                        mutableState.value = mutableState.value.copy(snapshot = refresh.value)
                    }
                is Outcome.Failure ->
                    if (ownsCompletion(key, transaction)) {
                        mutableState.value =
                            mutableState.value.copy(snapshot = mutableState.value.snapshot.withCompletion(key, completed))
                        fail(refresh.error, MicrosoftTodoRetryOperation.RefreshTasks)
                    }
            }
            graceJob?.join()
            if (!ownsCompletion(key, transaction)) return
            completionTransactions.remove(key)
            mutableState.value =
                mutableState.value.copy(
                    completionOverrides = mutableState.value.completionOverrides - key,
                    completionGrace = mutableState.value.completionGrace - key,
                )
        }

        private fun scheduleCompletionGraceRemoval(
            key: MicrosoftTodoTaskKey,
            transaction: Long,
            completed: Boolean,
        ): Job? {
            if (!completed || mutableState.value.filters.showCompleted) return null
            return viewModelScope.launch {
                delay(COMPLETION_FEEDBACK_MILLIS)
                if (!ownsCompletion(key, transaction)) return@launch
                mutableState.value =
                    mutableState.value.copy(
                        completionGrace = mutableState.value.completionGrace - key,
                    )
            }
        }

        private suspend fun performBulkImport(
            selected: List<Pair<String, String>>,
            options: MicrosoftTodoImportOptions,
        ) {
            clearFailure()
            mutableState.value = mutableState.value.copy(bulkImporting = true, message = null)
            when (val result = repository.import(selected, options)) {
                is Outcome.Success ->
                    mutableState.value =
                        mutableState.value.copy(
                            selected = emptySet(),
                            bulkImporting = false,
                            selectionMode = false,
                            importRequest = null,
                            message = "Imported ${result.value} Microsoft To Do items as Kanban Tasker copies.",
                        )
                is Outcome.Failure -> {
                    mutableState.value = mutableState.value.copy(bulkImporting = false)
                    fail(result.error, MicrosoftTodoRetryOperation.ImportSelected(selected, options))
                }
            }
            persistUiState()
        }

        private suspend fun performSingleImport(
            listId: String,
            taskId: String,
            options: MicrosoftTodoImportOptions,
        ) {
            val importKey = listId to taskId
            val taskKey = MicrosoftTodoTaskKey(listId, taskId)
            clearFailure()
            mutableState.value =
                mutableState.value.copy(
                    importing = mutableState.value.importing + importKey,
                    message = null,
                )
            when (val result = repository.importOne(listId, taskId, options)) {
                is Outcome.Success ->
                    mutableState.value =
                        mutableState.value.copy(
                            importing = mutableState.value.importing - importKey,
                            selected = mutableState.value.selected - taskKey,
                            selectionMode = false,
                            importRequest = null,
                            message = "Imported ${result.value.title} as a Kanban Tasker copy.",
                        )
                is Outcome.Failure -> {
                    mutableState.value = mutableState.value.copy(importing = mutableState.value.importing - importKey)
                    fail(result.error, MicrosoftTodoRetryOperation.ImportOne(listId, taskId, options))
                }
            }
            persistUiState()
        }

        private fun publishDisconnected() {
            mutableState.value =
                mutableState.value.copy(
                    status = mutableState.value.status?.copy(isConnected = false, accountName = ""),
                    snapshot = null,
                    selected = emptySet(),
                    importing = emptySet(),
                    bulkImporting = false,
                    selectionMode = false,
                    importRequest = null,
                    connectionSheetVisible = false,
                    loading = false,
                    error = null,
                    message = null,
                )
            persistUiState()
        }

        private fun launch(block: suspend () -> Unit) {
            viewModelScope.launch { block() }
        }

        private fun fail(
            error: AppError,
            operation: MicrosoftTodoRetryOperation,
        ) {
            retryOperation = operation
            mutableState.value = mutableState.value.copy(loading = false, error = error)
        }

        private fun clearFailure() {
            retryOperation = null
            mutableState.value = mutableState.value.copy(error = null)
        }

        private fun updateFilters(transform: MicrosoftTodoFilters.() -> MicrosoftTodoFilters) {
            mutableState.value = mutableState.value.copy(filters = mutableState.value.filters.transform())
            persistUiState()
        }

        private fun openImportDestination() {
            launch {
                destinationController.open(restoredDestinationDraft())
            }
        }

        private fun restoredDestinationDraft(): MicrosoftTodoImportDestinationDraft =
            MicrosoftTodoImportDestinationDraft(
                workspaceId = savedStateHandle[DESTINATION_WORKSPACE_KEY],
                boardId = savedStateHandle[DESTINATION_BOARD_KEY],
                columnName = savedStateHandle[DESTINATION_COLUMN_KEY],
                priority = Priority.from(savedStateHandle[DESTINATION_PRIORITY_KEY]),
                mapImportantToHigh = savedStateHandle[DESTINATION_MAP_IMPORTANT_KEY] ?: true,
                preserveDates = savedStateHandle[DESTINATION_PRESERVE_DATES_KEY] ?: true,
            )

        private fun persistDestination(destination: MicrosoftTodoImportDestination) {
            savedStateHandle[DESTINATION_WORKSPACE_KEY] = destination.workspaceId
            savedStateHandle[DESTINATION_BOARD_KEY] = destination.selectedBoardId
            savedStateHandle[DESTINATION_COLUMN_KEY] = destination.selectedColumnName
            savedStateHandle[DESTINATION_PRIORITY_KEY] = destination.priority.wireValue
            savedStateHandle[DESTINATION_MAP_IMPORTANT_KEY] = destination.mapImportantToHigh
            savedStateHandle[DESTINATION_PRESERVE_DATES_KEY] = destination.preserveDates
        }

        private fun persistUiState() {
            val current = mutableState.value
            savedStateHandle[OWNER_KEY] = ownerKey
            savedStateHandle[SEARCH_KEY] = current.filters.search
            savedStateHandle[LIST_ID_KEY] = current.filters.listId
            savedStateHandle[TODAY_KEY] = current.filters.today
            savedStateHandle[IMPORTANT_KEY] = current.filters.important
            savedStateHandle[PLANNED_KEY] = current.filters.planned
            savedStateHandle[SHOW_COMPLETED_KEY] = current.filters.showCompleted
            savedStateHandle[SELECTION_MODE_KEY] = current.selectionMode
            savedStateHandle[LIST_PICKER_VISIBLE_KEY] = current.listPickerVisible
            savedStateHandle[FILTER_SHEET_VISIBLE_KEY] = current.filterSheetVisible
            savedStateHandle[CONNECTION_SHEET_VISIBLE_KEY] = current.connectionSheetVisible
            savedStateHandle[SELECTED_TASKS_KEY] = ArrayList(current.selected.map(::encodeTaskKey))
            savedStateHandle[IMPORT_TASKS_KEY] =
                ArrayList(
                    current.importRequest
                        ?.tasks
                        .orEmpty()
                        .map(::encodeTaskKey),
                )
            savedStateHandle[IMPORT_MODE_KEY] = current.importRequest?.mode?.name
        }

        private fun restoredState(): MicrosoftTodoUiState {
            if (!savedStateBelongsToOwner()) {
                return MicrosoftTodoUiState()
            }
            return MicrosoftTodoUiState(
                selected = restoredTaskKeys(SELECTED_TASKS_KEY).toSet(),
                selectionMode = savedStateHandle[SELECTION_MODE_KEY] ?: false,
                listPickerVisible = savedStateHandle[LIST_PICKER_VISIBLE_KEY] ?: false,
                filterSheetVisible = savedStateHandle[FILTER_SHEET_VISIBLE_KEY] ?: false,
                connectionSheetVisible = savedStateHandle[CONNECTION_SHEET_VISIBLE_KEY] ?: false,
                filters = restoredFilters(),
                importRequest = restoredImportRequest(),
            )
        }

        private fun savedStateBelongsToOwner(): Boolean {
            val savedOwner = savedStateHandle.get<String>(OWNER_KEY)
            return savedOwner == null || savedOwner == ownerKey
        }

        private fun restoredTaskKeys(key: String): List<MicrosoftTodoTaskKey> =
            savedStateHandle
                .get<ArrayList<String>>(key)
                .orEmpty()
                .mapNotNull(::decodeTaskKey)

        private fun restoredFilters() =
            MicrosoftTodoFilters(
                listId = savedStateHandle[LIST_ID_KEY],
                search = savedStateHandle[SEARCH_KEY] ?: "",
                today = savedStateHandle[TODAY_KEY] ?: false,
                important = savedStateHandle[IMPORTANT_KEY] ?: false,
                planned = savedStateHandle[PLANNED_KEY] ?: false,
                showCompleted = savedStateHandle[SHOW_COMPLETED_KEY] ?: false,
            )

        private fun restoredImportRequest(): MicrosoftTodoImportRequest? {
            val tasks = restoredTaskKeys(IMPORT_TASKS_KEY).distinct()
            val mode = savedStateHandle.get<String>(IMPORT_MODE_KEY)?.toImportMode()
            return if (tasks.isNotEmpty() && mode != null) MicrosoftTodoImportRequest(tasks, mode) else null
        }

        private fun clearSavedStateIfOwnerChanged() {
            val savedOwner = savedStateHandle.get<String>(OWNER_KEY)
            if (savedOwner == null || savedOwner == ownerKey) {
                savedStateHandle[OWNER_KEY] = ownerKey
                return
            }
            SAVED_KEYS.forEach { savedStateHandle.remove<Any>(it) }
            savedStateHandle[OWNER_KEY] = ownerKey
        }

        private fun currentOwnerKey(): String {
            val accountId =
                when (val session = sessionRepository.state.value) {
                    is SessionState.Authenticated -> session.user.id
                    is SessionState.Locked -> session.user?.id
                    SessionState.Restoring, SessionState.SignedOut -> null
                }
            return "${environment.name}:${accountId ?: "none"}"
        }

        private fun ownsCompletion(
            key: MicrosoftTodoTaskKey,
            transaction: Long,
        ): Boolean = completionTransactions[key] == transaction

        private companion object {
            const val COMPLETION_FEEDBACK_MILLIS = 250L

            const val OWNER_KEY = "microsoft-todo.owner"
            const val SEARCH_KEY = "microsoft-todo.search"
            const val LIST_ID_KEY = "microsoft-todo.list-id"
            const val TODAY_KEY = "microsoft-todo.today"
            const val IMPORTANT_KEY = "microsoft-todo.important"
            const val PLANNED_KEY = "microsoft-todo.planned"
            const val SHOW_COMPLETED_KEY = "microsoft-todo.show-completed"
            const val SELECTION_MODE_KEY = "microsoft-todo.selection-mode"
            const val LIST_PICKER_VISIBLE_KEY = "microsoft-todo.list-picker-visible"
            const val FILTER_SHEET_VISIBLE_KEY = "microsoft-todo.filter-sheet-visible"
            const val CONNECTION_SHEET_VISIBLE_KEY = "microsoft-todo.connection-sheet-visible"
            const val SELECTED_TASKS_KEY = "microsoft-todo.selected-tasks"
            const val IMPORT_TASKS_KEY = "microsoft-todo.import-tasks"
            const val IMPORT_MODE_KEY = "microsoft-todo.import-mode"
            const val DESTINATION_WORKSPACE_KEY = "microsoft-todo.destination.workspace"
            const val DESTINATION_BOARD_KEY = "microsoft-todo.destination.board"
            const val DESTINATION_COLUMN_KEY = "microsoft-todo.destination.column"
            const val DESTINATION_PRIORITY_KEY = "microsoft-todo.destination.priority"
            const val DESTINATION_MAP_IMPORTANT_KEY = "microsoft-todo.destination.map-important"
            const val DESTINATION_PRESERVE_DATES_KEY = "microsoft-todo.destination.preserve-dates"

            val SAVED_KEYS =
                listOf(
                    SEARCH_KEY,
                    LIST_ID_KEY,
                    TODAY_KEY,
                    IMPORTANT_KEY,
                    PLANNED_KEY,
                    SHOW_COMPLETED_KEY,
                    SELECTION_MODE_KEY,
                    LIST_PICKER_VISIBLE_KEY,
                    FILTER_SHEET_VISIBLE_KEY,
                    CONNECTION_SHEET_VISIBLE_KEY,
                    SELECTED_TASKS_KEY,
                    IMPORT_TASKS_KEY,
                    IMPORT_MODE_KEY,
                    DESTINATION_WORKSPACE_KEY,
                    DESTINATION_BOARD_KEY,
                    DESTINATION_COLUMN_KEY,
                    DESTINATION_PRIORITY_KEY,
                    DESTINATION_MAP_IMPORTANT_KEY,
                    DESTINATION_PRESERVE_DATES_KEY,
                )
        }
    }

private const val TASK_KEY_SEPARATOR = "\u001F"

private fun encodeTaskKey(key: MicrosoftTodoTaskKey): String = "${key.listId}$TASK_KEY_SEPARATOR${key.taskId}"

private fun decodeTaskKey(value: String): MicrosoftTodoTaskKey? {
    val parts = value.split(TASK_KEY_SEPARATOR, limit = 2)
    return parts.takeIf { it.size == 2 && it.none(String::isBlank) }?.let { MicrosoftTodoTaskKey(it[0], it[1]) }
}

private fun String.toImportMode(): MicrosoftTodoImportMode? = runCatching { MicrosoftTodoImportMode.valueOf(this) }.getOrNull()

private fun MicrosoftTodoSnapshot?.withCompletion(
    key: MicrosoftTodoTaskKey,
    completed: Boolean,
): MicrosoftTodoSnapshot? =
    this?.copy(
        tasks =
            tasks.map { task ->
                if (task.externalListId == key.listId && task.externalTaskId == key.taskId) {
                    task.copy(status = if (completed) "completed" else "notStarted")
                } else {
                    task
                }
            },
    )
