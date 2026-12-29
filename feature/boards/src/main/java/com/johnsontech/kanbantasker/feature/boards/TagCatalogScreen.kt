@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.ui.EmptyState
import com.johnsontech.kanbantasker.core.ui.KanbanColorPickerField
import com.johnsontech.kanbantasker.core.ui.KanbanColorSwatch
import com.johnsontech.kanbantasker.core.ui.LoadingState
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorBanner
import com.johnsontech.kanbantasker.core.ui.OperationErrorMessage
import com.johnsontech.kanbantasker.core.ui.OperationErrorSnackbarEffect

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagCatalogScreen(
    state: TagCatalogUiState,
    onBack: () -> Unit,
    onAction: (TagCatalogAction) -> Unit,
    modifier: Modifier = Modifier,
    onViewPlans: () -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val catalogErrorActions =
        OperationErrorActions(
            retry = { onAction(TagCatalogAction.Refresh) },
            viewPlans = onViewPlans,
        )
    val loadedError = state.error.takeIf { state.tags.isNotEmpty() && state.editor == null && state.deleteCandidate == null }
    OperationErrorSnackbarEffect(
        error = loadedError,
        hostState = snackbarHostState,
        actions = catalogErrorActions,
        onConsumed = { captured -> if (state.error === captured) onAction(TagCatalogAction.ClearError) },
    )
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Tags") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { onAction(TagCatalogAction.BeginCreate) }) {
                Icon(Icons.Outlined.Add, "Create tag")
            }
        },
    ) { padding ->
        TagCatalogContent(state, onAction, onViewPlans, Modifier.padding(padding))
    }
    state.editor?.let {
        TagEditorDialog(state, onAction, onViewPlans)
    }
    state.deleteCandidate?.let { tag ->
        DeleteTagDialog(tag, state, onAction, onViewPlans)
    }
}

@Composable
private fun TagCatalogContent(
    state: TagCatalogUiState,
    onAction: (TagCatalogAction) -> Unit,
    onViewPlans: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.window.query,
            onValueChange = { onAction(TagCatalogAction.Search(it)) },
            label = { Text("Search tags") },
            singleLine = true,
            enabled = !state.mutating,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        )
        val list = remember(state.workspaceId, state.window.query) { LazyListState() }
        TagCatalogRows(state, onAction, onViewPlans, Modifier.weight(1f), list)
        state.window.error?.let { error ->
            OperationErrorMessage(
                error = error,
                actions = OperationErrorActions(retry = { onAction(TagCatalogAction.Refresh) }, viewPlans = onViewPlans),
            )
        }
    }
}

@Composable
internal fun TagCatalogRows(
    state: TagCatalogUiState,
    onAction: (TagCatalogAction) -> Unit,
    onViewPlans: () -> Unit,
    modifier: Modifier,
    list: LazyListState,
) {
    TagCatalogViewportEffect(state.window, list, state.mutating, onAction)
    when {
        state.loading -> LoadingState("Loading tags", modifier)
        state.error != null && state.tags.isEmpty() ->
            OperationErrorBanner(
                error = state.error,
                actions =
                    OperationErrorActions(
                        retry = { onAction(TagCatalogAction.Refresh) },
                        viewPlans = onViewPlans,
                    ),
                modifier = modifier.padding(20.dp),
            )
        state.tags.isEmpty() ->
            EmptyState(
                if (state.window.query.isBlank()) "No tags" else "No matching tags",
                if (state.window.query.isBlank()) "Create a reusable workspace tag for your tasks." else "Try a different search.",
                modifier,
            )
        else ->
            LazyColumn(
                modifier.fillMaxSize().padding(horizontal = 12.dp),
                state = list,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.tags, key = TaskTag::id) { tag ->
                    TagRow(tag, state.mutating, onAction)
                }
            }
    }
}

@Composable
private fun TagRow(
    tag: TaskTag,
    mutating: Boolean,
    onAction: (TagCatalogAction) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KanbanColorSwatch(tag.colorHex, Modifier.size(32.dp))
            Column(Modifier.weight(1f)) {
                Text(tag.name, style = MaterialTheme.typography.titleSmall)
                Text(tag.colorHex, style = MaterialTheme.typography.labelMedium)
            }
            IconButton(
                onClick = { onAction(TagCatalogAction.BeginEdit(tag)) },
                enabled = !mutating,
            ) { Icon(Icons.Outlined.Edit, "Edit ${tag.name}") }
            IconButton(
                onClick = { onAction(TagCatalogAction.RequestDelete(tag)) },
                enabled = !mutating,
            ) { Icon(Icons.Outlined.Delete, "Delete ${tag.name}") }
        }
    }
}

@Composable
private fun TagEditorDialog(
    state: TagCatalogUiState,
    onAction: (TagCatalogAction) -> Unit,
    onViewPlans: () -> Unit,
) {
    val editor = requireNotNull(state.editor)
    AlertDialog(
        onDismissRequest = { if (!state.mutating) onAction(TagCatalogAction.DismissEditor) },
        title = { Text(if (editor.id == 0) "Create tag" else "Edit tag") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = editor.name,
                    onValueChange = { onAction(TagCatalogAction.ChangeName(it)) },
                    label = { Text("Name") },
                    singleLine = true,
                )
                KanbanColorPickerField(
                    label = "Tag color",
                    colorHex = editor.colorHex,
                    onColorSelected = { onAction(TagCatalogAction.ChangeColor(it)) },
                    enabled = !state.mutating,
                )
                state.error?.let { error ->
                    OperationErrorMessage(
                        error = error,
                        actions =
                            OperationErrorActions(
                                retry = { onAction(TagCatalogAction.Save) },
                                viewPlans = onViewPlans,
                            ),
                    )
                    TextButton(onClick = { onAction(TagCatalogAction.ClearError) }) { Text("Dismiss notice") }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAction(TagCatalogAction.Save) },
                enabled = state.canSave,
            ) { Text(if (state.mutating) "Saving…" else "Save") }
        },
        dismissButton = {
            TextButton(
                onClick = { onAction(TagCatalogAction.DismissEditor) },
                enabled = !state.mutating,
            ) { Text("Cancel") }
        },
    )
}

@Composable
private fun DeleteTagDialog(
    tag: TaskTag,
    state: TagCatalogUiState,
    onAction: (TagCatalogAction) -> Unit,
    onViewPlans: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.mutating) onAction(TagCatalogAction.DismissDelete) },
        title = { Text("Delete ${tag.name}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("This tag will also be removed from every task in the workspace.")
                state.error?.let { error ->
                    OperationErrorMessage(
                        error = error,
                        actions =
                            OperationErrorActions(
                                retry = { onAction(TagCatalogAction.ConfirmDelete) },
                                viewPlans = onViewPlans,
                            ),
                    )
                    TextButton(onClick = { onAction(TagCatalogAction.ClearError) }) { Text("Dismiss notice") }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAction(TagCatalogAction.ConfirmDelete) },
                enabled = !state.mutating,
            ) { Text("Delete") }
        },
        dismissButton = {
            TextButton(
                onClick = { onAction(TagCatalogAction.DismissDelete) },
                enabled = !state.mutating,
            ) { Text("Cancel") }
        },
    )
}
